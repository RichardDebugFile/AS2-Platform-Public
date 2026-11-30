package edi.as2adapter.inbound;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import edi.as2adapter.as2.LocalIdentity;
import edi.as2adapter.as2.MdnWriter;
import edi.as2adapter.as2.TestPki;
import edi.as2adapter.audit.AuditClient;
import edi.as2adapter.audit.AuditEvent;
import edi.as2adapter.documents.As2Documents;
import edi.as2adapter.partner.PartnerDirectory;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.server.ResponseStatusException;

class AsyncMdnControllerTest {
    private static final String ID = "<987@plataforma.example.com>";
    private static final String MIC = "YWJj";
    private final As2Documents documents = mock(As2Documents.class);
    private final PartnerDirectory directory = mock(PartnerDirectory.class);
    private final LocalIdentity local = mock(LocalIdentity.class);
    private final AuditClient audit = mock(AuditClient.class);
    private final AsyncMdnController controller = new AsyncMdnController(documents, directory, local, audit);
    private final UUID id = UUID.randomUUID();
    private final edi.as2adapter.as2.As2Identity signer = TestPki.identity("socio.example");

    @BeforeEach
    void configure() throws Exception {
        var partner = new PartnerDirectory.Partner(UUID.randomUUID(), "SOCIO", null, "https://socio.example/as2",
                "RSA_SHA256", "AES256", "SHA256", 2, 5, true, true, "ASYNC", null, true, true);
        when(directory.find("SOCIO")).thenReturn(new PartnerDirectory.Agreement(partner, null, null));
        var cert = signer.certificate();
        String pem = "-----BEGIN CERTIFICATE-----\n" + Base64.getMimeEncoder().encodeToString(cert.getEncoded())
                + "\n-----END CERTIFICATE-----";
        when(directory.certificates(partner.id(), "SIGNATURE")).thenReturn(List.of(
                new PartnerDirectory.Certificate(true, cert.getNotBefore().toInstant(), cert.getNotAfter().toInstant(), pem)));
        when(local.as2Id()).thenReturn("PLATAFORMA");
        when(documents.original(ID)).thenReturn(new As2Documents.OriginalDocument(id, "SOCIO", "OUTBOUND", MIC, "sha-256"));
    }

    @Test
    void autenticaYRelacionaElAcusePorMessageIdOriginal() {
        var body = MdnWriter.write(new MdnWriter.Report("SOCIO", ID, "processed", MIC, "sha-256"), signer);
        when(documents.completeAsynchronous(eq(id), any())).thenReturn(true, false);
        controller.receive("SOCIO", "PLATAFORMA", body.contentType(), body.content());
        controller.receive("SOCIO", "PLATAFORMA", body.contentType(), body.content());
        verify(audit).publish(new AuditEvent("MDN_RECEIVED", "SUCCESS", "SOCIO", ID, "MDN asíncrono verificado"));
    }

    @Test
    void elMdnFirmadoConMicDistintoFallaConAuditoria() {
        var body = MdnWriter.write(new MdnWriter.Report("SOCIO", ID, "processed", "eHl6", "sha-256"), signer);
        when(documents.completeAsynchronous(eq(id), any())).thenReturn(true);
        controller.receive("SOCIO", "PLATAFORMA", body.contentType(), body.content());
        var result = ArgumentCaptor.forClass(As2Documents.Result.class);
        verify(documents).completeAsynchronous(eq(id), result.capture());
        assertThat(result.getValue().status()).isEqualTo("MDN_FAILED");
        assertThat(result.getValue().receipt().micMatches()).isFalse();
        verify(audit).publish(new AuditEvent("MDN_MIC_MISMATCH", "FAILURE", "SOCIO", ID, result.getValue().detail()));
    }

    @Test
    void noActualizaElDocumentoAnteUnAcuseSinFirma() {
        var body = MdnWriter.write(new MdnWriter.Report("SOCIO", ID, "processed", MIC, "sha-256"), null);
        assertThatThrownBy(() -> controller.receive("SOCIO", "PLATAFORMA", body.contentType(), body.content()))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("403");
        verifyNoInteractions(documents, audit);
    }
}
