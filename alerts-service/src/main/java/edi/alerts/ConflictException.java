package edi.alerts;

/** La operacion no es posible en el estado actual (409): p. ej. reconocer dos veces un aviso. */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
