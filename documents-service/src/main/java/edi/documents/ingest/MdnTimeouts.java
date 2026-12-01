package edi.documents.ingest;

import edi.documents.audit.AuditClient;
import edi.documents.audit.AuditEvent;
import edi.documents.store.DocumentRepository;
import edi.documents.store.DocumentStatus;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class MdnTimeouts {

    static final String EXPIRED = "El plazo para recibir el MDN asíncrono venció";
    private final DocumentRepository documents;
    private final TransactionTemplate transactions;
    private final AuditClient audit;
    private final Clock clock;
    private final Duration noticeInterval;
    private final Duration expiry;

    MdnTimeouts(DocumentRepository documents, TransactionTemplate transactions, AuditClient audit, Clock clock,
                @Value("${documents.mdn.notice-seconds:300}") long noticeSeconds,
                @Value("${documents.mdn.expiry-seconds:1200}") long expirySeconds) {
        if (noticeSeconds < 1 || expirySeconds < 1 || noticeSeconds > (expirySeconds - 1) / 3) {
            throw new IllegalArgumentException("El vencimiento del MDN debe permitir tres avisos");
        }
        this.documents = documents;
        this.transactions = transactions;
        this.audit = audit;
        this.clock = clock;
        this.noticeInterval = Duration.ofSeconds(noticeSeconds);
        this.expiry = Duration.ofSeconds(expirySeconds);
    }

    @Scheduled(fixedDelayString = "${documents.mdn.scan-ms:60000}")
    void scan() {
        Instant now = clock.instant();
        for (UUID id : documents.mdnDue(DocumentStatus.MDN_PENDING, now.minus(noticeInterval))) {
            transactions.execute(tx -> check(id, now)).ifPresent(changed -> changed.publish(audit));
        }
    }

    private Optional<Check> check(UUID id, Instant now) {
        var document = documents.lockById(id).orElse(null);
        if (document == null || document.getStatus() != DocumentStatus.MDN_PENDING
                || document.getMdnWaitSince() == null) return Optional.empty();
        Duration age = Duration.between(document.getMdnWaitSince(), now);
        int previous = document.getMdnNoticeCount();
        int due = Math.clamp(age.dividedBy(noticeInterval), 0, 3);
        boolean expired = age.compareTo(expiry) >= 0;
        if (due <= previous && !expired) return Optional.empty();
        document.mdnNotices(due);
        if (expired) document.status(DocumentStatus.MDN_FAILED, EXPIRED);
        return Optional.of(new Check(document.getPartnerAs2Name(), document.getMessageId(), previous, due, expired));
    }

    private record Check(String partner, String id, int previous, int due, boolean expired) {
        void publish(AuditClient audit) {
            for (int i = previous + 1; i <= due; i++) {
                audit.publish(new AuditEvent("MDN_WAIT_NOTICE", false, "system", partner, id, "Acuse pendiente. Aviso " + i));
            }
            if (expired) audit.publish(new AuditEvent("MDN_TIMEOUT", false, "system", partner, id, EXPIRED));
        }
    }
}
