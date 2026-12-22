package edi.alerts.cert;

import java.time.Instant;

/**
 * Certificado vigilado: de un socio o el TLS propio.
 *
 * @param key     identifica el certificado en las claves de deduplicacion (no cambia mientras sea el mismo)
 * @param label   texto para el aviso, p. ej. "certificado de cifrado de SOCIO-A"
 * @param subject asunto del certificado
 * @param validTo fin de la vigencia
 */
public record WatchedCertificate(String key, String label, String subject, Instant validTo) {
}
