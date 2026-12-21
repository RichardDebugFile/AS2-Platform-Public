package edi.alerts.data;

import edi.alerts.notify.AlertNotification;
import edi.alerts.notify.NotificationService;
import edi.alerts.notify.NotificationStatus;
import edi.alerts.rules.AlertRuleRepository;
import edi.alerts.rules.DataAlertRule;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Evalua una regla DATA: ejecuta su consulta y decide si avisa. Se avisa cuando hay filas y cambio el
 * conteo o paso el enfriamiento; con cero filas el incidente se cierra. Un incidente reconocido no se
 * vuelve a avisar mientras siga abierto.
 */
@Component
public class DataRuleRunner {

    static final int SAMPLE_ROWS = 20;

    private final AlertRuleRepository rules;
    private final DataQueryExecutor executor;
    private final NotificationService notifications;
    private final Clock clock;

    public DataRuleRunner(AlertRuleRepository rules, DataQueryExecutor executor, NotificationService notifications,
            Clock clock) {
        this.rules = rules;
        this.executor = executor;
        this.notifications = notifications;
        this.clock = clock;
    }

    public static String dedupKey(UUID ruleId) {
        return "DATA:" + ruleId;
    }

    /** Resultado de una evaluacion: filas encontradas y si genero un aviso. */
    public record Outcome(int count, boolean truncated, boolean notified, String error) {
    }

    /**
     * Sin transaccion propia: cada aviso se abre o cierra en la suya y el estado de la regla se guarda al
     * final, asi la consulta (que puede tardar) no retiene bloqueos.
     */
    public Outcome run(UUID ruleId) {
        DataAlertRule rule = rules.findById(ruleId).filter(DataAlertRule.class::isInstance).map(DataAlertRule.class::cast)
                .orElseThrow(() -> new NoSuchElementException("Regla DATA no encontrada"));
        Instant now = clock.instant();
        QueryResult result;
        try {
            result = executor.run(rule.getSqlText(), rule.getMaxRows());
        } catch (DataQueryException | IllegalArgumentException e) {
            rule.ran(now, null, e.getMessage());
            rules.save(rule);
            return new Outcome(0, false, false, e.getMessage());
        }
        int count = result.count();
        String key = dedupKey(rule.getId());
        Integer previous = rule.getLastCount();
        rule.ran(now, count, null);
        if (count == 0) {
            notifications.resolve(key);
            rules.save(rule);
            return new Outcome(0, false, false, null);
        }
        Optional<AlertNotification> open = notifications.findOpen(key);
        if (open.isPresent() && open.get().getStatus() == NotificationStatus.ACKNOWLEDGED) {
            rules.save(rule);
            return new Outcome(count, result.truncated(), false, null);
        }
        boolean changed = previous == null || previous != count;
        boolean cooled = rule.getLastNotifiedAt() == null
                || !now.isBefore(rule.getLastNotifiedAt().plus(Duration.ofMinutes(rule.getCooldownMinutes())));
        if (!rule.isActive(now) || (!changed && !cooled)) {
            rules.save(rule);
            return new Outcome(count, result.truncated(), false, null);
        }
        notifications.resolve(key);
        boolean raised = notifications.raise(rule, key, rule.getSeverity(), title(rule.getName(), count, result.truncated()),
                payload(count, result)).isPresent();
        if (raised) {
            rule.notified(now);
        }
        rules.save(rule);
        return new Outcome(count, result.truncated(), raised, null);
    }

    static String title(String name, int count, boolean truncated) {
        String n = truncated ? "mas de " + count : String.valueOf(count);
        return name + ": " + n + (count == 1 && !truncated ? " fila" : " filas");
    }

    static Map<String, String> payload(int count, QueryResult r) {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("Filas", r.truncated() ? "mas de " + count : String.valueOf(count));
        String sample = r.rows().stream().limit(SAMPLE_ROWS)
                .map(row -> row.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue())
                        .collect(Collectors.joining(", ")))
                .collect(Collectors.joining("\n  ", "\n  ", ""));
        p.put("Filas afectadas", sample);
        return p;
    }
}
