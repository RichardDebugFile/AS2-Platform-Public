package edi.alerts.notify;

import edi.alerts.audit.AuditClient;
import edi.alerts.audit.AuditEvent;
import edi.alerts.audit.AuditEventTypes;
import edi.alerts.rules.AlertRule;
import edi.alerts.rules.Severity;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Crea, cierra y gestiona los avisos. Un aviso por clave de deduplicacion mientras siga abierto: si ya
 * existe, no se crea otro (ni se envia otro correo).
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final AlertNotificationRepository notifications;
    private final DeliveryAttemptRepository attempts;
    private final AuditClient audit;
    private final Clock clock;

    public NotificationService(AlertNotificationRepository notifications, DeliveryAttemptRepository attempts,
            AuditClient audit, Clock clock) {
        this.notifications = notifications;
        this.attempts = attempts;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * Abre un aviso si no hay otro abierto con la misma clave. En su propia transaccion: si dos eventos
     * llegan a la vez, el indice unico parcial rechaza el segundo y aqui se descarta sin error.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<AlertNotification> raise(AlertRule rule, String dedupKey, Severity severity, String title,
            Map<String, ?> payload) {
        if (notifications.findOpen(dedupKey).isPresent()) {
            return Optional.empty();
        }
        try {
            AlertNotification n = new AlertNotification(rule, dedupKey, severity, title, JSON.writeValueAsString(payload),
                    clock.instant());
            return Optional.of(notifications.saveAndFlush(n));
        } catch (DataIntegrityViolationException e) {
            log.debug("Aviso {} ya abierto por otra peticion", dedupKey);
            return Optional.empty();
        }
    }

    @Transactional(readOnly = true)
    public Optional<AlertNotification> findOpen(String dedupKey) {
        return notifications.findOpen(dedupKey);
    }

    /** Cierra el incidente abierto con esa clave: el problema ya no esta. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void resolve(String dedupKey) {
        notifications.findOpen(dedupKey).ifPresent(n -> n.resolve(clock.instant()));
    }

    /** Cierra los incidentes abiertos de la regla cuya clave no cumple {@code keep}. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int resolveOthers(UUID ruleId, Predicate<String> keep) {
        Instant now = clock.instant();
        int closed = 0;
        for (AlertNotification n : notifications.findOpenByRule(ruleId)) {
            if (!keep.test(n.getDedupKey())) {
                n.resolve(now);
                closed++;
            }
        }
        return closed;
    }

    @Transactional(readOnly = true)
    public Page<AlertNotification> list(NotificationStatus status, int page, int size) {
        PageRequest p = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, 100));
        return status == null ? notifications.findLatest(p) : notifications.findLatestByStatus(status, p);
    }

    @Transactional(readOnly = true)
    public AlertNotification get(UUID id) {
        return notifications.findWithRule(id).orElseThrow(() -> new NoSuchElementException("Aviso no encontrado"));
    }

    @Transactional(readOnly = true)
    public List<DeliveryAttempt> attemptsOf(UUID id) {
        return attempts.findByNotificationIdOrderByAttemptedAtDesc(id);
    }

    @Transactional
    public AlertNotification acknowledge(UUID id, String actor, String note) {
        AlertNotification n = get(id);
        n.acknowledge(actor, note, clock.instant());
        audit.publish(new AuditEvent(AuditEventTypes.NOTIFICATION_ACKNOWLEDGED, true, actor,
                "Aviso reconocido: " + n.getTitle() + (n.getAckNote() == null ? "" : " (" + n.getAckNote() + ")"),
                Map.of()));
        return n;
    }

    @Transactional
    public AlertNotification retry(UUID id) {
        AlertNotification n = get(id);
        n.retry();
        return n;
    }
}
