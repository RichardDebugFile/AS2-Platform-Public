package edi.gateway.security;

import org.springframework.cloud.gateway.config.GlobalCorsProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.config.CorsRegistry;
import org.springframework.web.reactive.config.WebFluxConfigurer;

/**
 * CORS para los endpoints que responde el propio gateway ({@code /api/system/status},
 * {@code /api/dashboard}).
 *
 * <p>{@code globalcors} solo se aplica a las rutas que el gateway reenvia; los controladores propios
 * quedaban sin {@code Access-Control-Allow-Origin} y, con la consola en otro origen (modo Windows:
 * consola en :5173 y gateway en :8765), el navegador descartaba la respuesta. Se registra la misma
 * configuracion para que haya una sola fuente de verdad. En Docker la consola y la API comparten
 * origen y esto no cambia nada.</p>
 */
@Configuration
public class ControllerCorsConfig implements WebFluxConfigurer {

    private final GlobalCorsProperties globalCors;

    public ControllerCorsConfig(GlobalCorsProperties globalCors) {
        this.globalCors = globalCors;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        globalCors.getCorsConfigurations().forEach((pattern, config) -> registry.addMapping(pattern).combine(config));
    }
}
