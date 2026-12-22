package edi.alerts.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import edi.alerts.AlertsIntegrationTest;
import edi.alerts.cert.CertExpiryWatch;
import edi.alerts.notify.AlertNotification;
import edi.alerts.notify.NotificationStatus;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** HU-21 por HTTP: reglas API, ingesta sin inundar, silencio, reconocimiento y validaciones. */
class AlertRulesApiTest extends AlertsIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String API_RULE = """
            {"name": "Errores de documentos", "severity": "HIGH",
             "api": {"pathPattern": "/api/documents/**", "statusMin": 500, "statusMax": 599}}
            """;

    @Autowired
    private CertExpiryWatch certWatch;

    private ResultActions postJson(String uri, String body) throws Exception {
        return mvc.perform(post(uri).header("X-User-Name", "admin").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private UUID createApiRule() throws Exception {
        String body = postJson("/api/alerts/rules/api", API_RULE).andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("API"))
                .andExpect(jsonPath("$.state").value("ACTIVE"))
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JSON.readTree(body).get("id").asString());
    }

    private ResultActions ingest(String token, String path, int status) throws Exception {
        String event = """
                {"traceId": "t-1", "service": "gateway", "method": "GET", "path": "%s", "status": %d,
                 "latencyMs": 120, "clientIp": "192.0.2.10"}
                """.formatted(path, status);
        var req = post("/internal/ingest/api-call").contentType(MediaType.APPLICATION_JSON).content(event);
        if (token != null) {
            req = req.header("X-Alerts-Token", token);
        }
        return mvc.perform(req);
    }

    @Test
    void reglaApi_doscientosFallosIgualesEnUnaHora_unSoloAviso() throws Exception {
        createApiRule();

        for (int i = 0; i < 200; i++) {
            ingest(TOKEN, "/api/documents/abc", 503).andExpect(status().isAccepted());
        }

        List<AlertNotification> all = notifications.findAll();
        assertThat(all).hasSize(1);
        assertThat(all.getFirst().getTitle()).isEqualTo("503 en GET /api/documents/abc");
        assertThat(all.getFirst().getStatus()).isEqualTo(NotificationStatus.PENDING);
        assertThat(events.count()).isEqualTo(200);
    }

    @Test
    void reglaApi_otraHoraOtroEstadoOtraRuta_avisosAparte() throws Exception {
        createApiRule();

        ingest(TOKEN, "/api/documents/abc", 503);
        ingest(TOKEN, "/api/documents/abc", 500);
        ingest(TOKEN, "/api/documents/xyz", 503);
        clock.advance(Duration.ofHours(1));
        ingest(TOKEN, "/api/documents/abc", 503);
        ingest(TOKEN, "/api/documents/abc", 404).andExpect(jsonPath("$.matchedRules").value(0));
        ingest(TOKEN, "/api/partners", 503).andExpect(jsonPath("$.matchedRules").value(0));

        assertThat(notifications.count()).isEqualTo(4);
    }

    @Test
    void ingesta_sinTokenOConTokenAjeno_401() throws Exception {
        createApiRule();

        ingest(null, "/api/documents/abc", 503).andExpect(status().isUnauthorized());
        ingest("otro", "/api/documents/abc", 503).andExpect(status().isUnauthorized());

        assertThat(notifications.count()).isZero();
    }

    @Test
    void silenciarDosHoras_noAvisaHastaEsaHora() throws Exception {
        UUID id = createApiRule();

        postJson("/api/alerts/rules/" + id + "/snooze", "{\"minutes\": 120}").andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("SNOOZED"))
                .andExpect(jsonPath("$.snoozedUntil").exists());
        ingest(TOKEN, "/api/documents/abc", 503);
        clock.advance(Duration.ofMinutes(119));
        ingest(TOKEN, "/api/documents/abc", 503);
        assertThat(notifications.count()).isZero();

        clock.advance(Duration.ofMinutes(1));
        ingest(TOKEN, "/api/documents/abc", 503);
        assertThat(notifications.count()).isEqualTo(1);
    }

    @Test
    void quitarSilencioYPausar() throws Exception {
        UUID id = createApiRule();
        postJson("/api/alerts/rules/" + id + "/snooze", "{\"minutes\": 60}");

        mvc.perform(delete("/api/alerts/rules/" + id + "/snooze").header("X-User-Name", "admin"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("ACTIVE"));
        postJson("/api/alerts/rules/" + id + "/enabled", "{\"enabled\": false}").andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("PAUSED"));
        ingest(TOKEN, "/api/documents/abc", 503);
        assertThat(notifications.count()).isZero();

        postJson("/api/alerts/rules/" + id + "/enabled", "{\"enabled\": true}")
                .andExpect(jsonPath("$.state").value("ACTIVE"));
        ingest(TOKEN, "/api/documents/abc", 503);
        assertThat(notifications.count()).isEqualTo(1);
    }

    @Test
    void reconocer_quedaConSuUsuarioYNoSeRepiteMientrasSigaAbierto() throws Exception {
        createApiRule();
        ingest(TOKEN, "/api/documents/abc", 503);
        UUID n = notifications.findAll().getFirst().getId();

        postJson("/api/alerts/notifications/" + n + "/acknowledge", "{\"note\": \"Reiniciado el servicio\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACKNOWLEDGED"))
                .andExpect(jsonPath("$.acknowledgedBy").value("admin"))
                .andExpect(jsonPath("$.ackNote").value("Reiniciado el servicio"));
        ingest(TOKEN, "/api/documents/abc", 503);

        assertThat(notifications.count()).isEqualTo(1);
        postJson("/api/alerts/notifications/" + n + "/acknowledge", "{}").andExpect(status().isConflict());
        postJson("/api/alerts/notifications/" + n + "/retry", "{}").andExpect(status().isConflict());
    }

    @Test
    void listarAvisosPorEstado() throws Exception {
        createApiRule();
        ingest(TOKEN, "/api/documents/a", 503);
        ingest(TOKEN, "/api/documents/b", 503);

        mvc.perform(get("/api/alerts/notifications").param("status", "PENDING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].ruleName").value("Errores de documentos"))
                .andExpect(jsonPath("$.items[0].kind").value("API"));
        mvc.perform(get("/api/alerts/notifications").param("status", "SENT"))
                .andExpect(jsonPath("$.total").value(0));
        UUID n = notifications.findAll().getFirst().getId();
        mvc.perform(get("/api/alerts/notifications/" + n)).andExpect(status().isOk())
                .andExpect(jsonPath("$.payload").value(org.hamcrest.Matchers.containsString("Estado HTTP")));
        mvc.perform(get("/api/alerts/notifications/" + n + "/attempts")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/alerts/notifications/" + UUID.randomUUID())).andExpect(status().isNotFound());
    }

    @Test
    void sqlPeligroso_400SoloSelect() throws Exception {
        postJson("/api/alerts/rules/data", """
                {"name": "Borrar", "severity": "LOW", "data": {"sql": "DELETE FROM documents", "cron": "*/15 * * * *"}}
                """).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Solo se permiten consultas SELECT"));
        assertThat(rules.count()).isZero();
    }

    @Test
    void cronNoValido_400() throws Exception {
        postJson("/api/alerts/rules/data", """
                {"name": "Cron malo", "severity": "LOW", "data": {"sql": "SELECT 1", "cron": "cada rato"}}
                """).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("Expresion cron no valida")));
    }

    @Test
    void nombreRepetidoYRutaSinBarra_400() throws Exception {
        createApiRule();
        postJson("/api/alerts/rules/api", API_RULE).andExpect(status().isBadRequest());
        postJson("/api/alerts/rules/api", """
                {"name": "Otra", "severity": "LOW", "api": {"pathPattern": "api/x", "statusMin": 500, "statusMax": 599}}
                """).andExpect(status().isBadRequest());
        postJson("/api/alerts/rules/api", """
                {"name": "Otra", "severity": "LOW", "api": {"pathPattern": "/x", "statusMin": 599, "statusMax": 500}}
                """).andExpect(status().isBadRequest());
        postJson("/api/alerts/rules/api", """
                {"name": "Otra", "severity": "LOW", "api": {"pathPattern": "/x", "method": "TRACE", "statusMin": 500, "statusMax": 599}}
                """).andExpect(status().isBadRequest());
        postJson("/api/alerts/rules/api", "{\"name\": \"Sin api\", \"severity\": \"LOW\"}").andExpect(status().isBadRequest());
    }

    @Test
    void modificarYEliminarRegla() throws Exception {
        UUID id = createApiRule();

        mvc.perform(put("/api/alerts/rules/" + id).header("X-User-Name", "admin").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "Lentitud", "severity": "MEDIUM",
                         "api": {"pathPattern": "/api/**", "method": "post", "statusMin": 200, "statusMax": 599, "minLatencyMs": 3000}}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Lentitud"))
                .andExpect(jsonPath("$.api.method").value("POST"))
                .andExpect(jsonPath("$.api.minLatencyMs").value(3000))
                .andExpect(jsonPath("$.updatedBy").value("admin"));
        mvc.perform(get("/api/alerts/rules")).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/alerts/rules/" + id)).andExpect(jsonPath("$.severity").value("MEDIUM"));

        mvc.perform(delete("/api/alerts/rules/" + id).header("X-User-Name", "admin")).andExpect(status().isNoContent());
        mvc.perform(get("/api/alerts/rules/" + id)).andExpect(status().isNotFound());
    }

    @Test
    void reglaCert_noSeElimina_peroSeCambianSusUmbrales() throws Exception {
        UUID id = certWatch.ensureRule().getId();

        mvc.perform(delete("/api/alerts/rules/" + id).header("X-User-Name", "admin")).andExpect(status().isConflict());
        mvc.perform(put("/api/alerts/rules/" + id).header("X-User-Name", "admin").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Caducidad de certificados\", \"severity\": \"HIGH\", \"thresholds\": [7, 45, 15]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cert.thresholds[0]").value(45))
                .andExpect(jsonPath("$.cert.thresholds[2]").value(7));
        mvc.perform(put("/api/alerts/rules/" + id).header("X-User-Name", "admin").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Caducidad de certificados\", \"severity\": \"HIGH\", \"thresholds\": [0]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void suscripciones_altaRepetidaYBaja() throws Exception {
        UUID id = createApiRule();
        String uri = "/api/alerts/rules/" + id + "/subscriptions";

        String created = postJson(uri, "{\"email\": \"OPS@example.com\"}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("ops@example.com"))
                .andReturn().getResponse().getContentAsString();
        postJson(uri, "{\"email\": \"ops@example.com\"}").andExpect(status().isBadRequest());
        postJson(uri, "{\"email\": \"no-es-correo\"}").andExpect(status().isBadRequest());
        mvc.perform(get(uri)).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/alerts/rules/" + id)).andExpect(jsonPath("$.subscribers").value(1));

        JsonNode s = JSON.readTree(created);
        mvc.perform(delete(uri + "/" + s.get("id").asString()).header("X-User-Name", "admin"))
                .andExpect(status().isNoContent());
        mvc.perform(delete(uri + "/" + UUID.randomUUID()).header("X-User-Name", "admin"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/alerts/rules/" + UUID.randomUUID() + "/subscriptions")).andExpect(status().isNotFound());
    }

    @Test
    void ejecutarAhoraUnaReglaApi_400() throws Exception {
        UUID id = createApiRule();
        postJson("/api/alerts/rules/" + id + "/run-now", "{}").andExpect(status().isBadRequest());
        postJson("/api/alerts/rules/" + id + "/preview", "{}").andExpect(status().isBadRequest());
    }
}
