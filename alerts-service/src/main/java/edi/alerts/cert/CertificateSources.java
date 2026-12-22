package edi.alerts.cert;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * De donde salen los certificados vigilados: los activos de los socios (partners-service) y el TLS que
 * presenta la plataforma (as2-adapter). Cualquier fallo se propaga: una vigilancia que no pudo consultar
 * no es "0 certificados".
 */
@Component
public class CertificateSources {

    private static final Map<String, String> USAGE = Map.of("ENCRYPTION", "cifrado", "SIGNATURE", "firma",
            "SSL", "SSL");

    private final RestClient partners;
    private final RestClient as2;

    public CertificateSources(@Value("${alerts.cert.partners-url:http://localhost:8081}") String partnersUrl,
            @Value("${alerts.cert.as2-url:http://localhost:8085}") String as2Url) {
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        requests.setReadTimeout(Duration.ofSeconds(15));
        this.partners = RestClient.builder().baseUrl(partnersUrl).requestFactory(requests).build();
        this.as2 = RestClient.builder().baseUrl(as2Url).requestFactory(requests).build();
    }

    /** Lo que devuelve {@code GET /internal/partners/certificates/expiring} de partners-service. */
    record PartnerCertificate(String id, String partner, String usage, String subject, String fingerprint,
            Instant validTo) {
    }

    /** Lo que devuelve {@code GET /api/as2/certificate/tls} de as2-adapter. */
    record TlsCertificate(String subject, String issuer, Instant validFrom, Instant validTo, String fingerprintSha256) {
    }

    /** Certificados activos de socios activos que caducan en los proximos {@code days} dias o ya caducaron. */
    public List<WatchedCertificate> partnerCertificates(int days) {
        List<PartnerCertificate> found = partners.get()
                .uri(u -> u.path("/internal/partners/certificates/expiring").queryParam("days", days).build())
                .retrieve().body(new ParameterizedTypeReference<List<PartnerCertificate>>() {
                });
        return found == null ? List.of() : found.stream()
                .map(c -> new WatchedCertificate("PARTNER:" + c.id(),
                        "certificado de " + USAGE.getOrDefault(c.usage(), c.usage()) + " de " + c.partner(),
                        c.subject(), c.validTo()))
                .toList();
    }

    /** El certificado TLS que presenta el endpoint publico de la plataforma. */
    public WatchedCertificate ownTls() {
        TlsCertificate c = as2.get().uri("/api/as2/certificate/tls").retrieve().body(TlsCertificate.class);
        if (c == null || c.validTo() == null) {
            throw new IllegalStateException("as2-adapter no devolvio el certificado TLS");
        }
        String fp = c.fingerprintSha256() == null ? "sin-huella" : c.fingerprintSha256();
        return new WatchedCertificate("TLS:" + fp.substring(0, Math.min(16, fp.length())),
                "certificado TLS de la plataforma", c.subject(), c.validTo());
    }
}
