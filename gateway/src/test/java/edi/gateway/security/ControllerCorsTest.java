package edi.gateway.security;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

/**
 * Los endpoints que responde el propio gateway llevan las mismas cabeceras CORS que las rutas
 * reenviadas. Sin ellas, la consola en :5173 (modo Windows) mostraba "No se pudo conectar con el
 * servidor" en Estado del sistema e Inicio aunque el gateway respondiera 200.
 *
 * <p>Los servicios apuntan a un puerto cerrado: el estado y el tablero responden igual (servicios
 * sin respuesta), sin depender de que haya algo levantado.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "PARTNERS_SERVICE_URL=http://127.0.0.1:1", "ALERTS_SERVICE_URL=http://127.0.0.1:1",
        "AUTH_SERVICE_URL=http://127.0.0.1:1", "DOCUMENTS_SERVICE_URL=http://127.0.0.1:1",
        "AS2_ADAPTER_URL=http://127.0.0.1:1",
        "gateway.system-status.timeout-ms=500", "gateway.dashboard.timeout-ms=500"})
@AutoConfigureWebTestClient
class ControllerCorsTest {

    static final String CONSOLA = "http://localhost:5173";
    static final String ADMIN = "jwt.admin";

    @Autowired
    WebTestClient client;

    @MockitoBean
    ReactiveJwtDecoder decoder;

    @BeforeEach
    void tokens() {
        when(decoder.decode(anyString())).thenReturn(Mono.error(new BadJwtException("token desconocido")));
        Instant now = Instant.now();
        when(decoder.decode(ADMIN)).thenReturn(Mono.just(Jwt.withTokenValue(ADMIN).header("alg", "RS256")
                .subject("admin").claim("roles", List.of("ADMIN"))
                .issuedAt(now).expiresAt(now.plusSeconds(300)).build()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/system/status", "/api/dashboard"})
    void respuesta_conCabecerasCors_paraLaConsola(String endpoint) {
        client.get().uri(endpoint)
                .header(HttpHeaders.ORIGIN, CONSOLA)
                .cookie("access_token", ADMIN)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, CONSOLA)
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/system/status", "/api/dashboard"})
    void preflight_conCabecerasCors(String endpoint) {
        client.options().uri(endpoint)
                .header(HttpHeaders.ORIGIN, CONSOLA)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, CONSOLA);
    }

    /** Un origen que no esta en la lista no recibe permiso: el navegador seguira bloqueandolo. */
    @ParameterizedTest
    @ValueSource(strings = {"/api/system/status", "/api/dashboard"})
    void origenAjeno_sinPermiso(String endpoint) {
        client.get().uri(endpoint)
                .header(HttpHeaders.ORIGIN, "http://otro.example")
                .cookie("access_token", ADMIN)
                .exchange()
                .expectStatus().isForbidden()
                .expectHeader().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);
    }
}
