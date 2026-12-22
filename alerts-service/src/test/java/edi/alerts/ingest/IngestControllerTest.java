package edi.alerts.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class IngestControllerTest {

    private final ApiCallEventRequest call = new ApiCallEventRequest("t", "gateway", "GET", "/api/x", 500, 10,
            null, null, null);

    @Test
    void sinTokenConfigurado_laIngestaEstaDesactivada() {
        ApiEventEvaluator evaluator = mock(ApiEventEvaluator.class);

        var response = new IngestController(evaluator, "", false).ingest("cualquiera", call);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        verifyNoInteractions(evaluator);
    }

    @Test
    void conClavesObligatorias_sinToken_noArranca() {
        ApiEventEvaluator evaluator = mock(ApiEventEvaluator.class);

        assertThatThrownBy(() -> new IngestController(evaluator, " ", true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ALERTS_INGEST_TOKEN es obligatoria");
    }
}
