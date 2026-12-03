package edi.as2adapter.documents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import edi.as2adapter.as2.As2Exception;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class As2MdnClientTest {
    private static final UUID ID = UUID.fromString("2901862f-50ca-46a1-8bb2-3d570d141a7f");
    private static final UUID MISSING = UUID.fromString("6b90ad89-2ce8-4c23-9b05-75de7b33db89");

    @Test
    void consultaElDocumentoOriginalYRegistraAmbosTiposDeMdn() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            server.createContext("/api/documents/by-message-id", exchange -> {
                String query = exchange.getRequestURI().getQuery();
                switch (query) {
                    case "messageId=<original@example.com>" -> respond(exchange, 200, """
                            {"id":"%s","direction":"OUTBOUND","partnerAs2Name":"SOCIO","mic":"QUJD","micAlgorithm":"sha-256"}
                            """.formatted(ID));
                    case "messageId=<ausente@example.com>" -> respond(exchange, 404, "");
                    default -> respond(exchange, 503, "");
                }
            });
            server.createContext("/internal/as2/documents", exchange -> {
                String path = exchange.getRequestURI().getPath();
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                if ("PUT".equals(exchange.getRequestMethod()) && path.equals("/internal/as2/documents/" + ID + "/async-mdn")
                        && body.contains("MDN_RECEIVED")) {
                    respond(exchange, 200, "true");
                } else if (path.equals("/internal/as2/documents/" + ID + "/emitted-mdn")
                        && body.contains("ASYNC") && body.contains("true")) {
                    respond(exchange, 204, "");
                } else {
                    respond(exchange, 404, "");
                }
            });
            server.start();
            var client = new As2Documents("http://127.0.0.1:" + server.getAddress().getPort());
            var receipt = new As2Documents.Receipt("processed", "QUJD", true, true, "MDN");
            var result = new As2Documents.Result("MDN_RECEIVED", null, receipt);
            assertThat(client.original("<original@example.com>").id()).isEqualTo(ID);
            assertThat(client.original("<ausente@example.com>")).isNull();
            assertThatThrownBy(() -> client.original("<fallo@example.com>")).isInstanceOf(As2Exception.class);
            assertThat(client.completeAsynchronous(ID, result)).isTrue();
            assertThatThrownBy(() -> client.completeAsynchronous(MISSING, result)).isInstanceOf(As2Exception.class);
            client.recordEmitted(ID, receipt, "ASYNC", true);
            assertThatThrownBy(() -> client.recordEmitted(MISSING, receipt, "ASYNC", false)).isInstanceOf(As2Exception.class);
        } finally {
            server.stop(0);
        }
    }

    private static void respond(HttpExchange exchange, int status, String content) throws IOException {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        try (exchange) {
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) exchange.getResponseBody().write(bytes);
        }
    }
}
