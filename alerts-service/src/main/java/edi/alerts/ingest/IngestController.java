package edi.alerts.ingest;

import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Recibe del gateway cada llamada a la API (HU-05). No pasa por el gateway: lo llama el propio gateway
 * por la red interna, con el token compartido {@code ALERTS_INGEST_TOKEN} en {@code X-Alerts-Token}.
 */
@RestController
public class IngestController {

    static final String TOKEN_HEADER = "X-Alerts-Token";

    private final ApiEventEvaluator evaluator;
    private final byte[] token;

    public IngestController(ApiEventEvaluator evaluator, @Value("${alerts.ingest.token:}") String token,
            @Value("${app.require-secrets:false}") boolean required) {
        // Con claves obligatorias (stack Docker) el servicio no arranca sin el token (HU-23, AS2-163).
        if (required && (token == null || token.isBlank())) {
            throw new IllegalStateException("ALERTS_INGEST_TOKEN es obligatoria: el servicio no arranca sin ella");
        }
        this.evaluator = evaluator;
        this.token = token == null ? new byte[0] : token.getBytes(StandardCharsets.UTF_8);
    }

    @PostMapping("/internal/ingest/api-call")
    public ResponseEntity<Map<String, Object>> ingest(@RequestHeader(name = TOKEN_HEADER, required = false) String header,
            @Valid @RequestBody ApiCallEventRequest call) {
        if (token.length == 0) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "La ingesta de eventos esta desactivada (ALERTS_INGEST_TOKEN)"));
        }
        byte[] given = header == null ? new byte[0] : header.getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(token, given)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Token de ingesta no valido"));
        }
        int matched = evaluator.ingest(call);
        return ResponseEntity.accepted().body(Map.of("matchedRules", matched));
    }
}
