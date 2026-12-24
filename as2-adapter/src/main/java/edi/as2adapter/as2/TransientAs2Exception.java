package edi.as2adapter.as2;

/** Fallo de transporte que puede desaparecer solo (socio caido, saturado o sin red): se puede reintentar. */
public class TransientAs2Exception extends As2Exception {

    public TransientAs2Exception(String message) {
        super(message);
    }

    public TransientAs2Exception(String message, Throwable cause) {
        super(message, cause);
    }
}
