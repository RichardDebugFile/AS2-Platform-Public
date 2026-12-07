package edi.as2adapter.inbound;

import edi.as2adapter.as2.As2Exception;
import edi.as2adapter.as2.LocalIdentity;
import edi.as2adapter.as2.Mdn;
import edi.as2adapter.as2.MdnReader;
import edi.as2adapter.as2.Mime;
import edi.as2adapter.as2.SendResult;
import edi.as2adapter.audit.AuditClient;
import edi.as2adapter.audit.AuditEvent;
import edi.as2adapter.documents.As2Documents;
import edi.as2adapter.partner.PartnerCertificates;
import edi.as2adapter.partner.PartnerDirectory;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class AsyncMdnController {

    private final As2Documents documents;
    private final PartnerDirectory partners;
    private final LocalIdentity identity;
    private final AuditClient audit;

    AsyncMdnController(As2Documents documents, PartnerDirectory partners, LocalIdentity identity, AuditClient audit) {
        this.documents = documents;
        this.partners = partners;
        this.identity = identity;
        this.audit = audit;
    }

    @PostMapping("/internal/as2/mdn-callback")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void receive(@RequestHeader("AS2-From") String from, @RequestHeader("AS2-To") String to,
                 @RequestHeader("Content-Type") String type, @RequestBody byte[] body) {
        var agreement = partners.find(Mime.unquote(from.strip()));
        if (agreement == null || !identity.as2Id().equals(Mime.unquote(to.strip()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Remitente o destinatario AS2 inválido");
        }
        var partner = agreement.partner();
        var signatures = PartnerCertificates.current(partners.certificates(partner.id(), "SIGNATURE"), Instant.now());
        Mdn mdn = verifiedMdn(type, body, signatures);
        var original = correlate(partner.as2Name(), mdn);
        String originalId = mdn.originalMessageId();
        String raw = "Content-Type: " + type + "\r\n\r\n" + new String(body, StandardCharsets.ISO_8859_1);
        var result = new SendResult(originalId, 204, original.mic(), mdn, Duration.ZERO, original.micAlgorithm(), raw,
                true, true, true);
        String rejection = result.rejection();
        var receipt = new As2Documents.Receipt(mdn.disposition(), mdn.receivedContentMic(), result.micMatches(), true, raw);
        var outcome = new As2Documents.Result(rejection == null ? "MDN_RECEIVED" : "MDN_FAILED", rejection, receipt);
        if (documents.completeAsynchronous(original.id(), outcome)) {
            recordAudit(partner.as2Name(), originalId, result, rejection);
        }
    }

    private static Mdn verifiedMdn(String type, byte[] body, List<X509Certificate> signatures) {
        Mdn mdn;
        try {
            mdn = MdnReader.read(type, body, signatures);
        } catch (As2Exception | IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "MDN inválido", e);
        }
        if (!mdn.signed() || !mdn.signatureValid()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "El MDN asíncrono requiere firma válida del socio");
        }
        return mdn;
    }

    private As2Documents.OriginalDocument correlate(String as2Name, Mdn mdn) {
        String originalId = mdn.originalMessageId();
        if (originalId == null || originalId.isBlank() || originalId.length() > 255
                || mdn.disposition() == null || mdn.disposition().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Falta el Message-ID original o la disposición");
        }
        var original = documents.original(originalId);
        if (original == null || !"OUTBOUND".equals(original.direction()) || !as2Name.equals(original.partnerAs2Name())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "El MDN no corresponde a un envío al socio");
        }
        return original;
    }

    private void recordAudit(String partner, String originalId, SendResult result, String rejection) {
        if (rejection == null) {
            audit.publish(new AuditEvent("MDN_RECEIVED", "SUCCESS", partner, originalId, "MDN asíncrono verificado"));
        } else {
            String event = result.micRejected() ? "MDN_MIC_MISMATCH" : "MDN_REJECTED";
            audit.publish(new AuditEvent(event, "FAILURE", partner, originalId, rejection));
        }
    }
}
