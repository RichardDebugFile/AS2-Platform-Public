package edi.alerts.ingest;

import edi.alerts.notify.NotificationService;
import edi.alerts.rules.AlertRuleRepository;
import edi.alerts.rules.ApiAlertRule;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Compara cada llamada informada por el gateway con las reglas API activas. Una notificacion por regla,
 * metodo, ruta y estado en cada hora: si fallan 200 peticiones iguales, llega un solo aviso.
 */
@Service
public class ApiEventEvaluator {

    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH", Locale.ROOT)
            .withZone(ZoneOffset.UTC);

    private final AlertRuleRepository rules;
    private final ApiCallEventRepository events;
    private final NotificationService notifications;
    private final Clock clock;
    private final DateTimeFormatter when;
    private final Duration retention;

    public ApiEventEvaluator(AlertRuleRepository rules, ApiCallEventRepository events,
            NotificationService notifications, Clock clock, @Value("${alerts.zone:America/Guayaquil}") String zone,
            @Value("${alerts.ingest.retention-days:30}") int retentionDays) {
        this.rules = rules;
        this.events = events;
        this.notifications = notifications;
        this.clock = clock;
        this.when = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss", Locale.ROOT).withZone(ZoneId.of(zone));
        this.retention = Duration.ofDays(retentionDays);
    }

    /** Devuelve cuantas reglas coincidieron con la llamada. */
    public int ingest(ApiCallEventRequest call) {
        Instant now = clock.instant();
        Instant at = call.timestamp() != null ? call.timestamp() : now;
        String method = call.method().toUpperCase(Locale.ROOT);
        int matched = 0;
        for (ApiAlertRule rule : rules.findEnabledApiRules()) {
            if (!rule.isActive(now) || !rule.matches(method, call.path(), call.status(), call.latencyMs())) {
                continue;
            }
            matched++;
            events.save(new ApiCallEvent(rule.getId(), call, at));
            String key = "API:" + rule.getId() + ":" + method + " " + call.path() + ":" + call.status() + ":"
                    + HOUR.format(at);
            notifications.raise(rule, key, rule.getSeverity(),
                    call.status() + " en " + method + " " + call.path(), payload(call, method, at));
        }
        return matched;
    }

    private Map<String, String> payload(ApiCallEventRequest c, String method, Instant at) {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("Llamada", method + " " + c.path());
        p.put("Estado HTTP", String.valueOf(c.status()));
        p.put("Latencia", c.latencyMs() + " ms");
        p.put("Hora", when.format(at));
        if (c.traceId() != null) {
            p.put("Traza", c.traceId());
        }
        if (c.clientIp() != null) {
            p.put("IP de origen", c.clientIp());
        }
        p.put("Repeticiones", "Las llamadas iguales de esta hora no generan otro aviso");
        return p;
    }

    /** Conserva el historico de llamadas el tiempo configurado (30 dias por defecto). */
    @Scheduled(cron = "${alerts.ingest.purge-cron:0 30 3 * * *}", zone = "${alerts.zone:America/Guayaquil}")
    public int purge() {
        return events.deleteOlderThan(clock.instant().minus(retention));
    }
}
