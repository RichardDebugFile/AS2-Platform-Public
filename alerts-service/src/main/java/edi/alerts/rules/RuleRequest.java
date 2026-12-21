package edi.alerts.rules;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Alta o cambio de una regla. Segun el tipo se usa {@code api}, {@code data} o {@code thresholds} (CERT).
 */
public record RuleRequest(
        @NotBlank @Size(max = 120) String name,
        @NotNull Severity severity,
        @Valid ApiSpec api,
        @Valid DataSpec data,
        List<Integer> thresholds) {

    /** Llamadas que dispararan la regla. Metodo vacio: cualquiera; latencia vacia: cualquiera. */
    public record ApiSpec(
            @NotBlank @Size(max = 255) String pathPattern,
            @Size(max = 10) String method,
            @NotNull @Min(100) @Max(599) Integer statusMin,
            @NotNull @Min(100) @Max(599) Integer statusMax,
            @Min(0) Integer minLatencyMs) {
    }

    /** Consulta de solo lectura, cada cuanto se evalua y cuanto esperar antes de repetir el aviso. */
    public record DataSpec(
            @NotBlank @Size(max = 4000) String sql,
            @NotBlank @Size(max = 64) String cron,
            @Min(1) @Max(500) Integer maxRows,
            @Min(1) @Max(10080) Integer cooldownMinutes) {
    }
}
