package edi.alerts.rules;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface AlertRuleRepository extends JpaRepository<AlertRule, UUID> {

    List<AlertRule> findAllByOrderByNameAsc();

    @Query("select r from ApiAlertRule r where r.enabled = true")
    List<ApiAlertRule> findEnabledApiRules();

    @Query("select r from DataAlertRule r where r.enabled = true")
    List<DataAlertRule> findEnabledDataRules();

    @Query("select r from CertAlertRule r")
    Optional<CertAlertRule> findCertRule();

    @Query("select count(r) > 0 from AlertRule r where lower(r.name) = lower(:name) and r.id <> :id")
    boolean nameTakenByOther(String name, UUID id);
}
