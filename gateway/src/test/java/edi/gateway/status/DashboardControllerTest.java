package edi.gateway.status;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;

class DashboardControllerTest {
    private static final Jwt JWT = Jwt.withTokenValue("sesion-de-prueba").header("alg", "RS256").subject("operador").build();
    private static final LocalDate FROM = LocalDate.parse("2026-11-01");
    private static final LocalDate TO = LocalDate.parse("2026-11-30");

    @Test
    void conservaLosDatosDeDocumentosCuandoLaFuenteDeSociosDevuelve503() throws Exception {
        var token = new AtomicReference<String>();
        var query = new AtomicReference<String>();
        var documents = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var partners = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            documents.createContext("/api/documents/dashboard", exchange -> {
                token.set(exchange.getRequestHeaders().getFirst("Authorization"));
                query.set(exchange.getRequestURI().getQuery());
                byte[] data = "{\"total\":12}".getBytes(StandardCharsets.UTF_8);
                try (exchange) {
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, data.length);
                    exchange.getResponseBody().write(data);
                }
            });
            partners.createContext("/internal/partners/dashboard", exchange -> {
                try (exchange) { exchange.sendResponseHeaders(503, -1); }
            });
            documents.start();
            partners.start();
            var dashboard = new DashboardController(url(documents), url(partners), 3000)
                    .dashboard(FROM, TO, "OUTBOUND", "SOCIO A&CO", JWT).block(Duration.ofSeconds(4));
            assertThat(dashboard.documents()).containsEntry("total", 12);
            assertThat(dashboard.unavailable()).containsExactly("partners");
            assertThat(dashboard.directory()).isEmpty();
            assertThat(token.get()).isEqualTo("Bearer sesion-de-prueba");
            assertThat(query.get()).contains("from=2026-11-01", "to=2026-11-30", "direction=OUTBOUND", "partner=SOCIO A&CO");
        } finally {
            documents.stop(0);
            partners.stop(0);
        }
    }

    @Test
    void rechazaUnRangoInvertidoAntesDeConsultarServicios() {
        var controller = new DashboardController("http://localhost:1", "http://localhost:2", 100);
        assertThatThrownBy(() -> controller.dashboard(TO, FROM, null, null, JWT))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
    }

    @Test
    void devuelveElDirectorioSinFiltrosCuandoFallaDocumentos() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            server.createContext("/api/documents/dashboard", exchange -> {
                try (exchange) { exchange.sendResponseHeaders(503, -1); }
            });
            server.createContext("/internal/partners/dashboard", exchange -> {
                byte[] data = "{\"partners\":[\"OPENAS2\"]}".getBytes(StandardCharsets.UTF_8);
                try (exchange) {
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, data.length);
                    exchange.getResponseBody().write(data);
                }
            });
            server.start();
            var result = new DashboardController(url(server), url(server), 3000)
                    .dashboard(null, null, null, null, JWT).block(Duration.ofSeconds(4));
            assertThat(result.documents()).isNull();
            assertThat(result.directory()).containsEntry("partners", java.util.List.of("OPENAS2"));
            assertThat(result.unavailable()).containsExactly("documents");
        } finally {
            server.stop(0);
        }
    }

    private static String url(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }
}
