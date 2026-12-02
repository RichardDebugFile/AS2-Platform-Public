package edi.partners.web;

import edi.partners.domain.KeyUsage;
import edi.partners.domain.Partner;
import edi.partners.repo.PartnerCertificateRepository;
import edi.partners.repo.PartnerRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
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

    public record Expiry(String partner, KeyUsage usage, Instant validTo, long daysRemaining) {}

    public record Directory(List<String> partners, List<Expiry> expiring) {}
}
