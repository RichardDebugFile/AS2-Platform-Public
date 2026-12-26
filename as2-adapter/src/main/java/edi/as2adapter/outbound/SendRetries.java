package edi.as2adapter.outbound;

import edi.as2adapter.as2.As2Exception;
import edi.as2adapter.as2.SendResult;
import edi.as2adapter.as2.TransientAs2Exception;
import java.time.Duration;
import java.time.Instant;
import java.util.function.Function;

/**
 * Reintentos de un envio AS2 segun la ficha del socio (AS2-168). Solo repite los fallos transitorios y
 * nunca pasa del tiempo total permitido: cada reintento recibe el tiempo que queda.
 *
 * @param retries reintentos despues del primer intento
 * @param pause   espera entre intentos
 * @param limit   tiempo total desde el primer intento
 */
record SendRetries(int retries, Duration pause, Duration limit) {

    /** Con menos tiempo que este no vale la pena abrir otra conexion. */
    private static final Duration MINIMUM = Duration.ofSeconds(1);

    static SendRetries of(Integer retries, Integer waitMillis, long limitMillis) {
        return new SendRetries(retries == null ? 0 : Math.max(0, retries),
                Duration.ofMillis(waitMillis == null ? 0 : Math.max(0, waitMillis)), Duration.ofMillis(limitMillis));
    }

    /**
     * @param attempt hace un intento con el tiempo maximo indicado; {@code null} en el primero, que usa el del socio
     * @param failed  recibe cada fallo que se va a reintentar
     */
    Delivery run(Function<Duration, SendResult> attempt, FailedAttempt failed) {
        Instant deadline = Instant.now().plus(limit);
        Duration available = null;
        for (int number = 1; ; number++) {
            try {
                return new Delivery(attempt.apply(available), null, number);
            } catch (TransientAs2Exception e) {
                available = Duration.between(Instant.now(), deadline).minus(pause);
                if (number > retries || available.compareTo(MINIMUM) < 0) {
                    return exhausted(e, number);
                }
                failed.accept(number, e.getMessage());
                if (!sleep()) return new Delivery(null, "Envio interrumpido", number);
            } catch (As2Exception e) {
                return new Delivery(null, e.getMessage(), number);
            }
        }
    }

    private static Delivery exhausted(TransientAs2Exception last, int attempts) {
        String error = attempts == 1 ? last.getMessage() : last.getMessage() + " (" + attempts + " intentos)";
        return new Delivery(null, error, attempts);
    }

    private boolean sleep() {
        try {
            Thread.sleep(pause);
            return true;
        } catch (InterruptedException _) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    @FunctionalInterface
    interface FailedAttempt {
        void accept(int number, String reason);
    }

    /** Resultado final: {@code result} si hubo respuesta del socio o {@code error} si no la hubo. */
    record Delivery(SendResult result, String error, int attempts) {}
}
