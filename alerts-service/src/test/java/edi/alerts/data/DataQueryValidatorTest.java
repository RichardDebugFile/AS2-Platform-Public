package edi.alerts.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DataQueryValidatorTest {

    @ParameterizedTest
    @ValueSource(strings = {
        "SELECT id FROM documents WHERE status = 'SENT'",
        "  select count(*) from documents  ",
        "WITH x AS (SELECT 1 AS n) SELECT n FROM x",
        "SELECT id FROM documents WHERE note = 'delete; drop -- update'",
        "SELECT id FROM documents WHERE note = 'it''s; drop'"
    })
    void consultasDeLectura_seAceptan(String sql) {
        assertThat(DataQueryValidator.validate(sql)).isEqualTo(sql.strip());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "DELETE FROM documents",
        "UPDATE documents SET status = 'X'",
        "WITH d AS (DELETE FROM documents RETURNING id) SELECT * FROM d",
        "SELECT * INTO copia FROM documents",
        "SELECT pg_sleep(60)",
        "SELECT * FROM dblink('x', 'y') AS t(a int)",
        "EXPLAIN SELECT 1"
    })
    void consultasQueModifican_seRechazan(String sql) {
        assertThatThrownBy(() -> DataQueryValidator.validate(sql))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith(DataQueryValidator.ONLY_SELECT);
    }

    @ParameterizedTest
    @ValueSource(strings = {"SELECT 1; DROP TABLE documents", "SELECT 1 -- comentario", "SELECT /* x */ 1", "", "   ",
        "SELECT 'a''b'; DROP TABLE documents"})
    void variasSentenciasComentariosOVacia_seRechazan(String sql) {
        assertThatThrownBy(() -> DataQueryValidator.validate(sql)).isInstanceOf(IllegalArgumentException.class);
    }

    @org.junit.jupiter.api.Test
    void literalLargo_conComillasEscapadas_seValidaSinDesbordarLaPila() {
        String sql = "SELECT '" + "x''".repeat(1300) + "' AS nota";
        assertThat(DataQueryValidator.validate(sql)).isEqualTo(sql);
    }

    @org.junit.jupiter.api.Test
    void consultaDemasiadoLarga_seRechaza() {
        String sql = "SELECT 1 " + "x".repeat(DataQueryValidator.MAX_LENGTH);
        assertThatThrownBy(() -> DataQueryValidator.validate(sql)).hasMessageContaining("supera");
    }
}
