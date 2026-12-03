package edi.documents.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import edi.documents.audit.AuditClient;
import edi.documents.audit.AuditEvent;
import edi.documents.store.Direction;
import edi.documents.store.Document;
import edi.documents.store.DocumentRepository;
import edi.documents.store.DocumentStatus;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

class MdnTimeoutsTest {
    @Test
    void registraTresAvisosYVencimientoUnaSolaVez() {
        var now = Instant.parse("2026-01-01T12:00:00Z");
        var documents = mock(DocumentRepository.class);
        var transaction = mock(TransactionTemplate.class);
        var audit = mock(AuditClient.class);
        var id = UUID.randomUUID();
        var entry = new Document(id, "SOCIO", Direction.OUTBOUND, "<id@example.com>", now.minusSeconds(1200));
        entry.waitForMdn(now.minusSeconds(1200));
        entry.status(DocumentStatus.MDN_PENDING, null);
        when(documents.mdnDue(eq(DocumentStatus.MDN_PENDING), any())).thenReturn(List.of(id));
        when(documents.lockById(id)).thenReturn(Optional.of(entry));
        when(transaction.execute(any())).thenAnswer(call -> call.<TransactionCallback<?>>getArgument(0).doInTransaction(null));
        var service = new MdnTimeouts(documents, transaction, audit, Clock.fixed(now, ZoneOffset.UTC), 300, 1200);
        service.scan();
        service.scan();
        assertThat(entry.getStatus()).isEqualTo(DocumentStatus.MDN_FAILED);
        assertThat(entry.getMdnNoticeCount()).isEqualTo(3);
        for (int i = 1; i <= 3; i++) {
            verify(audit, times(1)).publish(new AuditEvent("MDN_WAIT_NOTICE", false, "system", "SOCIO",
                    entry.getMessageId(), "Acuse pendiente. Aviso " + i));
        }
        verify(audit).publish(new AuditEvent("MDN_TIMEOUT", false, "system", "SOCIO",
                entry.getMessageId(), MdnTimeouts.EXPIRED));
    }
}
