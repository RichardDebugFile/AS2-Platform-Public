package edi.alerts.data;

import java.util.List;
import java.util.Map;

/** Filas que devolvio una regla DATA (como texto) y si habia mas que el limite. */
public record QueryResult(List<String> columns, List<Map<String, String>> rows, boolean truncated) {

    public int count() {
        return rows.size();
    }
}
