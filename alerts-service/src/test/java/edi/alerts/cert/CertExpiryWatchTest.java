package edi.alerts.cert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import edi.alerts.AlertsIntegrationTest;
import edi.alerts.notify.AlertNotification;
import edi.alerts.rules.CertAlertRule;
import edi.alerts.rules.Severity;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.client.ResourceAccessException;

/** Vigilancia de caducidad con umbrales 30/15/7: un aviso por umbral, URGENTE en 7 y diario si caduco. */
class CertExpiryWatchTest extends AlertsIntegrationTest {

    @Autowired
    private CertExpiryWatch watch;

    private static final WatchedCertificate TLS = new WatchedCertificate("TLS:abcd", "certificado TLS de la plataforma",
            "CN=plataforma.example", START.plus(Duration.ofDays(200)));

    private static WatchedCertificate socioA(Instant validTo) {
        return new WatchedCertificate("PARTNER:1", "certificado de cifrado de SOCIO-A", "CN=socio-a.example", validTo);
    }

    @BeforeEach
    void tlsVigente() {
        when(certificates.ownTls()).thenReturn(TLS);
    }

    private List<AlertNotification> sorted() {
        return notifications.findAll().stream().sorted(Comparator.comparing(AlertNotification::getCreatedAt)).toList();
    }

    @Test
    void caducaEnCatorceDias_unAviso_quNoSeRepiteAlDiaSiguiente_yUrgenteAlCruzarSiete() {
        Instant validTo = START.plus(Duration.ofDays(14));
        when(certificates.partnerCertificates(anyInt())).thenReturn(List.of(socioA(validTo)));

        CertExpiryWatch.Outcome first = watch.run();
        assertThat(first.raised()).isEqualTo(1);
        assertThat(first.checked()).isEqualTo(2);
        AlertNotification n = notifications.findAll().getFirst();
        assertThat(n.getTitle()).isEqualTo("El certificado de cifrado de SOCIO-A caduca en 14 dias");
        assertThat(n.getPayload()).contains("15 dias");

        clock.advance(Duration.ofDays(1));
        assertThat(watch.run().raised()).isZero();

        clock.advance(Duration.ofDays(6));
        assertThat(watch.run().raised()).isEqualTo(1);
        AlertNotification urgent = sorted().getLast();
        assertThat(urgent.getTitle()).startsWith("URGENTE: el certificado de cifrado de SOCIO-A caduca en 7 dias");
        assertThat(urgent.getSeverity()).isEqualTo(Severity.CRITICAL);
    }

    @Test
    void caducado_avisaCadaDiaHastaReemplazarlo() {
        when(certificates.partnerCertificates(anyInt())).thenReturn(List.of(socioA(START.minus(Duration.ofDays(1)))));

        assertThat(watch.run().raised()).isEqualTo(1);
        assertThat(watch.run().raised()).isZero();
        clock.advance(Duration.ofDays(1));
        assertThat(watch.run().raised()).isEqualTo(1);
        assertThat(sorted().getFirst().getTitle()).startsWith("URGENTE: el certificado de cifrado de SOCIO-A caduco el");

        when(certificates.partnerCertificates(anyInt())).thenReturn(List.of());
        clock.advance(Duration.ofDays(1));
        assertThat(watch.run().raised()).isZero();
        assertThat(notifications.findAll()).noneMatch(AlertNotification::isOpen);
    }

    @Test
    void lejosDelUmbral_noAvisa() {
        when(certificates.partnerCertificates(anyInt())).thenReturn(List.of(socioA(START.plus(Duration.ofDays(31)))));

        assertThat(watch.run().raised()).isZero();
        assertThat(notifications.count()).isZero();
    }

    @Test
    void partnersNoResponde_registraElErrorYAvisaQueLaVigilanciaNoCorrio() {
        when(certificates.partnerCertificates(anyInt())).thenThrow(new ResourceAccessException("Connection refused"));

        CertExpiryWatch.Outcome out = watch.run();

        assertThat(out.errors()).singleElement().asString().startsWith("partners-service no respondio");
        AlertNotification n = notifications.findAll().getFirst();
        assertThat(n.getTitle()).isEqualTo("La vigilancia de certificados no pudo consultar todas las fuentes");
        CertAlertRule rule = rules.findCertRule().orElseThrow();
        assertThat(rule.getLastError()).contains("partners-service no respondio");
        assertThat(rule.getLastRunAt()).isEqualTo(START);
    }

    @Test
    void tlsPropioPorCaducar_tambienAvisa() {
        when(certificates.partnerCertificates(anyInt())).thenReturn(List.of());
        when(certificates.ownTls()).thenReturn(new WatchedCertificate("TLS:abcd", "certificado TLS de la plataforma",
                "CN=plataforma.example", START.plus(Duration.ofDays(5))));

        assertThat(watch.run().raised()).isEqualTo(1);
        assertThat(notifications.findAll().getFirst().getTitle())
                .isEqualTo("URGENTE: el certificado TLS de la plataforma caduca en 5 dias");
    }

    @Test
    void reglaPausada_noRevisa() throws Exception {
        CertAlertRule rule = watch.ensureRule();
        mvc.perform(post("/api/alerts/rules/" + rule.getId() + "/enabled").header("X-User-Name", "admin")
                .contentType("application/json").content("{\"enabled\": false}")).andExpect(status().isOk());
        when(certificates.partnerCertificates(anyInt())).thenReturn(List.of(socioA(START.plus(Duration.ofDays(3)))));

        assertThat(watch.run().checked()).isZero();
        assertThat(notifications.count()).isZero();
    }

    @Test
    void ejecutarAhora_desdeLaConsola() throws Exception {
        CertAlertRule rule = watch.ensureRule();
        when(certificates.partnerCertificates(anyInt())).thenReturn(List.of(socioA(START.plus(Duration.ofDays(10)))));

        mvc.perform(post("/api/alerts/rules/" + rule.getId() + "/run-now").header("X-User-Name", "admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.raised").value(1));
        assertThat(watch.ensureRule().getId()).isEqualTo(rule.getId());
    }
}
