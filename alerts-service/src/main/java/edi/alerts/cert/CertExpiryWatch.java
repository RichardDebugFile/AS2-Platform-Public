package edi.alerts.cert;

import edi.alerts.notify.NotificationService;
import edi.alerts.rules.AlertRuleRepository;
import edi.alerts.rules.CertAlertRule;
import edi.alerts.rules.Severity;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Vigilancia diaria de caducidad (08:00): certificados activos de los socios y el TLS propio. Avisa una
 * vez por umbral (30/15/7 dias por defecto), marca URGENTE desde el umbral menor y, si ya caduco, avisa
 * a diario hasta que se reemplace. Si una fuente no responde, lo registra como error y avisa de que la
 * vigilancia no pudo correr.
 */
@Component
public class CertExpiryWatch {

    private static final Logger log = LoggerFactory.getLogger(CertExpiryWatch.class);
    static final String SYSTEM = "system";

    private final AlertRuleRepository rules;
    private final CertificateSources sources;
    private final NotificationService notifications;
    private final Clock clock;
    private final ZoneId zone;
    private final List<Integer> defaultThresholds;
    private final DateTimeFormatter day;

    public CertExpiryWatch(AlertRuleRepository rules, CertificateSources sources, NotificationService notifications,
            Clock clock, @Value("${alerts.zone:America/Guayaquil}") String zone,
            @Value("${alerts.cert.thresholds:30,15,7}") List<Integer> defaultThresholds) {
        this.rules = rules;
        this.sources = sources;
        this.notifications = notifications;
        this.clock = clock;
        this.zone = ZoneId.of(zone);
        this.defaultThresholds = defaultThresholds;
        this.day = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT).withZone(this.zone);
    }

    /** Resultado de una vigilancia: certificados revisados, avisos nuevos y fuentes que fallaron. */
    public record Outcome(int checked, int raised, List<String> errors) {
    }

    /** La regla CERT existe desde el arranque, para que el administrador le agregue suscriptores. */
    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        ensureRule();
    }

    public CertAlertRule ensureRule() {
        return rules.findCertRule().orElseGet(() -> {
            try {
                return rules.saveAndFlush(new CertAlertRule(Severity.HIGH, defaultThresholds, clock.instant(), SYSTEM));
            } catch (DataIntegrityViolationException e) {
                return rules.findCertRule().orElseThrow(() -> e);
            }
        });
    }

    @Scheduled(cron = "${alerts.cert.cron:0 0 8 * * *}", zone = "${alerts.zone:America/Guayaquil}")
    public void scheduled() {
        run();
    }

    public Outcome run() {
        CertAlertRule rule = ensureRule();
        Instant now = clock.instant();
        if (!rule.isActive(now)) {
            return new Outcome(0, 0, List.of());
        }
        List<Integer> thresholds = rule.thresholdList();
        List<WatchedCertificate> certs = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        try {
            certs.addAll(sources.partnerCertificates(thresholds.getFirst()));
        } catch (RuntimeException e) {
            errors.add("partners-service no respondio: " + e.getMessage());
        }
        try {
            certs.add(sources.ownTls());
        } catch (RuntimeException e) {
            errors.add("no se pudo leer el certificado TLS propio: " + e.getMessage());
        }
        int raised = 0;
        Set<String> present = new HashSet<>();
        for (WatchedCertificate c : certs) {
            present.add(c.key());
            if (check(rule, c, thresholds, now)) {
                raised++;
            }
        }
        String today = LocalDate.ofInstant(now, zone).toString();
        if (!errors.isEmpty()) {
            String detail = String.join("; ", errors);
            log.error("Vigilancia de certificados incompleta: {}", detail);
            Map<String, String> p = new LinkedHashMap<>();
            p.put("Error", detail);
            p.put("Consecuencia", "Los certificados de esa fuente no se revisaron hoy; no es lo mismo que no tener certificados por caducar");
            if (notifications.raise(rule, "CERT:WATCH-FAILED:" + today, Severity.HIGH,
                    "La vigilancia de certificados no pudo consultar todas las fuentes", p).isPresent()) {
                raised++;
            }
        } else {
            // Solo con todas las fuentes leidas se cierran los incidentes de certificados que ya no estan
            // (reemplazados o renovados) y los fallos de vigilancia de otros dias.
            notifications.resolveOthers(rule.getId(), key -> present.stream().anyMatch(k -> key.startsWith("CERT:" + k + ":")));
        }
        rule.ran(now, errors.isEmpty() ? null : String.join("; ", errors));
        rules.save(rule);
        return new Outcome(certs.size(), raised, List.copyOf(errors));
    }

    private boolean check(CertAlertRule rule, WatchedCertificate c, List<Integer> thresholds, Instant now) {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("Certificado", c.label());
        if (c.subject() != null) {
            p.put("Asunto", c.subject());
        }
        p.put("Caduca", day.format(c.validTo()));
        if (!c.validTo().isAfter(now)) {
            p.put("Estado", "Caducado: el intercambio con este certificado falla hasta reemplazarlo");
            String key = "CERT:" + c.key() + ":EXPIRED:" + LocalDate.ofInstant(now, zone);
            return notifications.raise(rule, key, Severity.CRITICAL,
                    "URGENTE: el " + c.label() + " caduco el " + day.format(c.validTo()), p).isPresent();
        }
        long days = Duration.between(now, c.validTo()).toDays();
        Integer threshold = null;
        for (int t : thresholds) {
            if (days <= t) {
                threshold = t;
            }
        }
        if (threshold == null) {
            return false;
        }
        boolean urgent = threshold.equals(thresholds.getLast());
        p.put("Dias restantes", String.valueOf(days));
        p.put("Umbral", threshold + " dias");
        String title = (urgent ? "URGENTE: el " : "El ") + c.label() + " caduca en " + days + (days == 1 ? " dia" : " dias");
        return notifications.raise(rule, "CERT:" + c.key() + ":T" + threshold, urgent ? Severity.CRITICAL : rule.getSeverity(),
                title, p).isPresent();
    }
}
