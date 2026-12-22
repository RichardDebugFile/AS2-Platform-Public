package edi.alerts;

import edi.alerts.audit.AuditClient;
import edi.alerts.cert.CertificateSources;
import edi.alerts.ingest.ApiCallEventRepository;
import edi.alerts.notify.AlertNotificationRepository;
import edi.alerts.notify.AlertSubscriptionRepository;
import edi.alerts.notify.DeliveryAttemptRepository;
import edi.alerts.rules.AlertRuleRepository;
import edi.alerts.smtp.SmtpConfigRepository;
import edi.alerts.testsupport.MutableClock;
import edi.alerts.testsupport.TestKeys;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Contexto comun de las pruebas de HU-21 sobre H2: reloj movible, bitacora y fuentes de certificados
 * simuladas, base de las reglas DATA en otra H2 en memoria y token de ingesta generado al correr.
 */
@SpringBootTest(properties = {
    "spring.flyway.enabled=false",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.datasource.url=jdbc:h2:mem:alertsit;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "alerts.data.url=" + AlertsIntegrationTest.DATA_URL,
    "alerts.data.username=sa",
    "alerts.data.password=",
    "alerts.mail.timeout-ms=3000"
})
@AutoConfigureMockMvc
@Import(AlertsIntegrationTest.Clocks.class)
public abstract class AlertsIntegrationTest {

    public static final String DATA_URL = "jdbc:h2:mem:alertsdata;DB_CLOSE_DELAY=-1;MODE=PostgreSQL";
    public static final Instant START = Instant.parse("2026-12-01T13:00:00Z");
    protected static final String TOKEN = TestKeys.aes256();

    @TestConfiguration
    static class Clocks {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(START);
        }
    }

    @DynamicPropertySource
    static void secrets(DynamicPropertyRegistry registry) {
        String key = TestKeys.aes256();
        registry.add("alerts.secret-key", () -> key);
        registry.add("alerts.ingest.token", () -> TOKEN);
    }

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected MutableClock clock;

    @Autowired
    protected AlertRuleRepository rules;

    @Autowired
    protected AlertNotificationRepository notifications;

    @Autowired
    protected AlertSubscriptionRepository subscriptions;

    @Autowired
    protected DeliveryAttemptRepository attempts;

    @Autowired
    protected ApiCallEventRepository events;

    @Autowired
    protected SmtpConfigRepository smtpConfig;

    @MockitoBean
    protected AuditClient audit;

    @MockitoBean
    protected CertificateSources certificates;

    @BeforeEach
    void cleanAlerts() {
        clock.set(START);
        attempts.deleteAll();
        notifications.deleteAll();
        events.deleteAll();
        subscriptions.deleteAll();
        rules.deleteAll();
        smtpConfig.deleteAll();
    }
}
