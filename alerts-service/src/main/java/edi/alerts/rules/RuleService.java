package edi.alerts.rules;

import edi.alerts.ConflictException;
import edi.alerts.audit.AuditClient;
import edi.alerts.audit.AuditEvent;
import edi.alerts.audit.AuditEventTypes;
import edi.alerts.data.DataAlertsScheduler;
import edi.alerts.data.DataQueryValidator;
import edi.alerts.notify.AlertSubscriptionRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Alta, cambio, pausa, silencio y baja de reglas de alerta; cada cambio queda en la bitacora. */
@Service
public class RuleService {

    static final Set<String> METHODS = Set.of("GET", "POST", "PUT", "PATCH", "DELETE");
    static final long MAX_SNOOZE_MINUTES = 7L * 24 * 60;
    private static final int DEFAULT_MAX_ROWS = 50;
    private static final int DEFAULT_COOLDOWN = 60;

    private final AlertRuleRepository rules;
    private final AlertSubscriptionRepository subscriptions;
    private final AuditClient audit;
    private final Clock clock;

    public RuleService(AlertRuleRepository rules, AlertSubscriptionRepository subscriptions, AuditClient audit,
            Clock clock) {
        this.rules = rules;
        this.subscriptions = subscriptions;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<RuleView> list() {
        Instant now = clock.instant();
        return rules.findAllByOrderByNameAsc().stream().map(r -> view(r, now)).toList();
    }

    @Transactional(readOnly = true)
    public RuleView view(UUID id) {
        return view(get(id), clock.instant());
    }

    @Transactional(readOnly = true)
    public AlertRule get(UUID id) {
        return rules.findById(id).orElseThrow(() -> new NoSuchElementException("Regla no encontrada"));
    }

    @Transactional
    public RuleView createApi(RuleRequest req, String actor) {
        if (req.api() == null) {
            throw new IllegalArgumentException("Falta la definicion de la llamada (api)");
        }
        Instant now = clock.instant();
        ApiAlertRule r = new ApiAlertRule(uniqueName(req.name(), null), req.severity(), now, actor);
        defineApi(r, req.api());
        return created(rules.save(r), actor, now);
    }

    @Transactional
    public RuleView createData(RuleRequest req, String actor) {
        if (req.data() == null) {
            throw new IllegalArgumentException("Falta la consulta (data)");
        }
        Instant now = clock.instant();
        DataAlertRule r = new DataAlertRule(uniqueName(req.name(), null), req.severity(), now, actor);
        defineData(r, req.data());
        return created(rules.save(r), actor, now);
    }

    @Transactional
    public RuleView update(UUID id, RuleRequest req, String actor) {
        AlertRule r = get(id);
        r.setName(uniqueName(req.name(), id));
        r.setSeverity(req.severity());
        switch (r) {
            case ApiAlertRule a -> {
                if (req.api() == null) {
                    throw new IllegalArgumentException("Falta la definicion de la llamada (api)");
                }
                defineApi(a, req.api());
            }
            case DataAlertRule d -> {
                if (req.data() == null) {
                    throw new IllegalArgumentException("Falta la consulta (data)");
                }
                defineData(d, req.data());
            }
            case CertAlertRule c -> {
                if (req.thresholds() != null) {
                    c.setThresholds(req.thresholds());
                }
            }
            default -> throw new IllegalStateException("Tipo de regla desconocido");
        }
        Instant now = clock.instant();
        r.touched(now, actor);
        audit.publish(new AuditEvent(AuditEventTypes.RULE_UPDATED, true, actor,
                "Regla de alerta " + r.getKind() + " modificada: " + r.getName(), Map.of()));
        return view(r, now);
    }

    @Transactional
    public void delete(UUID id, String actor) {
        AlertRule r = get(id);
        if (r instanceof CertAlertRule) {
            throw new ConflictException("La regla de certificados no se puede eliminar; puede pausarla");
        }
        rules.delete(r);
        audit.publish(new AuditEvent(AuditEventTypes.RULE_DELETED, true, actor,
                "Regla de alerta " + r.getKind() + " eliminada: " + r.getName(), Map.of()));
    }

    @Transactional
    public RuleView setEnabled(UUID id, boolean enabled, String actor) {
        AlertRule r = get(id);
        Instant now = clock.instant();
        if (r.isEnabled() != enabled) {
            r.setEnabled(enabled);
            r.touched(now, actor);
            audit.publish(new AuditEvent(AuditEventTypes.RULE_UPDATED, true, actor,
                    "Regla de alerta " + (enabled ? "reanudada: " : "pausada: ") + r.getName(),
                    Map.of("enabled", new AuditEvent.Change(!enabled, enabled))));
        }
        return view(r, now);
    }

    /** Silencia la regla los minutos indicados: no genera avisos hasta esa hora. */
    @Transactional
    public RuleView snooze(UUID id, long minutes, String actor) {
        if (minutes < 1 || minutes > MAX_SNOOZE_MINUTES) {
            throw new IllegalArgumentException("El silencio debe durar entre 1 minuto y 7 dias");
        }
        AlertRule r = get(id);
        Instant now = clock.instant();
        Instant until = now.plus(Duration.ofMinutes(minutes));
        r.setSnoozedUntil(until);
        r.touched(now, actor);
        audit.publish(new AuditEvent(AuditEventTypes.RULE_UPDATED, true, actor,
                "Regla de alerta silenciada " + minutes + " min: " + r.getName(), Map.of()));
        return view(r, now);
    }

    @Transactional
    public RuleView unsnooze(UUID id, String actor) {
        AlertRule r = get(id);
        Instant now = clock.instant();
        if (r.getSnoozedUntil() != null) {
            r.setSnoozedUntil(null);
            r.touched(now, actor);
            audit.publish(new AuditEvent(AuditEventTypes.RULE_UPDATED, true, actor,
                    "Silencio de la regla quitado: " + r.getName(), Map.of()));
        }
        return view(r, now);
    }

    private RuleView created(AlertRule r, String actor, Instant now) {
        audit.publish(new AuditEvent(AuditEventTypes.RULE_CREATED, true, actor,
                "Regla de alerta " + r.getKind() + " creada: " + r.getName(), Map.of()));
        return view(r, now);
    }

    private RuleView view(AlertRule r, Instant now) {
        return RuleView.of(r, subscriptions.findByRule(r.getId()).size(), now);
    }

    private String uniqueName(String name, UUID id) {
        String n = name.strip();
        if (rules.nameTakenByOther(n, id == null ? new UUID(0, 0) : id)) {
            throw new IllegalArgumentException("Ya existe una regla con el nombre \"" + n + "\"");
        }
        return n;
    }

    private static void defineApi(ApiAlertRule r, RuleRequest.ApiSpec s) {
        String pattern = s.pathPattern().strip();
        if (!pattern.startsWith("/")) {
            throw new IllegalArgumentException("La ruta debe empezar con /, p. ej. /api/documents/**");
        }
        if (s.statusMin() > s.statusMax()) {
            throw new IllegalArgumentException("El estado minimo no puede ser mayor que el maximo");
        }
        String method = s.method() == null || s.method().isBlank() ? null : s.method().strip().toUpperCase(java.util.Locale.ROOT);
        if (method != null && !METHODS.contains(method)) {
            throw new IllegalArgumentException("Metodo HTTP no valido: " + s.method());
        }
        r.define(pattern, method, s.statusMin(), s.statusMax(), s.minLatencyMs());
    }

    private static void defineData(DataAlertRule r, RuleRequest.DataSpec s) {
        String sql = DataQueryValidator.validate(s.sql());
        DataAlertsScheduler.parse(s.cron());
        r.define(sql, s.cron().strip(), s.maxRows() == null ? DEFAULT_MAX_ROWS : s.maxRows(),
                s.cooldownMinutes() == null ? DEFAULT_COOLDOWN : s.cooldownMinutes());
    }
}
