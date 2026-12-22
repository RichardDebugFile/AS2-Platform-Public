package edi.alerts.rules;

import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import jakarta.persistence.PrimaryKeyJoinColumn;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/** La vigilancia diaria de caducidad de certificados: una sola regla, creada por el servicio. */
@Entity
@Table(name = "cert_alert_rule")
@DiscriminatorValue("CERT")
@PrimaryKeyJoinColumn(name = "rule_id")
public class CertAlertRule extends AlertRule {

    public static final String DEFAULT_NAME = "Caducidad de certificados";

    /** Dias antes de la caducidad en que se avisa, separados por coma ("30,15,7"). */
    @Column(nullable = false, length = 60)
    private String thresholds;

    @Column(name = "last_run_at")
    private Instant lastRunAt;

    @Column(name = "last_error", length = 500)
    private String lastError;

    protected CertAlertRule() {
    }

    public CertAlertRule(Severity severity, List<Integer> thresholds, Instant now, String actor) {
        super(DEFAULT_NAME, severity, now, actor);
        setThresholds(thresholds);
    }

    @Override
    public AlertKind getKind() {
        return AlertKind.CERT;
    }

    /** Umbrales de mayor a menor, sin repetidos. */
    public List<Integer> thresholdList() {
        return Arrays.stream(thresholds.split(",")).map(String::strip).filter(s -> !s.isEmpty())
                .map(Integer::valueOf).distinct().sorted(Comparator.reverseOrder()).toList();
    }

    public void setThresholds(List<Integer> days) {
        if (days == null || days.isEmpty() || days.stream().anyMatch(d -> d == null || d < 1 || d > 365)) {
            throw new IllegalArgumentException("Los umbrales deben ser dias entre 1 y 365");
        }
        this.thresholds = days.stream().distinct().sorted(Comparator.reverseOrder()).map(String::valueOf)
                .collect(Collectors.joining(","));
    }

    public void ran(Instant at, String error) {
        this.lastRunAt = at;
        this.lastError = error == null ? null : error.substring(0, Math.min(error.length(), 500));
    }

    public Instant getLastRunAt() {
        return lastRunAt;
    }

    public String getLastError() {
        return lastError;
    }
}
