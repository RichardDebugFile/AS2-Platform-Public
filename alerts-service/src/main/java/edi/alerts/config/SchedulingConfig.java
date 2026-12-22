package edi.alerts.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Tareas periodicas (HU-21): envio de avisos, reglas DATA y vigilancia de certificados. Las pruebas las
 * apagan con {@code alerts.scheduling.enabled=false} y llaman a cada tarea con un reloj fijo.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "alerts.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
