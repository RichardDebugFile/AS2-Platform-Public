package edi.as2adapter.inbound;

import edi.as2adapter.as2.As2Exception;
import edi.as2adapter.as2.MessageBuilder;
import edi.as2adapter.as2.Mime;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class InboundController {

    private static final String AS2_FROM = "AS2-From";
    private static final String AS2_TO = "AS2-To";
    private final InboundService inbound;
    private final InboundFollowUp followUp;
    private final AsyncMdnController mdn;

    public InboundController(InboundService inbound, InboundFollowUp followUp, AsyncMdnController mdn) {
        this.inbound = inbound;
        this.followUp = followUp;
        this.mdn = mdn;
    }

    @GetMapping("/as2/receive")
    public ResponseEntity<Void> available() {
        return ResponseEntity.ok().build();
    }

    @PostMapping("/as2/receive")
    public void receive(HttpServletRequest request, HttpServletResponse response, @RequestBody byte[] body)
            throws IOException {
        String type = request.getContentType();
        if ("multipart/report".equals(Mime.mediaType(type))) {
            mdn.receive(requiredHeader(request, AS2_FROM), requiredHeader(request, AS2_TO), type, body);
            response.setStatus(HttpServletResponse.SC_NO_CONTENT);
            return;
        }
        handle(request, response, body, false);
    }

    void handle(HttpServletRequest http, HttpServletResponse response, byte[] body, boolean testMode) throws IOException {
        var request = new InboundService.Request(requiredHeader(http, AS2_FROM), requiredHeader(http, AS2_TO),
                requiredHeader(http, "Message-ID"), http.getHeader("Content-Type"),
                http.getHeader("Content-Transfer-Encoding"), http.getHeader("Disposition-Notification-To"),
                http.getHeader("Disposition-Notification-Options"), http.getHeader("Receipt-Delivery-Option"));
        var result = inbound.receive(request, body, testMode);
        response.setStatus(HttpServletResponse.SC_OK);
        if (result.body() != null) {
            response.setHeader("AS2-Version", "1.2");
            response.setHeader(AS2_FROM, MessageBuilder.quote(Mime.unquote(request.to().strip())));
            response.setHeader(AS2_TO, request.from().strip());
            response.setHeader("MIME-Version", "1.0");
            response.setHeader("Content-Type", result.body().contentType());
            response.setContentLength(result.body().content().length);
            response.getOutputStream().write(result.body().content());
        } else {
            response.setContentLength(0);
        }
        response.flushBuffer();
        followUp.queue(result);
    }

    private static String requiredHeader(HttpServletRequest request, String name) {
        String value = request.getHeader(name);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Falta la cabecera " + name);
        return value;
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler(As2Exception.class)
    ResponseEntity<Map<String, String>> unavailable(As2Exception e) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of("error", e.getMessage()));
    }
}
