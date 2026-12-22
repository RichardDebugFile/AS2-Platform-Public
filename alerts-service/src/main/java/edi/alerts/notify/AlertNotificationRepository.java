package edi.alerts.notify;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface AlertNotificationRepository extends JpaRepository<AlertNotification, UUID> {

    @Query("select n from AlertNotification n join fetch n.rule where n.id = :id")
    Optional<AlertNotification> findWithRule(UUID id);

    @Query("select n from AlertNotification n where n.dedupKey = :key and n.resolvedAt is null")
    Optional<AlertNotification> findOpen(String key);

    @Query("select n from AlertNotification n where n.rule.id = :ruleId and n.resolvedAt is null")
    List<AlertNotification> findOpenByRule(UUID ruleId);

    @Query("select n from AlertNotification n join fetch n.rule where n.status = :status order by n.createdAt")
    List<AlertNotification> findByStatusOldestFirst(NotificationStatus status, Pageable page);

    @Query(value = "select n from AlertNotification n join fetch n.rule order by n.createdAt desc",
            countQuery = "select count(n) from AlertNotification n")
    Page<AlertNotification> findLatest(Pageable page);

    @Query(value = "select n from AlertNotification n join fetch n.rule where n.status = :status order by n.createdAt desc",
            countQuery = "select count(n) from AlertNotification n where n.status = :status")
    Page<AlertNotification> findLatestByStatus(NotificationStatus status, Pageable page);
}
