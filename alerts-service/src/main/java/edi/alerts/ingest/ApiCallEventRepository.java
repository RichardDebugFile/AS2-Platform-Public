package edi.alerts.ingest;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

public interface ApiCallEventRepository extends JpaRepository<ApiCallEvent, UUID> {

    long countByRuleId(UUID ruleId);

    @Modifying
    @Transactional
    @Query("delete from ApiCallEvent e where e.occurredAt < :before")
    int deleteOlderThan(Instant before);
}
