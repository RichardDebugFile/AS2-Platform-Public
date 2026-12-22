package edi.alerts.notify;

/** Estado del aviso: pendiente de envio, enviado, fallido o reconocido por un operador. */
public enum NotificationStatus {
    PENDING, SENT, FAILED, ACKNOWLEDGED
}
