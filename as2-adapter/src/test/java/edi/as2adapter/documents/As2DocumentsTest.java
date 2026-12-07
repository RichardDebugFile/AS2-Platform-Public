package edi.as2adapter.documents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import edi.as2adapter.as2.As2Exception;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class As2DocumentsTest {
    @Test
    void obtieneEl997DelRepositorioYPropagaSusFallos() throws Exception {
        byte[] payload = "ISA*997".getBytes(StandardCharsets.US_ASCII);
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            server.createContext("/internal/as2/test997", exchange -> {
                var good = "POST".equals(exchange.getRequestMethod())
                        && "sender=PLATAFORMA&receiver=SOCIO".equals(exchange.getRequestURI().getQuery());
                try (exchange) {
                    exchange.sendResponseHeaders(good ? 200 : 400, good ? payload.length : -1);
                    if (good) exchange.getResponseBody().write(payload);
                }
            });
            server.start();
            var client = new As2Documents("http://127.0.0.1:" + server.getAddress().getPort());
            assertThat(client.connectivityAck("PLATAFORMA", "SOCIO")).isEqualTo(payload);
            assertThatThrownBy(() -> client.connectivityAck("PLATAFORMA", "NO-EXISTE"))
                    .isInstanceOf(As2Exception.class).hasMessageContaining("997 de prueba");
        } finally {
            server.stop(0);
        }
    }
}
