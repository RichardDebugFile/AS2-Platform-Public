package edi.alerts.notify;

import edi.alerts.ConflictException;
import edi.alerts.rules.AlertRule;
import edi.alerts.rules.Severity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Incidente generado por una regla. Mientras esta abierto ({@code resolvedAt} vacio) su clave de
 * deduplicacion es unica: el mismo problema no vuelve a notificarse.
 */
@Entity
@Table(name = "alert_notification")
public class AlertNotification {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "rule_id", nullable = false, updatable = false)
    private AlertRule rule;

    @Column(name = "dedup_key", nullable = false, updatable = false, length = 300)
    private String dedupKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Severity severity;

    @Column(nullable = false, length = 300)
    private String title;

    /** Datos del evento en JSON (campos legibles para el correo y la consola). */
    @Column(nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 14)
    private NotificationStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "last_error", length = 500)
    private String lastError;

    @Column(name = "acknowledged_by", length = 64)
    private String acknowledgedBy;

    @Column(name = "acknowledged_at")
    private Instant acknowledgedAt;

    @Column(name = "ack_note", length = 500)
    private String ackNote;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    protected AlertNotification() {
    }

    public AlertNotification(AlertRule rule, String dedupKey, Severity severity, String title, String payload,
            Instant now) {
        this.id = UUID.randomUUID();
        this.rule = rule;
        this.dedupKey = dedupKey;
        this.severity = severity;
        this.title = title.length() > 300 ? title.substring(0, 300) : title;
        this.payload = payload;
        this.status = NotificationStatus.PENDING;
        this.createdAt = now;
    }

    public boolean isOpen() {
        return resolvedAt == null;
    }

    void sent(Instant at) {
        this.status = NotificationStatus.SENT;
        this.sentAt = at;
        this.attempts++;
        this.lastError = null;
    }

    void failed(String error) {
        this.status = NotificationStatus.FAILED;
        this.attempts++;
        this.lastError = error == null ? null : error.substring(0, Math.min(error.length(), 500));
    }

    void retry() {
        if (status != NotificationStatus.FAILED) {
            throw new ConflictException("Solo se reintenta un aviso que fallo");
        }
        this.status = NotificationStatus.PENDING;
    }

    void acknowledge(String by, String note, Instant at) {
        if (status == NotificationStatus.ACKNOWLEDGED) {
            throw new ConflictException("El aviso ya fue reconocido");
        }
        this.status = NotificationStatus.ACKNOWLEDGED;
        this.acknowledgedBy = by;
        this.acknowledgedAt = at;
        this.ackNote = note == null || note.isBlank() ? null : note.strip();
    }

    void resolve(Instant at) {
        if (resolvedAt == null) {
            this.resolvedAt = at;
        }
    }

    public UUID getId() {
        return id;
    }

    public AlertRule getRule() {
        return rule;
    }

    public String getDedupKey() {
        return dedupKey;
    }

    public Severity getSeverity() {
        return severity;
    }

    public String getTitle() {
        return title;
    }

    public String getPayload() {
        return payload;
    }

    public NotificationStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public int getAttempts() {
        return attempts;
    }

    public String getLastError() {
        return lastError;
    }

    public String getAcknowledgedBy() {
        return acknowledgedBy;
    }

    public Instant getAcknowledgedAt() {
        return acknowledgedAt;
    }

    public String getAckNote() {
        return ackNote;
    }

    public Instant getResolvedAt() {
        return resolvedAt;
    }
}
