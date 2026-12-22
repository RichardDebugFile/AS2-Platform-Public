package edi.alerts.ingest;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Llamada a la API que coincidio con una regla: el historico de lo que disparo cada alerta. */
@Entity
@Table(name = "api_call_event")
public class ApiCallEvent {

    @Id
    private UUID id;

    @Column(name = "rule_id", nullable = false, updatable = false)
    private UUID ruleId;

    @Column(name = "trace_id", length = 64, updatable = false)
    private String traceId;

    @Column(length = 40, updatable = false)
    private String service;

    @Column(nullable = false, length = 10, updatable = false)
    private String method;

    @Column(nullable = false, length = 500, updatable = false)
    private String path;

    @Column(nullable = false, updatable = false)
    private int status;

    @Column(name = "latency_ms", nullable = false, updatable = false)
    private long latencyMs;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "client_ip", length = 64, updatable = false)
    private String clientIp;

    protected ApiCallEvent() {
    }

    ApiCallEvent(UUID ruleId, ApiCallEventRequest r, Instant occurredAt) {
        this.id = UUID.randomUUID();
        this.ruleId = ruleId;
        this.traceId = r.traceId();
        this.service = r.service();
        this.method = r.method();
        this.path = r.path();
        this.status = r.status();
        this.latencyMs = r.latencyMs();
        this.occurredAt = occurredAt;
        this.clientIp = r.clientIp();
    }

    public UUID getRuleId() {
        return ruleId;
    }

    public String getPath() {
        return path;
    }

    public int getStatus() {
        return status;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }
}
