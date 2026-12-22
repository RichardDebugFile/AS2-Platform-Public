package edi.alerts.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import edi.alerts.AlertsIntegrationTest;
import edi.alerts.notify.AlertNotification;
import edi.alerts.notify.NotificationStatus;
import edi.alerts.rules.DataAlertRule;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reglas DATA contra una base H2 aparte (la de los documentos en produccion): aviso al pasar de 0 a 3
 * filas, sin repetirse mientras el conteo siga igual dentro del enfriamiento, cierre con 0 filas.
 */
class DataRulesTest extends AlertsIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String SQL = "SELECT id, status FROM documents WHERE status = 'SENT' AND mdn_id IS NULL";

    @Autowired
    private DataRuleRunner runner;

    @Autowired
    private DataAlertsScheduler scheduler;

    @BeforeEach
    void documents() throws SQLException {
        exec("DROP TABLE IF EXISTS documents");
        exec("CREATE TABLE documents (id VARCHAR(20) PRIMARY KEY, status VARCHAR(20), mdn_id VARCHAR(20))");
    }

    private static void exec(String sql) throws SQLException {
        try (Connection c = DriverManager.getConnection(DATA_URL, "sa", ""); Statement s = c.createStatement()) {
            s.execute(sql);
        }
    }

    private static void sentWithoutMdn(int n) throws SQLException {
        for (int i = 0; i < n; i++) {
            exec("INSERT INTO documents VALUES ('D" + UUID.randomUUID().toString().substring(0, 8) + "', 'SENT', NULL)");
        }
    }

    private UUID createRule(String cron) throws Exception {
        String body = mvc.perform(post("/api/alerts/rules/data").header("X-User-Name", "admin")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"name": "Documentos sin MDN", "severity": "HIGH",
                                 "data": {"sql": "%s", "cron": "%s", "cooldownMinutes": 60}}
                                """.formatted(SQL, cron)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.maxRows").value(50))
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JSON.readTree(body).get("id").asString());
    }

    @Test
    void deCeroATres_avisaConLasFilas_yNoSeRepiteDentroDelEnfriamiento() throws Exception {
        UUID id = createRule("*/15 * * * *");

        assertThat(runner.run(id).notified()).isFalse();
        sentWithoutMdn(3);
        DataRuleRunner.Outcome first = runner.run(id);

        assertThat(first.count()).isEqualTo(3);
        assertThat(first.notified()).isTrue();
        List<AlertNotification> all = notifications.findAll();
        assertThat(all).hasSize(1);
        assertThat(all.getFirst().getTitle()).isEqualTo("Documentos sin MDN: 3 filas");
        assertThat(all.getFirst().getPayload()).contains("STATUS=SENT");

        clock.advance(Duration.ofMinutes(15));
        assertThat(runner.run(id).notified()).isFalse();
        clock.advance(Duration.ofMinutes(30));
        assertThat(runner.run(id).notified()).isFalse();
        assertThat(notifications.count()).isEqualTo(1);

        DataAlertRule rule = (DataAlertRule) rules.findById(id).orElseThrow();
        assertThat(rule.getLastCount()).isEqualTo(3);
        assertThat(rule.getLastNotifiedAt()).isEqualTo(START);
    }

    @Test
    void cambiaElConteoOPasaElEnfriamiento_vuelveAAvisar() throws Exception {
        UUID id = createRule("*/15 * * * *");
        sentWithoutMdn(3);
        runner.run(id);

        sentWithoutMdn(1);
        clock.advance(Duration.ofMinutes(15));
        assertThat(runner.run(id).notified()).isTrue();

        clock.advance(Duration.ofMinutes(61));
        assertThat(runner.run(id).notified()).isTrue();
        assertThat(notifications.findAll()).filteredOn(AlertNotification::isOpen).hasSize(1);
        assertThat(notifications.count()).isEqualTo(3);
    }

    @Test
    void conCeroFilas_cierraElIncidente() throws Exception {
        UUID id = createRule("*/15 * * * *");
        sentWithoutMdn(2);
        runner.run(id);

        exec("UPDATE documents SET mdn_id = 'M1'");
        clock.advance(Duration.ofMinutes(15));
        runner.run(id);

        assertThat(notifications.findAll().getFirst().isOpen()).isFalse();
    }

    @Test
    void incidenteReconocido_noSeRepiteAunqueCambieElConteo() throws Exception {
        UUID id = createRule("*/15 * * * *");
        sentWithoutMdn(3);
        runner.run(id);
        UUID n = notifications.findAll().getFirst().getId();
        mvc.perform(post("/api/alerts/notifications/" + n + "/acknowledge").header("X-User-Name", "operador")
                .contentType(MediaType.APPLICATION_JSON).content("{\"note\": \"Revisando con el socio\"}"))
                .andExpect(status().isOk());

        sentWithoutMdn(2);
        clock.advance(Duration.ofHours(2));

        assertThat(runner.run(id).notified()).isFalse();
        assertThat(notifications.findById(n).orElseThrow().getStatus()).isEqualTo(NotificationStatus.ACKNOWLEDGED);
    }

    @Test
    void elPlanificador_ejecutaSoloLasReglasQueLesToca() throws Exception {
        UUID id = createRule("0 * * * *");
        sentWithoutMdn(1);

        clock.advance(Duration.ofMinutes(30));
        scheduler.tick();
        assertThat(notifications.count()).isZero();

        clock.advance(Duration.ofMinutes(30));
        scheduler.tick();
        assertThat(notifications.count()).isEqualTo(1);
        assertThat(((DataAlertRule) rules.findById(id).orElseThrow()).getLastRunAt()).isEqualTo(clock.instant());
    }

    @Test
    void errorDeLaConsulta_quedaEnLaRegla() throws Exception {
        UUID id = createRule("*/15 * * * *");
        exec("DROP TABLE documents");

        DataRuleRunner.Outcome out = runner.run(id);

        assertThat(out.error()).startsWith("La consulta fallo");
        assertThat(((DataAlertRule) rules.findById(id).orElseThrow()).getLastError()).startsWith("La consulta fallo");
        exec("CREATE TABLE documents (id VARCHAR(20) PRIMARY KEY, status VARCHAR(20), mdn_id VARCHAR(20))");
    }

    @Test
    void vistaPrevia_muestraLasFilasSinAvisar() throws Exception {
        UUID id = createRule("*/15 * * * *");
        sentWithoutMdn(2);

        mvc.perform(post("/api/alerts/rules/" + id + "/preview").header("X-User-Name", "admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(2))
                .andExpect(jsonPath("$.columns[0]").value("ID"));
        mvc.perform(post("/api/alerts/rules/data/preview").header("X-User-Name", "admin")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"sql\": \"SELECT * FROM documents\", \"maxRows\": 1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(1))
                .andExpect(jsonPath("$.truncated").value(true));
        mvc.perform(post("/api/alerts/rules/data/preview").header("X-User-Name", "admin")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"sql\": \"SELECT * FROM no_existe\"}"))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("DATA_QUERY_FAILED"));
        mvc.perform(post("/api/alerts/rules/" + id + "/run-now").header("X-User-Name", "admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(2))
                .andExpect(jsonPath("$.notified").value(true));
        assertThat(notifications.count()).isEqualTo(1);
    }
}
