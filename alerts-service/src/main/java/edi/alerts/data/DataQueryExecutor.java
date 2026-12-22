package edi.alerts.data;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Ejecuta la consulta de una regla DATA con el usuario de base de datos de solo lectura
 * ({@code ALERTS_DATA_DB_*}), en una transaccion de solo lectura que se descarta, con limite de filas y
 * de tiempo. La consulta se valida antes con {@link DataQueryValidator}.
 */
@Component
public class DataQueryExecutor {

    static final String NOT_CONFIGURED = "La base de las reglas DATA no esta configurada (ALERTS_DATA_DB_URL)";

    private final String url;
    private final String username;
    private final String password;
    private final int timeoutSeconds;

    public DataQueryExecutor(@Value("${alerts.data.url:}") String url,
            @Value("${alerts.data.username:}") String username,
            @Value("${alerts.data.password:}") String password,
            @Value("${alerts.data.timeout-seconds:10}") int timeoutSeconds) {
        this.url = url;
        this.username = username;
        this.password = password;
        this.timeoutSeconds = timeoutSeconds;
    }

    public QueryResult run(String sql, int maxRows) {
        String query = DataQueryValidator.validate(sql);
        if (url == null || url.isBlank()) {
            throw new DataQueryException(NOT_CONFIGURED, null);
        }
        Properties p = new Properties();
        p.setProperty("user", username);
        p.setProperty("password", password);
        try (Connection c = DriverManager.getConnection(url, p)) {
            c.setReadOnly(true);
            c.setAutoCommit(false);
            try (Statement st = c.createStatement()) {
                st.setQueryTimeout(timeoutSeconds);
                st.setMaxRows(maxRows + 1);
                try (ResultSet rs = st.executeQuery(query)) {
                    return read(rs, maxRows);
                }
            } finally {
                c.rollback();
            }
        } catch (SQLException e) {
            throw new DataQueryException("La consulta fallo: " + e.getMessage(), e);
        }
    }

    private static QueryResult read(ResultSet rs, int maxRows) throws SQLException {
        ResultSetMetaData meta = rs.getMetaData();
        List<String> columns = new ArrayList<>();
        for (int i = 1; i <= meta.getColumnCount(); i++) {
            columns.add(meta.getColumnLabel(i));
        }
        List<Map<String, String>> rows = new ArrayList<>();
        boolean truncated = false;
        while (rs.next()) {
            if (rows.size() == maxRows) {
                truncated = true;
                break;
            }
            Map<String, String> row = new LinkedHashMap<>();
            for (int i = 1; i <= columns.size(); i++) {
                Object v = rs.getObject(i);
                row.put(columns.get(i - 1), v == null ? null : String.valueOf(v));
            }
            rows.add(row);
        }
        return new QueryResult(columns, rows, truncated);
    }
}
