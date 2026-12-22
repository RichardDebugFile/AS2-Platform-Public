package edi.alerts.web;

import edi.alerts.notify.AlertNotification;
import edi.alerts.notify.DeliveryAttempt;
import edi.alerts.notify.NotificationService;
import edi.alerts.notify.NotificationStatus;
import edi.alerts.rules.AlertKind;
import edi.alerts.rules.Severity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Avisos generados por las reglas: consultar, reconocer y reintentar el envio (HU-21). */
@RestController
@RequestMapping("/api/alerts/notifications")
public class NotificationsController {

    private final NotificationService notifications;

    public NotificationsController(NotificationService notifications) {
        this.notifications = notifications;
    }

    public record NotificationView(UUID id, UUID ruleId, String ruleName, AlertKind kind, Severity severity,
            String title, String payload, NotificationStatus status, Instant createdAt, Instant sentAt, int attempts,
            String lastError, String acknowledgedBy, Instant acknowledgedAt, String ackNote, Instant resolvedAt) {

        static NotificationView of(AlertNotification n) {
            return new NotificationView(n.getId(), n.getRule().getId(), n.getRule().getName(), n.getRule().getKind(),
                    n.getSeverity(), n.getTitle(), n.getPayload(), n.getStatus(), n.getCreatedAt(), n.getSentAt(),
                    n.getAttempts(), n.getLastError(), n.getAcknowledgedBy(), n.getAcknowledgedAt(), n.getAckNote(),
                    n.getResolvedAt());
        }
    }

    public record PageView(List<NotificationView> items, long total, int page, int size) {
    }

    public record AttemptView(Instant attemptedAt, int recipients, boolean success, String error) {
        static AttemptView of(DeliveryAttempt a) {
            return new AttemptView(a.getAttemptedAt(), a.getRecipients(), a.isSuccess(), a.getError());
        }
    }

    public record AckRequest(@Size(max = 500) String note) {
    }

    @GetMapping
    public PageView list(@RequestParam(required = false) NotificationStatus status,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        Page<AlertNotification> p = notifications.list(status, page, size);
        return new PageView(p.getContent().stream().map(NotificationView::of).toList(), p.getTotalElements(),
                p.getNumber(), p.getSize());
    }

    @GetMapping("/{id}")
    public NotificationView get(@PathVariable UUID id) {
        return NotificationView.of(notifications.get(id));
    }

    @GetMapping("/{id}/attempts")
    public List<AttemptView> attempts(@PathVariable UUID id) {
        notifications.get(id);
        return notifications.attemptsOf(id).stream().map(AttemptView::of).toList();
    }

    @PostMapping("/{id}/acknowledge")
    public NotificationView acknowledge(@PathVariable UUID id, @Valid @RequestBody(required = false) AckRequest req,
            @RequestHeader(name = SmtpConfigController.USER_HEADER, required = false) String user) {
        return NotificationView.of(notifications.acknowledge(id, SmtpConfigController.actor(user),
                req == null ? null : req.note()));
    }

    @PostMapping("/{id}/retry")
    public NotificationView retry(@PathVariable UUID id) {
        return NotificationView.of(notifications.retry(id));
    }
}
