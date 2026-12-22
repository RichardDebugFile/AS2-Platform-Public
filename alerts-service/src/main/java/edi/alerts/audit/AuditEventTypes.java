package edi.alerts.audit;

/** Hechos de las reglas de alerta que quedan en la bitacora (HU-21). */
public final class AuditEventTypes {

    public static final String RULE_CREATED = "ALERT_RULE_CREATED";
    public static final String RULE_UPDATED = "ALERT_RULE_UPDATED";
    public static final String RULE_DELETED = "ALERT_RULE_DELETED";
    public static final String SUBSCRIPTION_ADDED = "ALERT_SUBSCRIPTION_ADDED";
    public static final String SUBSCRIPTION_REMOVED = "ALERT_SUBSCRIPTION_REMOVED";
    public static final String NOTIFICATION_ACKNOWLEDGED = "ALERT_NOTIFICATION_ACKNOWLEDGED";

    private AuditEventTypes() {
    }
}
