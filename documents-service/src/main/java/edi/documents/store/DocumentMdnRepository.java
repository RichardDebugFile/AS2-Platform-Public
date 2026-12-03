package edi.documents.store;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface DocumentMdnRepository extends JpaRepository<DocumentMdn, UUID> {
    List<DocumentMdn> findAllByOrderByReceivedAtDesc(Pageable page);

    @Query("""
            select d.partnerAs2Name as partner, m.disposition as disposition, m.micMatches as micMatches, count(m) as amount
            from DocumentMdn m join Document d on m.documentId = d.id
            group by d.partnerAs2Name, m.disposition, m.micMatches
            """)
    List<CountByDisposition> countByPartnerAndDisposition();

    interface CountByDisposition {
        String getPartner();
        String getDisposition();
        Boolean getMicMatches();
        long getAmount();
    }
}
