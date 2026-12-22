package edi.alerts.notify;

import edi.alerts.rules.Severity;
import edi.alerts.smtp.SmtpConfigService;
import edi.alerts.smtp.SmtpNotConfiguredException;
import edi.alerts.smtp.SmtpSendException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Envia por correo los avisos pendientes, cada pocos segundos, a los suscriptores de su regla. Sin
 * servidor de correo configurado los avisos esperan; cada intento queda registrado.
 */
@Component
public class EmailChannelSender {

    static final String NO_SUBSCRIBERS = "La regla no tiene suscriptores";
    private static final Logger log = LoggerFactory.getLogger(EmailChannelSender.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int BATCH = 20;
    private static final Map<Severity, String> SEVERITY = Map.of(Severity.LOW, "Baja", Severity.MEDIUM, "Media",
            Severity.HIGH, "Alta", Severity.CRITICAL, "Crítica");

    private final AlertNotificationRepository notifications;
    private final AlertSubscriptionRepository subscriptions;
    private final DeliveryAttemptRepository attempts;
    private final SmtpConfigService smtp;
    private final Clock clock;
    private final DateTimeFormatter when;
    private final TransactionTemplate tx;

    public EmailChannelSender(AlertNotificationRepository notifications, AlertSubscriptionRepository subscriptions,
            DeliveryAttemptRepository attempts, SmtpConfigService smtp, Clock clock,
            @Value("${alerts.zone:America/Guayaquil}") String zone, PlatformTransactionManager transactions) {
        this.notifications = notifications;
        this.subscriptions = subscriptions;
        this.attempts = attempts;
        this.smtp = smtp;
        this.clock = clock;
        this.when = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", Locale.ROOT).withZone(ZoneId.of(zone));
        this.tx = new TransactionTemplate(transactions);
    }

    @Scheduled(fixedDelayString = "${alerts.mail.dispatch-ms:5000}", initialDelayString = "${alerts.mail.dispatch-ms:5000}")
    public void scheduled() {
        dispatchPending();
    }

    /**
     * Envia un lote de avisos pendientes; devuelve cuantos proceso. La transaccion se abre aqui y no con
     * una anotacion: la tarea programada llama a este metodo desde la misma clase, sin pasar por el proxy,
     * y sin transaccion el aviso enviado no quedaba guardado y se reenviaba en cada ciclo.
     */
    public int dispatchPending() {
        if (!smtp.configured()) {
            return 0;
        }
        int[] processed = {0};
        tx.executeWithoutResult(status -> {
            List<AlertNotification> batch = notifications.findByStatusOldestFirst(NotificationStatus.PENDING,
                    PageRequest.of(0, BATCH));
            for (AlertNotification n : batch) {
                deliver(n);
            }
            processed[0] = batch.size();
        });
        return processed[0];
    }

    private void deliver(AlertNotification n) {
        Instant now = clock.instant();
        List<String> to = subscriptions.findByRule(n.getRule().getId()).stream().map(AlertSubscription::getEmail).toList();
        if (to.isEmpty()) {
            n.failed(NO_SUBSCRIBERS);
            attempts.save(new DeliveryAttempt(n.getId(), now, 0, false, NO_SUBSCRIBERS));
            return;
        }
        try {
            smtp.send(to, subject(n), body(n));
            n.sent(now);
            attempts.save(new DeliveryAttempt(n.getId(), now, to.size(), true, null));
        } catch (SmtpNotConfiguredException | SmtpSendException e) {
            log.warn("Aviso {} sin enviar: {}", n.getId(), e.getMessage());
            n.failed(e.getMessage());
            attempts.save(new DeliveryAttempt(n.getId(), now, to.size(), false, e.getMessage()));
        }
    }

    String subject(AlertNotification n) {
        return "[" + SEVERITY.get(n.getSeverity()) + "] " + n.getRule().getName() + ": " + n.getTitle();
    }

    String body(AlertNotification n) {
        StringBuilder b = new StringBuilder()
                .append(n.getTitle()).append("\n\n")
                .append("Regla: ").append(n.getRule().getName()).append('\n')
                .append("Gravedad: ").append(SEVERITY.get(n.getSeverity())).append('\n')
                .append("Detectado: ").append(when.format(n.getCreatedAt())).append("\n\n");
        Map<String, Object> fields = JSON.readValue(n.getPayload(), new TypeReference<java.util.LinkedHashMap<String, Object>>() {
        });
        fields.forEach((k, v) -> b.append(k).append(": ").append(v).append('\n'));
        return b.append("\nPuede reconocer el aviso en la consola, en Alertas > Avisos, para que no se repita ")
                .append("mientras el problema siga abierto.\n").toString();
    }
}
