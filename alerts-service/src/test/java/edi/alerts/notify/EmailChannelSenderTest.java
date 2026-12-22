package edi.alerts.notify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import edi.alerts.AlertsIntegrationTest;
import edi.alerts.rules.ApiAlertRule;
import edi.alerts.rules.Severity;
import edi.alerts.testsupport.FakeSmtpServer;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/** Envio de avisos por correo: a los suscriptores, con la severidad en el asunto, y cada intento registrado. */
class EmailChannelSenderTest extends AlertsIntegrationTest {

    @Autowired
    private EmailChannelSender sender;

    @Autowired
    private NotificationService service;

    private FakeSmtpServer smtp;
    private ApiAlertRule rule;

    @BeforeEach
    void setUp() throws Exception {
        smtp = new FakeSmtpServer(false);
        rule = new ApiAlertRule("Errores de documentos", Severity.HIGH, START, "admin");
        rule.define("/api/documents/**", null, 500, 599, null);
        rules.save(rule);
    }

    @AfterEach
    void tearDown() throws Exception {
        smtp.close();
    }

    private void configureSmtp() throws Exception {
        mvc.perform(put("/api/smtp-config").header("X-User-Name", "admin").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"host": "127.0.0.1", "port": %d, "security": "NONE", "fromAddress": "alertas@example.com"}
                        """.formatted(smtp.port()))).andExpect(status().isOk());
    }

    private AlertNotification raise(String key) {
        return service.raise(rule, key, Severity.CRITICAL, "503 en GET /api/documents/abc",
                Map.of("Estado HTTP", "503")).orElseThrow();
    }

    @Test
    void sinServidorDeCorreo_losAvisosEsperan() {
        raise("k1");

        assertThat(sender.dispatchPending()).isZero();
        assertThat(notifications.findAll().getFirst().getStatus()).isEqualTo(NotificationStatus.PENDING);
    }

    @Test
    void conSuscriptores_seEnviaYQuedaEnviado() throws Exception {
        configureSmtp();
        subscriptions.save(new AlertSubscription(rule, "ops@example.com", START, "admin"));
        subscriptions.save(new AlertSubscription(rule, "guardia@example.com", START, "admin"));
        AlertNotification n = raise("k2");

        assertThat(sender.dispatchPending()).isEqualTo(1);

        AlertNotification sent = notifications.findById(n.getId()).orElseThrow();
        assertThat(sent.getStatus()).isEqualTo(NotificationStatus.SENT);
        assertThat(sent.getSentAt()).isEqualTo(START);
        assertThat(smtp.received()).singleElement().satisfies(m -> {
            // RCPT TO llega con su forma SMTP: <correo>.
            assertThat(m.rcptTo()).containsExactlyInAnyOrder("<ops@example.com>", "<guardia@example.com>");
            assertThat(m.data()).contains("Errores de documentos").contains("Estado HTTP: 503");
        });
        assertThat(attempts.findByNotificationIdOrderByAttemptedAtDesc(n.getId())).singleElement()
                .satisfies(a -> assertThat(a.isSuccess()).isTrue());
        assertThat(sender.dispatchPending()).isZero();
    }

    @Test
    void asuntoConSeveridadYRegla() {
        AlertNotification n = notifications.findWithRule(raise("k3").getId()).orElseThrow();

        assertThat(sender.subject(n)).isEqualTo("[Crítica] Errores de documentos: 503 en GET /api/documents/abc");
        assertThat(sender.body(n)).contains("Regla: Errores de documentos").contains("Gravedad: Crítica");
    }

    @Test
    void sinSuscriptores_fallaYSePuedeReintentar() throws Exception {
        configureSmtp();
        AlertNotification n = raise("k4");

        sender.dispatchPending();

        AlertNotification failed = notifications.findById(n.getId()).orElseThrow();
        assertThat(failed.getStatus()).isEqualTo(NotificationStatus.FAILED);
        assertThat(failed.getLastError()).isEqualTo(EmailChannelSender.NO_SUBSCRIBERS);
        mvc.perform(get("/api/alerts/notifications/" + n.getId() + "/attempts"))
                .andExpect(jsonPath("$[0].success").value(false));

        subscriptions.save(new AlertSubscription(rule, "ops@example.com", START, "admin"));
        mvc.perform(post("/api/alerts/notifications/" + n.getId() + "/retry").header("X-User-Name", "admin"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));
        sender.dispatchPending();
        assertThat(notifications.findById(n.getId()).orElseThrow().getStatus()).isEqualTo(NotificationStatus.SENT);
        assertThat(notifications.findById(n.getId()).orElseThrow().getAttempts()).isEqualTo(2);
    }

    @Test
    void laTareaProgramada_guardaElAvisoComoEnviado() throws Exception {
        configureSmtp();
        subscriptions.save(new AlertSubscription(rule, "ops@example.com", START, "admin"));
        AlertNotification n = raise("k6");

        sender.scheduled();
        sender.scheduled();

        assertThat(notifications.findById(n.getId()).orElseThrow().getStatus()).isEqualTo(NotificationStatus.SENT);
        assertThat(smtp.received()).hasSize(1);
        assertThat(attempts.findByNotificationIdOrderByAttemptedAtDesc(n.getId())).hasSize(1);
    }

    @Test
    void servidorQueNoResponde_quedaFallidoConLaCausa() throws Exception {
        configureSmtp();
        subscriptions.save(new AlertSubscription(rule, "ops@example.com", START, "admin"));
        AlertNotification n = raise("k5");
        smtp.close();

        sender.dispatchPending();

        AlertNotification failed = notifications.findById(n.getId()).orElseThrow();
        assertThat(failed.getStatus()).isEqualTo(NotificationStatus.FAILED);
        assertThat(failed.getLastError()).startsWith("127.0.0.1:");
    }
}
