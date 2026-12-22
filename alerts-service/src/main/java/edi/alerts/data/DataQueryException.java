package edi.alerts.data;

/** La consulta de una regla DATA no se pudo ejecutar (base caida, error de SQL, tiempo agotado). */
public class DataQueryException extends RuntimeException {

    public DataQueryException(String message, Throwable cause) {
        super(message, cause);
    }
}
