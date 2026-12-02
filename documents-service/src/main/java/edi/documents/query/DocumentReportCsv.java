package edi.documents.query;

import edi.documents.store.Document;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

final class DocumentReportCsv {
    private DocumentReportCsv() {}

    static String write(List<Document> documents) {
        var csv = new StringBuilder("\uFEFFfecha_utc,socio,direccion,tipo,estado,message_id,isa13\r\n");
        for (Document document : documents) {
            csv.append(Stream.of(document.getCreatedAt().toString(), document.getPartnerAs2Name(),
                    document.getDirection().name(), document.getTypeCode(), document.getStatus().name(),
                    document.getMessageId(), document.getIsaControl())
                    .map(DocumentReportCsv::cell).collect(Collectors.joining(","))).append("\r\n");
        }
        return csv.toString();
    }

    /** Conserva las reglas de la exportación de bitácora para Excel (HU-10). */
    static String cell(String raw) {
        String value = raw == null ? "" : raw;
        if (!value.isEmpty() && "=+-@\t\r\n".indexOf(value.charAt(0)) >= 0) value = "'" + value;
        boolean quoted = value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r");
        return quoted ? '"' + value.replace("\"", "\"\"") + '"' : value;
    }
}
