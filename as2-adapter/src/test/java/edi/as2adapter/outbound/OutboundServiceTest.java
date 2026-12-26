package edi.as2adapter.outbound;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsServer;
import edi.as2adapter.as2.As2Identity;
import edi.as2adapter.as2.LocalIdentity;
import edi.as2adapter.as2.SimulatedPartner;
import edi.as2adapter.as2.TestPki;
import edi.as2adapter.audit.AuditClient;
import edi.as2adapter.audit.AuditEvent;
import edi.as2adapter.documents.As2Documents;
import edi.as2adapter.partner.PartnerCertificates;
import edi.as2adapter.partner.PartnerDirectory;
import edi.as2adapter.partner.PartnerTls;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class OutboundServiceTest {

    private static final As2Identity LOCAL = TestPki.identity("plataforma.example");
    private static final As2Identity PEER = TestPki.identity("socio.example");
    private static final byte[] X12 = "ISA~\nGS~\nST~".getBytes(StandardCharsets.US_ASCII);
    private final UUID partnerId = UUID.randomUUID();
    private final UUID documentId = UUID.randomUUID();
    private final PartnerDirectory partners = mock(PartnerDirectory.class);
    private final As2Documents documents = mock(As2Documents.class);
    private final AuditClient audit = mock(AuditClient.class);
    private final LocalIdentity identity = mock(LocalIdentity.class);
    private final OutboundService service = new OutboundService(partners, new PartnerCertificates(3, true),
            new PartnerTls(300, false), identity, documents, audit);

    @BeforeEach
    void configure() throws Exception {
        when(identity.get()).thenReturn(LOCAL);
        when(identity.as2Id()).thenReturn("PLATAFORMA");
        when(identity.receiptAddress()).thenReturn("edi.plataforma@example.com");
        when(partners.certificates(partnerId, "ENCRYPTION")).thenReturn(List.of(certificate(PEER.certificate(), true)));
        when(partners.certificates(partnerId, "SIGNATURE")).thenReturn(List.of(certificate(PEER.certificate(), true)));
        when(documents.ingest(eq("SOCIO"), eq("OUTBOUND"), eq(X12), any(), eq("operador")))
                .thenReturn(new As2Documents.Ingested("CREATED",
                        new As2Documents.Document(documentId, "CREATED", "850", "SOCIO", "OUTBOUND")));
    }

    @Test
    void registraElMdnVerificadoYPublicaDocumentoEnviado() throws Exception {
        var received = new AtomicReference<String>();
        var partner = SimulatedPartner.start(PEER, LOCAL.certificate(), new AtomicReference<>("processed"), received);
        try {
            target("http://127.0.0.1:" + partner.getAddress().getPort() + "/as2", true);

            var result = service.send("SOCIO", X12, "orden.edi", "operador");

            assertThat(result.status()).isEqualTo("MDN_RECEIVED");
            assertThat(result.documentId()).isEqualTo(documentId);
            assertThat(result.mdnReceived()).isTrue();
            assertThat(received.get()).isEqualTo("ISA~\r\nGS~\r\nST~");
            var completion = ArgumentCaptor.forClass(As2Documents.Result.class);
            verify(documents).complete(eq(documentId), completion.capture());
            assertThat(completion.getValue().receipt().micMatches()).isTrue();
            assertThat(completion.getValue().receipt().signatureValid()).isTrue();
            assertThat(completion.getValue().receipt().rawMdn()).contains("multipart/signed", result.messageId());
            verify(audit).publish(new AuditEvent("DOCUMENT_SENT", "SUCCESS", "SOCIO", result.messageId(),
                    "Envío AS2 confirmado"));
        } finally {
            partner.stop(0);
        }
    }

    @Test
    void guardaComoFallidoElMdnConErrorYDevuelveElMotivo() throws Exception {
        var partner = SimulatedPartner.start(PEER, LOCAL.certificate(), new AtomicReference<>("decryption-failed"),
                new AtomicReference<>());
        try {
            target("http://127.0.0.1:" + partner.getAddress().getPort() + "/as2", true);

            var result = service.send("SOCIO", X12, "orden.edi", "operador");

            assertThat(result.status()).isEqualTo("SEND_FAILED");
            assertThat(result.reason()).contains("decryption-failed");
            var completion = ArgumentCaptor.forClass(As2Documents.Result.class);
            verify(documents).complete(eq(documentId), completion.capture());
            assertThat(completion.getValue().status()).isEqualTo("SEND_FAILED");
            assertThat(completion.getValue().receipt().disposition()).contains("decryption-failed");
            verify(audit).publish(new AuditEvent("DOCUMENT_SEND_FAILED", "FAILURE", "SOCIO", result.messageId(), result.reason()));
        } finally {
            partner.stop(0);
        }
    }

    @Test
    void tlsRechazaElServidorSinCertificadoYLoAdmiteAlCargarlo() throws Exception {
        As2Identity endpoint = TestPki.identity("localhost");
        var server = HttpsServer.create(new InetSocketAddress("localhost", 0), 0);
        try {
            server.setHttpsConfigurator(new HttpsConfigurator(serverContext(endpoint)));
            server.createContext("/as2", exchange -> {
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
            });
            server.start();
            target("https://localhost:" + server.getAddress().getPort() + "/as2", false);

            var rejected = service.send("SOCIO", X12, "orden.edi", "operador");
            assertThat(rejected.status()).isEqualTo("SEND_FAILED");
            assertThat(rejected.reason()).contains("certificado SSL");

            when(partners.certificates(partnerId, "SSL")).thenReturn(List.of(certificate(endpoint.certificate(), true)));
            assertThat(service.send("SOCIO", X12, "orden.edi", "operador").status()).isEqualTo("DELIVERED");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void reintentaElMismoMensajeHastaQueElSocioResponde() throws Exception {
        var attempts = new CopyOnWriteArrayList<String>();
        var peer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var answering = SimulatedPartner.start(PEER, LOCAL.certificate(), new AtomicReference<>("processed"),
                new AtomicReference<>());
        try {
            // Dos fallos temporales y luego la respuesta real del socio.
            peer.createContext("/as2", exchange -> {
                byte[] body = exchange.getRequestBody().readAllBytes();
                attempts.add(exchange.getRequestHeaders().getFirst("Message-ID") + " " + Arrays.hashCode(body));
                if (attempts.size() < 3) {
                    exchange.sendResponseHeaders(503, -1);
                    exchange.close();
                    return;
                }
                forward(exchange, body, answering.getAddress().getPort());
            });
            peer.start();
            target("http://127.0.0.1:" + peer.getAddress().getPort() + "/as2", true, 3, 10);

            var result = service.send("SOCIO", X12, "orden.edi", "operador");

            assertThat(result.status()).isEqualTo("MDN_RECEIVED");
            assertThat(result.attempts()).isEqualTo(3);
            assertThat(attempts).hasSize(3);
            assertThat(attempts.stream().distinct()).as("mismo Message-ID y contenido").hasSize(1);
            verify(audit).publish(new AuditEvent("DOCUMENT_SEND_RETRY", "FAILURE", "SOCIO", result.messageId(),
                    "Intento 1 fallido: El socio respondio HTTP 503 sin MDN"));
            verify(audit).publish(new AuditEvent("DOCUMENT_SENT", "SUCCESS", "SOCIO", result.messageId(),
                    "Envío AS2 confirmado tras 3 intentos"));
        } finally {
            peer.stop(0);
            answering.stop(0);
        }
    }

    @Test
    void agotaLosReintentosYGuardaElUltimoMotivo() throws Exception {
        var peer = SimulatedPartner.start(PEER, LOCAL.certificate(), new AtomicReference<>("http-500"),
                new AtomicReference<>());
        try {
            target("http://127.0.0.1:" + peer.getAddress().getPort() + "/as2", true, 2, 0);

            var result = service.send("SOCIO", X12, "orden.edi", "operador");

            assertThat(result.status()).isEqualTo("SEND_FAILED");
            assertThat(result.attempts()).isEqualTo(3);
            assertThat(result.reason()).isEqualTo("El socio respondio HTTP 500 sin MDN (3 intentos)");
            verify(documents).complete(documentId, new As2Documents.Result("SEND_FAILED", result.reason(), null));
        } finally {
            peer.stop(0);
        }
    }

    @Test
    void noReintentaUnMdnConError() throws Exception {
        var peer = SimulatedPartner.start(PEER, LOCAL.certificate(), new AtomicReference<>("decryption-failed"),
                new AtomicReference<>());
        try {
            target("http://127.0.0.1:" + peer.getAddress().getPort() + "/as2", true, 5, 0);

            var result = service.send("SOCIO", X12, "orden.edi", "operador");

            assertThat(result.status()).isEqualTo("SEND_FAILED");
            assertThat(result.attempts()).isEqualTo(1);
        } finally {
            peer.stop(0);
        }
    }

    private static void forward(HttpExchange exchange, byte[] body, int port) throws IOException {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/as2"))
                .POST(HttpRequest.BodyPublishers.ofByteArray(body));
        for (String header : List.of("Message-ID", "AS2-From", "AS2-To", "Content-Type")) {
            request.header(header, exchange.getRequestHeaders().getFirst(header));
        }
        try (var http = HttpClient.newHttpClient(); exchange) {
            var response = http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
            exchange.getResponseHeaders().add("Content-Type", response.headers().firstValue("Content-Type").orElseThrow());
            exchange.sendResponseHeaders(response.statusCode(), response.body().length);
            exchange.getResponseBody().write(response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
    }

    private void target(String url, boolean mdn) {
        target(url, mdn, null, null);
    }

    private void target(String url, boolean mdn, Integer retries, Integer waitMillis) {
        var partner = new PartnerDirectory.Partner(partnerId, "SOCIO", null, url, "RSA_SHA256", "AES256", "SHA256",
                2, 5, mdn, mdn, "SYNC", null, true, true, null, retries, waitMillis);
        when(partners.find("SOCIO")).thenReturn(new PartnerDirectory.Agreement(partner, null, null));
    }

    @Test
    void exigeMdnSincronoFirmadoParaElEnvioAutomatico() throws Exception {
        var peer = SimulatedPartner.start(PEER, LOCAL.certificate(), new AtomicReference<>("processed"),
                new AtomicReference<>());
        try {
            var partner = new PartnerDirectory.Partner(partnerId, "SOCIO", null,
                    "http://127.0.0.1:" + peer.getAddress().getPort() + "/as2",
                    "RSA_SHA256", "AES256", "SHA256", 2, 5, true, false, "ASYNC", null, false, true);
            when(partners.find("SOCIO")).thenReturn(new PartnerDirectory.Agreement(partner, null, null));
            when(documents.ingestWatched(eq("SOCIO"), eq(X12), any())).thenReturn(new As2Documents.Ingested("CREATED",
                    new As2Documents.Document(documentId, "CREATED", "850", "SOCIO", "OUTBOUND")));

            var result = service.sendWatched("SOCIO", X12, "orden.edi");

            assertThat(result.status()).isEqualTo("MDN_RECEIVED");
            var completion = ArgumentCaptor.forClass(As2Documents.Result.class);
            verify(documents).complete(eq(documentId), completion.capture());
            assertThat(completion.getValue().receipt().signatureValid()).isTrue();
            assertThat(completion.getValue().receipt().micMatches()).isTrue();
        } finally {
            peer.stop(0);
        }
    }

    @Test
    void registraPendienteAntesDelCallbackAsincrono() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var callback = new AtomicReference<String>();
        server.createContext("/as2", exchange -> {
            callback.set(exchange.getRequestHeaders().getFirst("Receipt-Delivery-Option"));
            exchange.getRequestBody().transferTo(java.io.OutputStream.nullOutputStream());
            byte[] transportAck = "Entrega aceptada".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            try (exchange) {
                exchange.sendResponseHeaders(200, transportAck.length);
                exchange.getResponseBody().write(transportAck);
            }
        });
        server.start();
        try {
            var partner = new PartnerDirectory.Partner(partnerId, "SOCIO", null,
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/as2",
                    "RSA_SHA256", "AES256", "SHA256", 2, 5, true, true, "ASYNC", null, true, true);
            when(partners.find("SOCIO")).thenReturn(new PartnerDirectory.Agreement(partner, null, null));
            var result = service.send("SOCIO", X12, "orden.edi", "operador");
            assertThat(result.status()).isEqualTo("MDN_PENDING");
            assertThat(callback.get()).isEqualTo("https://localhost/internal/as2/mdn-callback");
            verify(documents).complete(documentId, new As2Documents.Result("MDN_PENDING", null, null));
        } finally {
            server.stop(0);
        }
    }

    private static PartnerDirectory.Certificate certificate(X509Certificate x509, boolean preferred) throws Exception {
        return new PartnerDirectory.Certificate(preferred, x509.getNotBefore().toInstant(), x509.getNotAfter().toInstant(),
                "-----BEGIN CERTIFICATE-----\n" + Base64.getMimeEncoder().encodeToString(x509.getEncoded())
                        + "\n-----END CERTIFICATE-----");
    }

    private static SSLContext serverContext(As2Identity endpoint) throws Exception {
        char[] password = UUID.randomUUID().toString().toCharArray();
        KeyStore store = KeyStore.getInstance("PKCS12");
        store.load(null, null);
        store.setKeyEntry("server", endpoint.key(), password, new X509Certificate[] {endpoint.certificate()});
        var keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keys.init(store, password);
        var context = SSLContext.getInstance("TLS");
        context.init(keys.getKeyManagers(), null, null);
        return context;
    }
}
