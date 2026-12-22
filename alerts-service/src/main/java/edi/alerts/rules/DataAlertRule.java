package edi.alerts.rules;

import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import jakarta.persistence.PrimaryKeyJoinColumn;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Regla sobre una consulta de solo lectura que se evalua segun una expresion cron. El resultado de la
 * ultima ejecucion queda en la base, asi el enfriamiento sobrevive a un reinicio.
 */
@Entity
@Table(name = "data_alert_rule")
@DiscriminatorValue("DATA")
@PrimaryKeyJoinColumn(name = "rule_id")
public class DataAlertRule extends AlertRule {

    @Column(name = "sql_text", nullable = false, length = 4000)
    private String sqlText;

    @Column(nullable = false, length = 64)
    private String cron;

    @Column(name = "max_rows", nullable = false)
    private int maxRows;

    @Column(name = "cooldown_minutes", nullable = false)
    private int cooldownMinutes;

    @Column(name = "last_run_at")
    private Instant lastRunAt;

    @Column(name = "last_count")
    private Integer lastCount;

    @Column(name = "last_notified_at")
    private Instant lastNotifiedAt;

    @Column(name = "last_error", length = 500)
    private String lastError;

    protected DataAlertRule() {
    }

    public DataAlertRule(String name, Severity severity, Instant now, String actor) {
        super(name, severity, now, actor);
    }

    @Override
    public AlertKind getKind() {
        return AlertKind.DATA;
    }

    public void define(String sqlText, String cron, int maxRows, int cooldownMinutes) {
        boolean queryChanged = this.sqlText != null && !this.sqlText.equals(sqlText);
        this.sqlText = sqlText;
        this.cron = cron;
        this.maxRows = maxRows;
        this.cooldownMinutes = cooldownMinutes;
        if (queryChanged) {
            // Otra consulta: el conteo anterior ya no es comparable.
            this.lastCount = null;
            this.lastNotifiedAt = null;
        }
    }

    public void ran(Instant at, Integer count, String error) {
        this.lastRunAt = at;
        if (count != null) {
            this.lastCount = count;
        }
        this.lastError = error == null ? null : error.substring(0, Math.min(error.length(), 500));
    }

    public void notified(Instant at) {
        this.lastNotifiedAt = at;
    }

    public String getSqlText() {
        return sqlText;
    }

    public String getCron() {
        return cron;
    }

    public int getMaxRows() {
        return maxRows;
    }

    public int getCooldownMinutes() {
        return cooldownMinutes;
    }

    public Instant getLastRunAt() {
        return lastRunAt;
    }

    public Integer getLastCount() {
        return lastCount;
    }

    public Instant getLastNotifiedAt() {
        return lastNotifiedAt;
    }

    public String getLastError() {
        return lastError;
    }
}
