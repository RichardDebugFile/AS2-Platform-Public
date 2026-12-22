package edi.alerts.notify;

import edi.alerts.audit.AuditClient;
import edi.alerts.audit.AuditEvent;
import edi.alerts.audit.AuditEventTypes;
import edi.alerts.rules.AlertRule;
import edi.alerts.rules.AlertRuleRepository;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Correos que reciben los avisos de cada regla. */
@Service
public class SubscriptionService {

    private final AlertSubscriptionRepository subscriptions;
    private final AlertRuleRepository rules;
    private final AuditClient audit;
    private final Clock clock;

    public SubscriptionService(AlertSubscriptionRepository subscriptions, AlertRuleRepository rules, AuditClient audit,
            Clock clock) {
        this.subscriptions = subscriptions;
        this.rules = rules;
        this.audit = audit;
        this.clock = clock;
    }

    public record SubscriptionView(UUID id, String email, java.time.Instant createdAt, String createdBy) {
        static SubscriptionView of(AlertSubscription s) {
            return new SubscriptionView(s.getId(), s.getEmail(), s.getCreatedAt(), s.getCreatedBy());
        }
    }

    @Transactional(readOnly = true)
    public List<SubscriptionView> list(UUID ruleId) {
        rule(ruleId);
        return subscriptions.findByRule(ruleId).stream().map(SubscriptionView::of).toList();
    }

    @Transactional
    public SubscriptionView add(UUID ruleId, String email, String actor) {
        AlertRule rule = rule(ruleId);
        String e = email.strip().toLowerCase(Locale.ROOT);
        if (subscriptions.exists(ruleId, e)) {
            throw new IllegalArgumentException(e + " ya recibe los avisos de esta regla");
        }
        AlertSubscription s = subscriptions.save(new AlertSubscription(rule, e, clock.instant(), actor));
        audit.publish(new AuditEvent(AuditEventTypes.SUBSCRIPTION_ADDED, true, actor,
                e + " recibira los avisos de la regla " + rule.getName(), Map.of()));
        return SubscriptionView.of(s);
    }

    @Transactional
    public void remove(UUID ruleId, UUID subscriptionId, String actor) {
        AlertSubscription s = subscriptions.findById(subscriptionId)
                .filter(x -> x.getRule().getId().equals(ruleId))
                .orElseThrow(() -> new NoSuchElementException("Suscripcion no encontrada"));
        subscriptions.delete(s);
        audit.publish(new AuditEvent(AuditEventTypes.SUBSCRIPTION_REMOVED, true, actor,
                s.getEmail() + " deja de recibir los avisos de la regla " + s.getRule().getName(), Map.of()));
    }

    private AlertRule rule(UUID ruleId) {
        return rules.findById(ruleId).orElseThrow(() -> new NoSuchElementException("Regla no encontrada"));
    }
}
