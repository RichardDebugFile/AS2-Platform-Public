package edi.as2adapter.diagnostics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import edi.as2adapter.as2.As2Identity;
import edi.as2adapter.as2.LocalIdentity;
import edi.as2adapter.as2.TestPki;
import edi.as2adapter.outbound.OutboundService;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class DiagnosticsControllerTest {
    private static final String PUBLIC_AS2 = "https://as2.example.com/as2/receive";
    private static final As2Identity KEY = TestPki.identity("127.0.0.1");
    private final PartnerDiagnostics diagnostics = mock(PartnerDiagnostics.class);
    private final LocalIdentity identity = mock(LocalIdentity.class);

    @Test
    void sirveElPerfilYDescargaCertificadosSinClaveNiPeticionHttpAlSocio() throws Exception {
        var server = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var sawHttp = new AtomicBoolean();
        try {
            server.setHttpsConfigurator(new HttpsConfigurator(context()));
            server.createContext("/", exchange -> {
                sawHttp.set(true);
                exchange.close();
            });
            server.start();
            String endpoint = "https://127.0.0.1:" + server.getAddress().getPort();
            when(identity.as2Id()).thenReturn("PLATAFORMA");
            when(identity.get()).thenReturn(KEY);
            var mvc = MockMvcBuilders.standaloneSetup(new DiagnosticsController(diagnostics, identity, PUBLIC_AS2, endpoint)).build();
            mvc.perform(get("/api/as2/certificate/info")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.as2Id").value("PLATAFORMA")).andExpect(jsonPath("$.url").value(PUBLIC_AS2))
                    .andExpect(jsonPath("$.certificate.fingerprintSha256").value(TlsPresentation.info(KEY.certificate()).fingerprintSha256()));
            mvc.perform(get("/api/as2/certificate/download")).andExpect(status().isOk())
                    .andExpect(header().string("Content-Disposition", "attachment; filename=\"as2-public.pem\""))
                    .andExpect(content().string(containsString("BEGIN CERTIFICATE")))
                    .andExpect(content().string(not(containsString("PRIVATE KEY"))));
            mvc.perform(get("/api/as2/certificate/tls")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.fingerprintSha256").value(TlsPresentation.info(KEY.certificate()).fingerprintSha256()));
            mvc.perform(get("/api/as2/certificate/tls/download")).andExpect(status().isOk())
                    .andExpect(header().string("Content-Disposition", "attachment; filename=\"tls-public.pem\""))
                    .andExpect(content().string(TlsPresentation.info(KEY.certificate()).pem()));
            assertThat(sawHttp).isFalse();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void informaFaltaDeTlsYDelegaLasAccionesConIdentidadYConfirmacion() throws Exception {
        String plain = "http://as2.example.com/as2";
        var mvc = MockMvcBuilders.standaloneSetup(new DiagnosticsController(diagnostics, identity, plain, "")).build();
        when(diagnostics.presentedTls("SOCIO")).thenReturn(List.of());
        when(diagnostics.presentedTls("CAIDO")).thenThrow(new IOException("TLS"));
        when(diagnostics.sendTest("SOCIO", "admin", true, true)).thenReturn(new OutboundService.Outcome(
                UUID.randomUUID(), "<997@example.com>", "MDN_RECEIVED", "QUJD", true, "processed", null, 1));
        when(diagnostics.sendTest("SIN-MDN", null, false, false)).thenThrow(new IllegalArgumentException("Active el MDN"));

        assertThat(TlsPresentation.inspect(URI.create(plain), 100)).isEmpty();
        mvc.perform(get("/api/as2/certificate/tls")).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error").value(containsString("no presenta")));
        mvc.perform(get("/api/as2/partner-tls").param("partner", "SOCIO")).andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(get("/api/as2/partner-tls").param("partner", "CAIDO")).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error").value("No se pudo consultar el certificado TLS"));
        mvc.perform(post("/api/as2/partner-test").param("partner", "SOCIO").param("confirmProduction", "true")
                .header("X-User-Name", "admin").header("X-User-Admin", "true"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("MDN_RECEIVED"));
        mvc.perform(post("/api/as2/partner-test").param("partner", "SIN-MDN")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Active el MDN"));
    }

    private static SSLContext context() throws Exception {
        KeyStore keys = KeyStore.getInstance("PKCS12");
        keys.load(null, null);
        char[] password = new char[0];
        keys.setKeyEntry("tls", KEY.key(), password, new Certificate[]{KEY.certificate()});
        var manager = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        manager.init(keys, password);
        var ssl = SSLContext.getInstance("TLS");
        ssl.init(manager.getKeyManagers(), null, null);
        return ssl;
    }
}
