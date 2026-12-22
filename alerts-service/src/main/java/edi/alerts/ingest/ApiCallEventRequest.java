package edi.alerts.ingest;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.Map;

/** Llamada a la API informada por el gateway; coincide con {@code IngestApiCallRequest} del gateway. */
public record ApiCallEventRequest(
        @Size(max = 64) String traceId,
        @Size(max = 40) String service,
        @NotBlank @Size(max = 10) String method,
        @NotBlank @Size(max = 500) String path,
        @Min(0) @Max(599) int status,
        @Min(0) long latencyMs,
        Instant timestamp,
        @Size(max = 64) String clientIp,
        Map<String, Object> extra) {
}
