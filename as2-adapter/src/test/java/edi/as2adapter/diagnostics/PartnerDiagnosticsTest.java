package edi.as2adapter.diagnostics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpServer;
import edi.as2adapter.as2.LocalIdentity;
import edi.as2adapter.documents.As2Documents;
import edi.as2adapter.outbound.OutboundService;
import edi.as2adapter.partner.PartnerDirectory;
import edi.as2adapter.partner.PartnerTls;
import java.io.IOException;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.net.http.HttpTimeoutException;
import java.util.UUID;
import javax.net.ssl.SSLHandshakeException;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class PartnerDiagnosticsTest {

    private final PartnerDirectory directory = mock(PartnerDirectory.class);
    private final OutboundService outbound = mock(OutboundService.class);
    private final As2Documents documents = mock(As2Documents.class);
    private final LocalIdentity identity = mock(LocalIdentity.class);
    private final PartnerDiagnostics diagnostics = new PartnerDiagnostics(directory, new PartnerTls(300, false),
            outbound, documents, identity);

    @Test
    void consideraAlcanzableUnEndpointQueSoloPermitePost() throws IOException {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            server.createContext("/as2", exchange -> {
                exchange.sendResponseHeaders(405, -1);
                exchange.close();
            });
            server.start();
            configure("http://127.0.0.1:" + server.getAddress().getPort() + "/as2", "LOCAL");
            var ping = diagnostics.ping("SOCIO");
            assertThat(ping.reachable()).isTrue();
            assertThat(ping.httpStatus()).isEqualTo(405);
            assertThat(ping.elapsedMs()).isNotNegative();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void clasificaFallosDeTransporte() {
        assertThat(PartnerDiagnostics.connectionProblem(new SSLHandshakeException("certificate"))).isEqualTo("TLS");
        assertThat(PartnerDiagnostics.connectionProblem(new HttpTimeoutException("timeout"))).isEqualTo("TIMEOUT");
        assertThat(PartnerDiagnostics.connectionProblem(new UnknownHostException())).isEqualTo("DNS");
        assertThat(PartnerDiagnostics.connectionProblem(new ConnectException())).isEqualTo("CONNECTION");
        assertThat(PartnerDiagnostics.connectionProblem(new IOException())).isEqualTo("IO");
    }

    @Test
    void exigeAdminYConfirmacionParaProbarUnSocioEnProduccion() {
        configure("https://socio.example/as2", "PRODUCTION");
        assertThatThrownBy(() -> diagnostics.sendTest("SOCIO", "operador", false, true))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("403");
        assertThatThrownBy(() -> diagnostics.sendTest("SOCIO", "admin", true, false))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("403");
        verifyNoInteractions(documents, outbound);
    }

    private void configure(String url, String state) {
        var partner = new PartnerDirectory.Partner(UUID.randomUUID(), "SOCIO", "ID-SOCIO", url, "RSA_SHA256",
                "AES256", "SHA256", 2, 3, true, true, "SYNC", null, true, true, state);
        when(directory.find("SOCIO")).thenReturn(new PartnerDirectory.Agreement(partner, null, null));
    }
}
