package edi.alerts.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import edi.alerts.data.DataAlertsScheduler;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class AlertRuleModelTest {

    private static final Instant NOW = Instant.parse("2026-12-01T13:00:00Z");

    @Test
    void reglaApi_coincidePorRutaMetodoEstadoYLatencia() {
        ApiAlertRule r = new ApiAlertRule("Lentas", Severity.LOW, NOW, "admin");
        r.define("/api/documents/**", "post", 200, 599, 3000);

        assertThat(r.getHttpMethod()).isEqualTo("POST");
        assertThat(r.matches("POST", "/api/documents/x/mdn", 200, 3500)).isTrue();
        assertThat(r.matches("GET", "/api/documents/x", 200, 3500)).isFalse();
        assertThat(r.matches("POST", "/api/partners", 200, 3500)).isFalse();
        assertThat(r.matches("POST", "/api/documents/x", 200, 2999)).isFalse();
        assertThat(r.matches("POST", "/api/documents/x", 100, 4000)).isFalse();
    }

    @Test
    void silencio_venceALaHoraIndicada() {
        ApiAlertRule r = new ApiAlertRule("X", Severity.LOW, NOW, "admin");
        r.setSnoozedUntil(NOW.plus(Duration.ofHours(2)));

        assertThat(r.isActive(NOW.plus(Duration.ofMinutes(119)))).isFalse();
        assertThat(r.isActive(NOW.plus(Duration.ofHours(2)))).isTrue();
        r.setEnabled(false);
        assertThat(r.isActive(NOW.plus(Duration.ofHours(3)))).isFalse();
    }

    @Test
    void umbralesCert_ordenadosSinRepetidosYValidados() {
        CertAlertRule r = new CertAlertRule(Severity.HIGH, List.of(7, 30, 15, 30), NOW, "system");

        assertThat(r.thresholdList()).containsExactly(30, 15, 7);
        assertThat(r.getName()).isEqualTo(CertAlertRule.DEFAULT_NAME);
        assertThatThrownBy(() -> r.setThresholds(List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> r.setThresholds(List.of(400))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void reglaData_otraConsultaReiniciaElConteo() {
        DataAlertRule r = new DataAlertRule("D", Severity.LOW, NOW, "admin");
        r.define("SELECT 1", "*/15 * * * *", 10, 60);
        r.ran(NOW, 3, null);
        r.notified(NOW);

        r.define("SELECT 1", "*/30 * * * *", 10, 30);
        assertThat(r.getLastCount()).isEqualTo(3);
        r.define("SELECT 2", "*/30 * * * *", 10, 30);
        assertThat(r.getLastCount()).isNull();
        assertThat(r.getLastNotifiedAt()).isNull();
        r.ran(NOW, null, "x".repeat(600));
        assertThat(r.getLastError()).hasSize(500);
    }

    @Test
    void cron_admiteCincoYSeisCampos() {
        assertThat(DataAlertsScheduler.parse("*/15 * * * *")).isNotNull();
        assertThat(DataAlertsScheduler.parse("0 0 8 * * MON-FRI")).isNotNull();
        assertThatThrownBy(() -> DataAlertsScheduler.parse("")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DataAlertsScheduler.parse("x y z")).hasMessageStartingWith("Expresion cron no valida");
    }
}
