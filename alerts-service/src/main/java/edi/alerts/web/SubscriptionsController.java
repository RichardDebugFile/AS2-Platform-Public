package edi.alerts.web;

import edi.alerts.notify.SubscriptionService;
import edi.alerts.notify.SubscriptionService.SubscriptionView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Destinatarios de los avisos de cada regla (HU-21). */
@RestController
@RequestMapping("/api/alerts/rules/{ruleId}/subscriptions")
public class SubscriptionsController {

    private final SubscriptionService subscriptions;

    public SubscriptionsController(SubscriptionService subscriptions) {
        this.subscriptions = subscriptions;
    }

    public record SubscriptionRequest(@NotBlank @Email @Size(max = 254) String email) {
    }

    @GetMapping
    public List<SubscriptionView> list(@PathVariable UUID ruleId) {
        return subscriptions.list(ruleId);
    }

    @PostMapping
    public ResponseEntity<SubscriptionView> add(@PathVariable UUID ruleId, @Valid @RequestBody SubscriptionRequest req,
            @RequestHeader(name = SmtpConfigController.USER_HEADER, required = false) String user) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(subscriptions.add(ruleId, req.email(), SmtpConfigController.actor(user)));
    }

    @DeleteMapping("/{subscriptionId}")
    public ResponseEntity<Void> remove(@PathVariable UUID ruleId, @PathVariable UUID subscriptionId,
            @RequestHeader(name = SmtpConfigController.USER_HEADER, required = false) String user) {
        subscriptions.remove(ruleId, subscriptionId, SmtpConfigController.actor(user));
        return ResponseEntity.noContent().build();
    }
}
