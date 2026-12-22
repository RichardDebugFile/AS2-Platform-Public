package edi.partners.web;

import edi.partners.domain.KeyUsage;
import edi.partners.domain.Partner;
import edi.partners.repo.PartnerCertificateRepository;
import edi.partners.repo.PartnerRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PartnerDashboardController {
    private final PartnerRepository partners;
    private final PartnerCertificateRepository certificates;
    private final Clock clock;

    public PartnerDashboardController(PartnerRepository partners, PartnerCertificateRepository certificates, Clock clock) {
        this.partners = partners;
        this.certificates = certificates;
        this.clock = clock;
    }

    @GetMapping("/internal/partners/dashboard")
    public Directory directory() {
        Instant now = clock.instant();
        var names = partners.findAllByActiveOrderByAs2NameAsc(true).stream().map(Partner::getAs2Name).toList();
        var expiring = certificates.findExpiring(now, now.plus(Duration.ofDays(30))).stream()
                .map(c -> new Expiry(c.getPartner().getAs2Name(), c.getKeyUsage(), c.getValidTo(),
                        Duration.between(now, c.getValidTo()).toDays()))
                .toList();
        return new Directory(names, expiring);
    }

    /**
     * Certificados que vigila la regla CERT de alerts-service (HU-21): activos de socios activos que caducan
     * en los proximos {@code days} dias o que ya caducaron sin ser reemplazados.
     */
    @GetMapping("/internal/partners/certificates/expiring")
    public List<WatchedCertificate> expiringCertificates(@RequestParam(defaultValue = "30") int days) {
        if (days < 1 || days > 366) {
            throw new IllegalArgumentException("days debe estar entre 1 y 366");
        }
        Instant until = clock.instant().plus(Duration.ofDays(days));
        return certificates.findActiveUntil(until).stream()
                .map(c -> new WatchedCertificate(c.getId(), c.getPartner().getAs2Name(), c.getKeyUsage(), c.getSubjectDn(),
                        c.getFingerprintSha256(), c.getValidTo()))
                .toList();
    }

    public record WatchedCertificate(UUID id, String partner, KeyUsage usage, String subject, String fingerprint,
            Instant validTo) {}

    public record Expiry(String partner, KeyUsage usage, Instant validTo, long daysRemaining) {}

    public record Directory(List<String> partners, List<Expiry> expiring) {}
}
