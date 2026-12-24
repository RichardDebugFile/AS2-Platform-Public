package edi.as2adapter.outbound;

import static org.assertj.core.api.Assertions.assertThat;

import edi.as2adapter.as2.As2Exception;
import edi.as2adapter.as2.SendResult;
import edi.as2adapter.as2.TransientAs2Exception;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class SendRetriesTest {

    private static final Function<Duration, SendResult> DOWN = _ -> {
        throw new TransientAs2Exception("socio caido");
    };
    private final List<String> failures = new ArrayList<>();

    @Test
    void sinReintentosConfiguradosHaceUnSoloIntentoYConservaElMotivo() {
        var delivery = SendRetries.of(null, null, 90_000).run(DOWN, this::record);

        assertThat(delivery).isEqualTo(new SendRetries.Delivery(null, "socio caido", 1));
        assertThat(failures).isEmpty();
    }

    @Test
    void noEsperaSiElReintentoPasaraDelTiempoTotal() {
        long start = System.nanoTime();

        var delivery = SendRetries.of(20, 3_600_000, 90_000).run(DOWN, this::record);

        assertThat(delivery.attempts()).isEqualTo(1);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
    }

    @Test
    void cadaReintentoRecibeElTiempoQueQueda() {
        List<Duration> limits = new ArrayList<>();

        var delivery = SendRetries.of(2, 1, 60_000).run(limit -> {
            limits.add(limit);
            throw new TransientAs2Exception("socio caido");
        }, this::record);

        assertThat(delivery.error()).isEqualTo("socio caido (3 intentos)");
        assertThat(failures).containsExactly("1 socio caido", "2 socio caido");
        assertThat(limits).hasSize(3);
        assertThat(limits.getFirst()).as("el primer intento usa los tiempos del socio").isNull();
        assertThat(limits.subList(1, 3)).allSatisfy(limit -> assertThat(limit).isBetween(
                Duration.ofSeconds(1), Duration.ofSeconds(60)));
    }

    @Test
    void unFalloDefinitivoNoSeReintenta() {
        var delivery = SendRetries.of(5, 0, 90_000).run(_ -> {
            throw new As2Exception("certificado no valido");
        }, this::record);

        assertThat(delivery).isEqualTo(new SendRetries.Delivery(null, "certificado no valido", 1));
    }

    @Test
    void alDetenerElServicioDejaDeEsperar() {
        Thread.currentThread().interrupt();

        var delivery = SendRetries.of(5, 30_000, 90_000).run(DOWN, this::record);

        assertThat(Thread.interrupted()).as("conserva la interrupcion").isTrue();
        assertThat(delivery.error()).isEqualTo("Envio interrumpido");
    }

    private void record(int number, String reason) {
        failures.add(number + " " + reason);
    }
}
