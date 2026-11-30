package edi.as2adapter.documents;

import edi.as2adapter.as2.As2Exception;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Component
public class As2Documents {

    private final RestClient http;

    public As2Documents(@Value("${DOCUMENTS_SERVICE_URL:http://localhost:8084}") String baseUrl) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(20));
        http = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }

    public Ingested ingest(String partner, String direction, byte[] content, Map<String, String> headers, String user) {
        return ingest("/api/documents/ingest/as2?partner={partner}&direction={direction}",
                new String[]{partner, direction}, content, headers, user);
    }

    public Ingested ingestWatched(String partner, byte[] content, Map<String, String> headers) {
        return ingest("/internal/as2/filewatcher/ingest?partner={partner}", new String[]{partner}, content, headers,
                "filewatcher");
    }

    public boolean validWatched(byte[] content) {
        try {
            return Boolean.TRUE.equals(http.post().uri("/internal/as2/filewatcher/validate")
                    .contentType(MediaType.APPLICATION_OCTET_STREAM).body(content).retrieve().body(Boolean.class));
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 400) return false;
            throw new As2Exception("No se pudo validar el archivo X12", e);
        } catch (RestClientException e) {
            throw new As2Exception("No se pudo validar el archivo X12", e);
        }
    }

    private Ingested ingest(String route, String[] variables, byte[] content, Map<String, String> headers, String user) {
        try {
            return http.post().uri(route, (Object[]) variables)
                    .headers(h -> {
                        headers.forEach(h::set);
                        if (user != null && !user.isBlank()) h.set("X-User-Name", user);
                    })
                    .contentType(MediaType.APPLICATION_OCTET_STREAM).body(content).retrieve().body(Ingested.class);
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 400) {
                throw new IllegalArgumentException("El repositorio rechazó el documento X12", e);
            }
            throw new As2Exception("No se pudo registrar el documento en el repositorio", e);
        } catch (RestClientException e) {
            throw new As2Exception("No se pudo registrar el documento en el repositorio", e);
        }
    }

    public void complete(UUID id, Result result) {
        try {
            http.put().uri("/internal/as2/documents/{id}/result", id)
                    .contentType(MediaType.APPLICATION_JSON).body(result).retrieve().toBodilessEntity();
        } catch (RestClientException e) {
            throw new As2Exception("No se pudo registrar el resultado del envío " + id, e);
        }
    }

    public OriginalDocument original(String messageId) {
        try {
            return http.get().uri("/api/documents/by-message-id?messageId={id}", messageId)
                    .retrieve().body(OriginalDocument.class);
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 404) return null;
            throw new As2Exception("No se pudo consultar el envío del MDN", e);
        } catch (RestClientException e) {
            throw new As2Exception("No se pudo consultar el envío del MDN", e);
        }
    }

    public boolean completeAsynchronous(UUID id, Result result) {
        try {
            return Boolean.TRUE.equals(http.put().uri("/internal/as2/documents/{id}/async-mdn", id)
                    .contentType(MediaType.APPLICATION_JSON).body(result).retrieve().body(Boolean.class));
        } catch (RestClientException e) {
            throw new As2Exception("No se pudo guardar el MDN asíncrono", e);
        }
    }

    public void recordEmitted(UUID id, Receipt receipt, String mode, Boolean succeeded) {
        try {
            http.put().uri("/internal/as2/documents/{id}/emitted-mdn", id)
                    .contentType(MediaType.APPLICATION_JSON).body(new Emitted(receipt, mode, succeeded))
                    .retrieve().toBodilessEntity();
        } catch (RestClientException e) {
            throw new As2Exception("No se pudo registrar el MDN emitido", e);
        }
    }

    public byte[] acknowledgment(byte[] original) {
        try {
            return http.post().uri("/internal/as2/ack997")
                    .contentType(new MediaType("text", "plain", StandardCharsets.ISO_8859_1))
                    .body(new String(original, StandardCharsets.ISO_8859_1)).retrieve().body(byte[].class);
        } catch (RestClientException e) {
            throw new As2Exception("No se pudo generar el acuse funcional 997", e);
        }
    }

    public byte[] connectivityAck(String sender, String receiver) {
        try {
            return http.post().uri("/internal/as2/test997?sender={sender}&receiver={receiver}", sender, receiver)
                    .retrieve().body(byte[].class);
        } catch (RestClientException e) {
            throw new As2Exception("No se pudo generar el 997 de prueba", e);
        }
    }

    public record Ingested(String outcome, Document document) {
        public boolean duplicate() {
            return "DUPLICATE".equals(outcome);
        }
    }

    public record Document(UUID id, String status, String typeCode, String partnerAs2Name, String direction) {}

    public record Receipt(String disposition, String receivedMic, Boolean micMatches, Boolean signatureValid,
                          String rawMdn) {}

    public record Result(String status, String detail, Receipt receipt) {}

    public record OriginalDocument(UUID id, String partnerAs2Name, String direction, String mic, String micAlgorithm) {}

    private record Emitted(Receipt receipt, String mode, Boolean succeeded) {}
}
