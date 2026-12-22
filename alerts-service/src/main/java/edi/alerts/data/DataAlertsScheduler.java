package edi.alerts.data;

import edi.alerts.rules.AlertRuleRepository;
import edi.alerts.rules.DataAlertRule;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;

/** Cada minuto ejecuta las reglas DATA habilitadas cuya expresion cron ya les toca. */
@Component
public class DataAlertsScheduler {

    private static final Logger log = LoggerFactory.getLogger(DataAlertsScheduler.class);

    private final AlertRuleRepository rules;
    private final DataRuleRunner runner;
    private final Clock clock;
    private final ZoneId zone;

    public DataAlertsScheduler(AlertRuleRepository rules, DataRuleRunner runner, Clock clock,
            @Value("${alerts.zone:America/Guayaquil}") String zone) {
        this.rules = rules;
        this.runner = runner;
        this.clock = clock;
        this.zone = ZoneId.of(zone);
    }

    /** Admite el cron de 5 campos (minuto hora dia mes dia-semana) y el de Spring con segundos. */
    public static CronExpression parse(String cron) {
        if (cron == null || cron.isBlank()) {
            throw new IllegalArgumentException("La expresion cron es obligatoria");
        }
        String c = cron.strip().replaceAll("\\s+", " ");
        if (c.split(" ").length == 5) {
            c = "0 " + c;
        }
        try {
            return CronExpression.parse(c.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Expresion cron no valida: " + cron.strip(), e);
        }
    }

    @Scheduled(fixedDelayString = "${alerts.data.tick-ms:60000}", initialDelayString = "${alerts.data.tick-ms:60000}")
    public void tick() {
        Instant now = clock.instant();
        for (DataAlertRule rule : rules.findEnabledDataRules()) {
            if (rule.isActive(now) && due(rule, now)) {
                try {
                    runner.run(rule.getId());
                } catch (RuntimeException e) {
                    log.error("Regla DATA {} no evaluada: {}", rule.getName(), e.toString());
                }
            }
        }
    }

    boolean due(DataAlertRule rule, Instant now) {
        Instant base = rule.getLastRunAt() != null ? rule.getLastRunAt() : rule.getUpdatedAt();
        ZonedDateTime next = parse(rule.getCron()).next(base.atZone(zone));
        return next != null && !next.toInstant().isAfter(now);
    }
}
