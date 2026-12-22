package edi.alerts.notify;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Cada intento de enviar un aviso por correo, con su resultado. */
@Entity
@Table(name = "delivery_attempt")
public class DeliveryAttempt {

    @Id
    private UUID id;

    @Column(name = "notification_id", nullable = false, updatable = false)
    private UUID notificationId;

    @Column(name = "attempted_at", nullable = false, updatable = false)
    private Instant attemptedAt;

    @Column(nullable = false, updatable = false)
    private int recipients;

    @Column(nullable = false, updatable = false)
    private boolean success;

    @Column(length = 500, updatable = false)
    private String error;

    protected DeliveryAttempt() {
    }

    DeliveryAttempt(UUID notificationId, Instant at, int recipients, boolean success, String error) {
        this.id = UUID.randomUUID();
        this.notificationId = notificationId;
        this.attemptedAt = at;
        this.recipients = recipients;
        this.success = success;
        this.error = error == null ? null : error.substring(0, Math.min(error.length(), 500));
    }

    public UUID getNotificationId() {
        return notificationId;
    }

    public Instant getAttemptedAt() {
        return attemptedAt;
    }

    public int getRecipients() {
        return recipients;
    }

    public boolean isSuccess() {
        return success;
    }

    public String getError() {
        return error;
    }
}
