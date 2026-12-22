package edi.alerts.notify;

import edi.alerts.rules.AlertRule;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Direccion de correo que recibe los avisos de una regla. */
@Entity
@Table(name = "alert_subscription")
public class AlertSubscription {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "rule_id", nullable = false, updatable = false)
    private AlertRule rule;

    @Column(nullable = false, updatable = false, length = 254)
    private String email;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "created_by", nullable = false, updatable = false, length = 64)
    private String createdBy;

    protected AlertSubscription() {
    }

    public AlertSubscription(AlertRule rule, String email, Instant now, String actor) {
        this.id = UUID.randomUUID();
        this.rule = rule;
        this.email = email;
        this.createdAt = now;
        this.createdBy = actor;
    }

    public UUID getId() {
        return id;
    }

    public AlertRule getRule() {
        return rule;
    }

    public String getEmail() {
        return email;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getCreatedBy() {
        return createdBy;
    }
}
