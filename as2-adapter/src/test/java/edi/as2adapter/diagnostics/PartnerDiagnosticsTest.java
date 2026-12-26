package edi.as2adapter.diagnostics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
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
import java.nio.channels.UnresolvedAddressException;
import java.nio.charset.StandardCharsets;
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
        var unresolved = new ConnectException();
        unresolved.initCause(new UnresolvedAddressException());
        assertThat(PartnerDiagnostics.connectionProblem(unresolved)).isEqualTo("DNS");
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

    @Test
    void enviaEl997DePruebaConLaIdentidadYAcuerdoDelSocio() {
        var agreement = configure("https://socio.example/as2", "PRODUCTION");
        byte[] ack = "ISA*997".getBytes(StandardCharsets.US_ASCII);
        when(identity.as2Id()).thenReturn("PLATAFORMA");
        when(documents.connectivityAck("PLATAFORMA", "ID-SOCIO")).thenReturn(ack);
        diagnostics.sendTest("SOCIO", "admin", true, true);
        verify(outbound).send(agreement, ack, "conectividad-997.edi", "admin");
    }

    @Test
    void usaElNombreLocalCuandoElAcuerdoNoDefineElAs2IdDelSocio() {
        var partner = new PartnerDirectory.Partner(UUID.randomUUID(), "SOCIO", null, "http://socio.example",
                null, null, null, 2, 3, true, true, "SYNC", null, true, true, "LOCAL", null, null);
        var agreement = new PartnerDirectory.Agreement(partner, null, null);
        when(directory.find("SOCIO")).thenReturn(agreement);
        when(identity.as2Id()).thenReturn("PLATAFORMA");
        byte[] ack = "ISA*997".getBytes(StandardCharsets.US_ASCII);
        when(documents.connectivityAck("PLATAFORMA", "SOCIO")).thenReturn(ack);
        diagnostics.sendTest("SOCIO", "operador", false, false);
        verify(outbound).send(agreement, ack, "conectividad-997.edi", "operador");
    }

    @Test
    void noEnviaEl997CuandoElSocioNoTieneMdnConfiguradoONoExiste() {
        var partner = new PartnerDirectory.Partner(UUID.randomUUID(), "SIN-MDN", "SOCIO", "http://socio.example",
                null, null, null, 2, 3, false, false, "SYNC", null, true, true, "LOCAL", null, null);
        when(directory.find("SIN-MDN")).thenReturn(new PartnerDirectory.Agreement(partner, null, null));
        assertThatThrownBy(() -> diagnostics.sendTest("SIN-MDN", "operador", false, false))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Active el MDN");
        assertThatThrownBy(() -> diagnostics.ping("NO-EXISTE"))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        verifyNoInteractions(documents, outbound);
    }

    @Test
    void unFalloDeConexionNoSeConfundeConUnaRespuestaHttp() throws IOException {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        server.start();
        server.stop(0);
        configure("https://127.0.0.1:" + port + "/as2", "LOCAL");
        var result = diagnostics.ping("SOCIO");
        assertThat(result.reachable()).isFalse();
        assertThat(result.httpStatus()).isNull();
        assertThat(result.problem()).isEqualTo("CONNECTION");
    }

    @Test
    void consultaElCertificadoSoloSiElAcuerdoUsaTls() throws IOException {
        configure("http://socio.example/as2", "LOCAL");
        assertThat(diagnostics.presentedTls("SOCIO")).isEmpty();
    }

    private PartnerDirectory.Agreement configure(String url, String state) {
        var partner = new PartnerDirectory.Partner(UUID.randomUUID(), "SOCIO", "ID-SOCIO", url, "RSA_SHA256",
                "AES256", "SHA256", 2, 3, true, true, "SYNC", null, true, true, state, null, null);
        var agreement = new PartnerDirectory.Agreement(partner, null, null);
        when(directory.find("SOCIO")).thenReturn(agreement);
        return agreement;
    }
}
