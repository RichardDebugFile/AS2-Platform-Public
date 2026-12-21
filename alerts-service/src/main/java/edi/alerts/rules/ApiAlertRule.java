package edi.alerts.rules;

import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import jakarta.persistence.PrimaryKeyJoinColumn;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Locale;
import org.springframework.util.AntPathMatcher;

/** Regla sobre las llamadas a la API que informa el gateway: ruta, metodo, rango de estado y latencia. */
@Entity
@Table(name = "api_alert_rule")
@DiscriminatorValue("API")
@PrimaryKeyJoinColumn(name = "rule_id")
public class ApiAlertRule extends AlertRule {

    private static final AntPathMatcher PATHS = new AntPathMatcher();

    @Column(name = "path_pattern", nullable = false, length = 255)
    private String pathPattern;

    /** Vacio: cualquier metodo. */
    @Column(name = "http_method", length = 10)
    private String httpMethod;

    @Column(name = "status_min", nullable = false)
    private int statusMin;

    @Column(name = "status_max", nullable = false)
    private int statusMax;

    /** Vacio: cualquier latencia. */
    @Column(name = "min_latency_ms")
    private Integer minLatencyMs;

    protected ApiAlertRule() {
    }

    public ApiAlertRule(String name, Severity severity, Instant now, String actor) {
        super(name, severity, now, actor);
    }

    @Override
    public AlertKind getKind() {
        return AlertKind.API;
    }

    /** La llamada coincide con la ruta, el metodo, el rango de estado y la latencia minima. */
    public boolean matches(String method, String path, int status, long latencyMs) {
        return PATHS.match(pathPattern, path)
                && (httpMethod == null || httpMethod.equalsIgnoreCase(method))
                && status >= statusMin && status <= statusMax
                && (minLatencyMs == null || latencyMs >= minLatencyMs);
    }

    public void define(String pathPattern, String httpMethod, int statusMin, int statusMax, Integer minLatencyMs) {
        this.pathPattern = pathPattern;
        this.httpMethod = httpMethod == null || httpMethod.isBlank() ? null : httpMethod.strip().toUpperCase(Locale.ROOT);
        this.statusMin = statusMin;
        this.statusMax = statusMax;
        this.minLatencyMs = minLatencyMs;
    }

    public String getPathPattern() {
        return pathPattern;
    }

    public String getHttpMethod() {
        return httpMethod;
    }

    public int getStatusMin() {
        return statusMin;
    }

    public int getStatusMax() {
        return statusMax;
    }

    public Integer getMinLatencyMs() {
        return minLatencyMs;
    }
}
