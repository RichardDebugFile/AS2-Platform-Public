package edi.alerts.rules;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Regla para la consola, con su estado (activa, pausada o silenciada) y sus suscriptores. */
public record RuleView(UUID id, AlertKind kind, String name, Severity severity, boolean enabled,
        Instant snoozedUntil, String state, Instant updatedAt, String updatedBy, int subscribers,
        ApiView api, DataView data, CertView cert) {

    public record ApiView(String pathPattern, String method, int statusMin, int statusMax, Integer minLatencyMs) {
    }

    public record DataView(String sql, String cron, int maxRows, int cooldownMinutes, Instant lastRunAt,
            Integer lastCount, Instant lastNotifiedAt, String lastError) {
    }

    public record CertView(List<Integer> thresholds, Instant lastRunAt, String lastError) {
    }

    static RuleView of(AlertRule r, int subscribers, Instant now) {
        String state = !r.isEnabled() ? "PAUSED" : r.isActive(now) ? "ACTIVE" : "SNOOZED";
        ApiView api = r instanceof ApiAlertRule a
                ? new ApiView(a.getPathPattern(), a.getHttpMethod(), a.getStatusMin(), a.getStatusMax(), a.getMinLatencyMs())
                : null;
        DataView data = r instanceof DataAlertRule d
                ? new DataView(d.getSqlText(), d.getCron(), d.getMaxRows(), d.getCooldownMinutes(), d.getLastRunAt(),
                        d.getLastCount(), d.getLastNotifiedAt(), d.getLastError())
                : null;
        CertView cert = r instanceof CertAlertRule c ? new CertView(c.thresholdList(), c.getLastRunAt(), c.getLastError()) : null;
        Instant snooze = "SNOOZED".equals(state) ? r.getSnoozedUntil() : null;
        return new RuleView(r.getId(), r.getKind(), r.getName(), r.getSeverity(), r.isEnabled(), snooze, state,
                r.getUpdatedAt(), r.getUpdatedBy(), subscribers, api, data, cert);
    }
}
