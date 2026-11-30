package edi.documents.web;

import edi.documents.ingest.DocumentIngestService;
import edi.documents.ingest.DocumentWriter;
import edi.documents.ingest.IngestCommand;
import edi.documents.query.DocumentView;
import edi.documents.schema.X12ValidationService;
import edi.documents.store.Direction;
import edi.documents.store.DocumentStatus;
import edi.documents.x12.X12Document.Party;
import edi.documents.x12.X12Generator;
import edi.documents.x12.X12Parser;
import java.time.Clock;
import java.time.LocalDateTime;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Resultado de un envío registrado por el adaptador en la red interna. */
@RestController
public class InternalAs2Controller {

    private final DocumentWriter writer;
    private final Clock clock;
    private final DocumentIngestService ingest;
    private final X12ValidationService validation;

    public InternalAs2Controller(DocumentWriter writer, Clock clock, DocumentIngestService ingest,
                                X12ValidationService validation) {
        this.writer = writer;
        this.clock = clock;
        this.ingest = ingest;
        this.validation = validation;
    }

    public record OutboundResult(DocumentStatus status, String detail, DocumentWriter.Receipt receipt) {}

    public record EmittedMdn(DocumentWriter.Receipt receipt, String mode, Boolean succeeded) {}

    @PostMapping("/internal/as2/filewatcher/ingest")
    public DocumentController.IngestResponse ingestWatched(@RequestParam String partner, @RequestBody byte[] content,
            @RequestHeader HttpHeaders headers) {
        var command = new IngestCommand(partner, Direction.OUTBOUND, content, headers.getFirst("Message-ID"),
                headers.getFirst("AS2-From"), headers.getFirst("AS2-To"), headers.getFirst("X-MIC"),
                headers.getFirst("X-MIC-Algorithm"), headers.getFirst("X-Signing-Algorithm"),
                headers.getFirst("X-Encryption-Algorithm"), null);
        var stored = ingest.ingest(command, false);
        return new DocumentController.IngestResponse(stored.outcome(), DocumentView.of(stored.document()));
    }

    @PostMapping("/internal/as2/filewatcher/validate")
    public boolean validateWatched(@RequestBody byte[] content) {
        return validation.validate(new String(content, StandardCharsets.ISO_8859_1)).status()
                == X12ValidationService.Status.VALIDATED;
    }

    @PutMapping("/internal/as2/documents/{id}/result")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void complete(@PathVariable UUID id, @RequestBody OutboundResult result) {
        writer.completeOutbound(id, result.status(), result.detail(), result.receipt());
    }

    @PutMapping("/internal/as2/documents/{id}/async-mdn")
    public boolean completeAsynchronous(@PathVariable UUID id, @RequestBody OutboundResult result) {
        return writer.completeAsynchronous(id, result.status(), result.detail(), result.receipt());
    }

    @PutMapping("/internal/as2/documents/{id}/emitted-mdn")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void recordEmitted(@PathVariable UUID id, @RequestBody EmittedMdn result) {
        writer.recordEmitted(id, result.receipt(), result.mode(), result.succeeded());
    }

    @PostMapping(value = "/internal/as2/ack997", consumes = MediaType.TEXT_PLAIN_VALUE,
            produces = MediaType.TEXT_PLAIN_VALUE + ";charset=ISO-8859-1")
    public String acknowledgment(@RequestBody String original) {
        var document = X12Parser.parse(original);
        long control = ThreadLocalRandom.current().nextLong(1, 1_000_000_000L);
        return X12Generator.functionalAck(document, "P".equals(document.usageIndicator()), control,
                LocalDateTime.now(clock));
    }

    @PostMapping(value = "/internal/as2/test997", produces = MediaType.TEXT_PLAIN_VALUE)
    public String connectivityAck(@RequestParam String sender, @RequestParam String receiver) {
        long control = ThreadLocalRandom.current().nextLong(1, 1_000_000_000L);
        return X12Generator.connectivityAck(new Party("ZZ", sender), new Party("ZZ", receiver), control,
                LocalDateTime.now(clock));
    }
}
