package edi.gateway.status;

import java.net.URI;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriBuilder;
import reactor.core.publisher.Mono;

@RestController
public class DashboardController {
    private static final ParameterizedTypeReference<Map<String, Object>> JSON = new ParameterizedTypeReference<>() {};
    private final WebClient documents;
    private final WebClient partners;
    private final Duration timeout;

    public DashboardController(@Value("${DOCUMENTS_SERVICE_URL:http://localhost:8084}") String documents,
                               @Value("${PARTNERS_SERVICE_URL:http://localhost:8081}") String partners,
                               @Value("${gateway.dashboard.timeout-ms:8000}") long timeoutMs) {
        this.documents = WebClient.builder().baseUrl(documents).build();
        this.partners = WebClient.builder().baseUrl(partners).build();
        this.timeout = Duration.ofMillis(timeoutMs);
    }

    @GetMapping("/api/dashboard")
    public Mono<Overview> dashboard(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String direction, @RequestParam(required = false) String partner,
            @AuthenticationPrincipal Jwt jwt) {
        if (from != null && to != null && (from.isAfter(to) || from.plusDays(366).isBefore(to))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Rango de fechas inválido");
        }
        var counts = documents.get().uri(uri -> documentsUri(uri, from, to, direction, partner));
        var directory = partners.get().uri("/internal/partners/dashboard");
        return Mono.zip(source(counts, jwt), source(directory, jwt)).map(result -> {
            var missing = new ArrayList<String>(2);
            if (result.getT1().isEmpty()) missing.add("documents");
            if (result.getT2().isEmpty()) missing.add("partners");
            return new Overview(result.getT1().isEmpty() ? null : result.getT1(), result.getT2(), missing);
        });
    }

    private static URI documentsUri(UriBuilder uri, LocalDate from, LocalDate to, String direction, String partner) {
        uri.path("/api/documents/dashboard");
        if (from != null) uri.queryParam("from", from);
        if (to != null) uri.queryParam("to", to);
        if (direction != null) uri.queryParam("direction", direction);
        if (partner == null) return uri.build();
        return uri.queryParam("partner", "{partner}").build(partner);
    }

    private Mono<Map<String, Object>> source(WebClient.RequestHeadersSpec<?> request, Jwt jwt) {
        return request.headers(headers -> headers.setBearerAuth(jwt.getTokenValue())).retrieve().bodyToMono(JSON)
                .timeout(timeout).defaultIfEmpty(Map.of()).onErrorReturn(Map.of());
    }

    public record Overview(Map<String, Object> documents, Map<String, Object> directory, List<String> unavailable) {}
}
