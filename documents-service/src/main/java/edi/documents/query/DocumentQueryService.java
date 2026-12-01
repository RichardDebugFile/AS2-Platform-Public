package edi.documents.query;

import edi.documents.ingest.DocumentNotFoundException;
import edi.documents.storage.DocumentFileStorage;
import edi.documents.storage.PartnerFolders;
import edi.documents.store.Direction;
import edi.documents.store.Document;
import edi.documents.store.DocumentMdn;
import edi.documents.store.DocumentMdnRepository;
import edi.documents.store.DocumentRepository;
import edi.documents.store.DocumentRepository.DashboardRow;
import edi.documents.store.DocumentStatus;
import edi.documents.store.PartnerCopyStatus;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Busqueda, detalle, estadisticas y estado de las copias de los documentos (HU-14). */
@Service
@Transactional(readOnly = true)
public class DocumentQueryService {

    public static final int MAX_PAGE_SIZE = 100;
    private static final String CREATED_AT = "createdAt";
    private static final char LIKE_ESCAPE = '\\';
    static final int STATS_DAYS = 7;

    /** Filtros de busqueda; todos opcionales. Las fechas son dias completos en la zona del negocio. */
    public record Filter(String partner, Direction direction, String typeCode, DocumentStatus status, LocalDate from,
            LocalDate to, String messageId, String isaControl) {
    }

    public record PageView<T>(List<T> content, int number, int size, long totalElements, int totalPages) {
    }

    /** Donde esta cada una de las tres copias del documento. */
    public record StorageStatus(boolean database, boolean repositoryFile, String fileName, boolean partnerCopy,
            PartnerCopyStatus partnerCopyStatus) {
    }

    public record DayCount(LocalDate day, long count) {
    }

    public record Stats(long total, Map<String, Long> byStatus, Map<String, Long> byType,
            Map<String, Long> byDirection, List<DayCount> lastDays) {
    }

    public record MdnView(UUID documentId, String disposition, String receivedMic, Boolean micMatches,
            Boolean signatureValid, Instant receivedAt) {
    }

    private final DocumentRepository documents;
    private final DocumentMdnRepository mdns;
    private final DocumentFileStorage storage;
    private final PartnerFolders folders;
    private final Clock clock;
    private final ZoneId zone;

    public DocumentQueryService(DocumentRepository documents, DocumentMdnRepository mdns, DocumentFileStorage storage,
            PartnerFolders folders, Clock clock, @Value("${documents.zone:America/Guayaquil}") String zone) {
        this.documents = documents;
        this.mdns = mdns;
        this.storage = storage;
        this.folders = folders;
        this.clock = clock;
        this.zone = ZoneId.of(zone);
    }

    public PageView<DocumentView> search(Filter f, int page, int size) {
        int s = Math.clamp(size, 1, MAX_PAGE_SIZE);
        Page<Document> result = documents.findAll(spec(f, true),
                PageRequest.of(Math.max(page, 0), s, Sort.by(Sort.Direction.DESC, CREATED_AT)));
        return new PageView<>(result.map(DocumentView::of).getContent(), result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages());
    }

    public List<DocumentView> recent(int limit) {
        return documents.findAll(PageRequest.of(0, Math.clamp(limit, 1, MAX_PAGE_SIZE),
                Sort.by(Sort.Direction.DESC, CREATED_AT))).map(DocumentView::of).getContent();
    }

    public Document get(UUID id) {
        return documents.findById(id).orElseThrow(() -> new DocumentNotFoundException("No existe el documento " + id));
    }

    public DocumentView byMessageId(String messageId) {
        return documents.findByMessageId(messageId == null ? "" : messageId.strip()).map(DocumentView::of)
                .orElseThrow(() -> new DocumentNotFoundException("No hay documento con el Message-ID " + messageId));
    }

    public MdnView mdn(UUID id) {
        DocumentMdn m = mdns.findById(id)
                .orElseThrow(() -> new DocumentNotFoundException("El documento " + id + " no tiene MDN"));
        return new MdnView(m.getDocumentId(), m.getDisposition(), m.getReceivedMic(), m.getMicMatches(),
                m.getSignatureValid(), m.getReceivedAt());
    }

    public StorageStatus storageStatus(UUID id) {
        Document d = get(id);
        return new StorageStatus(true, storage.exists(d.getFilePath()), DocumentView.of(d).fileName(),
                folders.present(d.getPartnerCopyPath()), d.getPartnerCopyStatus());
    }

    public Stats stats() {
        Map<String, Long> byStatus = counts(documents.countByStatus());
        long total = byStatus.values().stream().mapToLong(Long::longValue).sum();
        LocalDate today = LocalDate.now(clock.withZone(zone));
        LocalDate first = today.minusDays(STATS_DAYS - 1L);
        Map<LocalDate, Long> perDay = new TreeMap<>();
        for (int i = 0; i < STATS_DAYS; i++) {
            perDay.put(first.plusDays(i), 0L);
        }
        for (Instant at : documents.createdSince(first.atStartOfDay(zone).toInstant())) {
            perDay.merge(at.atZone(zone).toLocalDate(), 1L, Long::sum);
        }
        List<DayCount> days = new ArrayList<>();
        perDay.forEach((day, n) -> days.add(new DayCount(day, n)));
        return new Stats(total, byStatus, counts(documents.countByType()), counts(documents.countByDirection()), days);
    }

    /** Rango maximo del tablero: un año. */
    static final int DASHBOARD_MAX_DAYS = 366;

    /**
     * Tablero de Inicio (AS2-99): por defecto los ultimos 7 dias. Socio y direccion son opcionales;
     * un rango invertido o de mas de un año se rechaza.
     */
    public Dashboard dashboard(LocalDate from, LocalDate to, Direction direction, String partner) {
        Filter f = dashboardFilter(from, to, direction, partner);
        List<DashboardRow> rows = documents.findBy(spec(f, false), q -> q.as(DashboardRow.class).all());
        return Dashboard.of(f.from(), f.to(), rows, zone);
    }

    public String report(LocalDate from, LocalDate to, Direction direction, String partner) {
        Filter filters = dashboardFilter(from, to, direction, partner);
        int maximumRows = 50_000;
        var rows = documents.findBy(spec(filters, false), q -> q.sortBy(Sort.by(CREATED_AT, "id"))
                .limit(maximumRows + 1).all());
        if (rows.size() > maximumRows) throw new IllegalArgumentException("Acorte el periodo para exportar hasta 50 000 documentos");
        return DocumentReportCsv.write(rows);
    }

    private Filter dashboardFilter(LocalDate from, LocalDate to, Direction direction, String partner) {
        LocalDate last = to != null ? to : LocalDate.now(clock.withZone(zone));
        LocalDate first = from != null ? from : last.minusDays(STATS_DAYS - 1L);
        if (first.isAfter(last)) {
            throw new IllegalArgumentException("La fecha inicial es posterior a la final");
        }
        if (first.plusDays(DASHBOARD_MAX_DAYS).isBefore(last)) {
            throw new IllegalArgumentException("El rango no puede superar " + DASHBOARD_MAX_DAYS + " dias");
        }
        return new Filter(partner, direction, null, null, first, last, null, null);
    }

    private static Map<String, Long> counts(List<Object[]> rows) {
        Map<String, Long> m = new LinkedHashMap<>();
        for (Object[] r : rows) {
            m.put(String.valueOf(r[0]), ((Number) r[1]).longValue());
        }
        return m;
    }

    /**
     * Filtros de la consulta. En el repositorio ({@code partialText}) socio, Message-ID e ISA encuentran
     * por parte del texto, sin distinguir mayusculas (AS2-105); en el tablero el socio se elige de una
     * lista y se compara completo.
     */
    private Specification<Document> spec(Filter f, boolean partialText) {
        return (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (partialText) {
                addContains(p, cb, root, "partnerAs2Name", f.partner());
                addContains(p, cb, root, "messageId", f.messageId());
                addContains(p, cb, root, "isaControl", f.isaControl());
            } else {
                if (hasText(f.partner())) {
                    p.add(cb.equal(cb.upper(root.get("partnerAs2Name")), f.partner().strip().toUpperCase()));
                }
                addEqual(p, cb, root, "messageId", text(f.messageId()));
                addEqual(p, cb, root, "isaControl", text(f.isaControl()));
            }
            addEqual(p, cb, root, "direction", f.direction());
            addEqual(p, cb, root, "status", f.status());
            addEqual(p, cb, root, "typeCode", text(f.typeCode()));
            if (f.from() != null) {
                p.add(cb.greaterThanOrEqualTo(root.get(CREATED_AT), f.from().atStartOfDay(zone).toInstant()));
            }
            if (f.to() != null) {
                p.add(cb.lessThan(root.get(CREATED_AT), f.to().plusDays(1).atStartOfDay(zone).toInstant()));
            }
            return cb.and(p.toArray(Predicate[]::new));
        };
    }

    /** Agrega {@code campo = valor} si hay valor. */
    private static void addEqual(List<Predicate> p, CriteriaBuilder cb, Root<Document> root, String field,
            Object value) {
        if (value != null) {
            p.add(cb.equal(root.get(field), value));
        }
    }

    /** Agrega {@code campo contiene valor} sin distinguir mayusculas, si hay valor. */
    private static void addContains(List<Predicate> p, CriteriaBuilder cb, Root<Document> root, String field,
            String value) {
        if (hasText(value)) {
            p.add(cb.like(cb.lower(root.<String>get(field)), containsPattern(value), LIKE_ESCAPE));
        }
    }

    /** {@code %valor%} en minusculas, con los comodines de LIKE escapados para buscarlos como texto. */
    static String containsPattern(String value) {
        String escaped = value.strip().toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }

    private static String text(String s) {
        return hasText(s) ? s.strip() : null;
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }
}
