package edi.alerts.data;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Valida el texto de una regla DATA antes de guardarla o ejecutarla: una sola sentencia SELECT (o WITH
 * ... SELECT), sin comentarios ni palabras que modifiquen datos. Es la primera barrera; la segunda es
 * el usuario de base de datos de solo lectura con el que se ejecuta.
 */
public final class DataQueryValidator {

    public static final String ONLY_SELECT = "Solo se permiten consultas SELECT";
    static final int MAX_LENGTH = 4000;
    /** Literales de texto con '' escapada; sin alternancia repetida ni retroceso (cuantificadores posesivos). */
    private static final Pattern STRINGS = Pattern.compile("'[^']*+(?:''[^']*+)*+'");
    private static final Pattern FORBIDDEN = Pattern.compile("\\b(insert|update|delete|merge|upsert|drop|alter|"
            + "create|truncate|grant|revoke|copy|call|do|execute|exec|vacuum|analyze|lock|set|reset|comment|"
            + "refresh|cluster|reindex|listen|notify|prepare|deallocate|discard|import|load|into|"
            + "pg_sleep\\w*|pg_read\\w*|pg_ls_dir|pg_terminate_backend|pg_cancel_backend|lo_import|lo_export|"
            + "dblink\\w*|set_config)\\b", Pattern.CASE_INSENSITIVE);

    private DataQueryValidator() {
    }

    /** Devuelve la consulta sin espacios sobrantes o lanza {@link IllegalArgumentException} con el motivo. */
    public static String validate(String sql) {
        if (sql == null || sql.isBlank()) {
            throw new IllegalArgumentException("La consulta es obligatoria");
        }
        String q = sql.strip();
        if (q.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("La consulta supera los " + MAX_LENGTH + " caracteres");
        }
        String code = STRINGS.matcher(q).replaceAll("''");
        if (code.contains("--") || code.contains("/*")) {
            throw new IllegalArgumentException("La consulta no puede llevar comentarios");
        }
        if (code.contains(";")) {
            throw new IllegalArgumentException("La consulta no puede llevar ';': debe ser una sola sentencia");
        }
        String start = code.toLowerCase(Locale.ROOT);
        if (!start.startsWith("select") && !start.startsWith("with")) {
            throw new IllegalArgumentException(ONLY_SELECT);
        }
        Matcher m = FORBIDDEN.matcher(code);
        if (m.find()) {
            throw new IllegalArgumentException(ONLY_SELECT + ": no admite \"" + m.group(1).toUpperCase(Locale.ROOT) + "\"");
        }
        return q;
    }
}
