package edi.alerts.notify;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface AlertSubscriptionRepository extends JpaRepository<AlertSubscription, UUID> {

    @Query("select s from AlertSubscription s where s.rule.id = :ruleId order by s.email")
    List<AlertSubscription> findByRule(UUID ruleId);

    @Query("select count(s) > 0 from AlertSubscription s where s.rule.id = :ruleId and lower(s.email) = lower(:email)")
    boolean exists(UUID ruleId, String email);
}
