/** Reglas de presentación del Inicio, fuera del componente para mantenerlo simple. */

/**
 * Qué fuentes del tablero no se pudieron consultar: toda la petición falló o el gateway marcó la fuente
 * como no disponible. Una consulta que falló no es "no hay datos" (AS2-145, H01).
 */
export function sourcesUnavailable(loading: boolean, error: string | null, unavailable: readonly string[]) {
    if (loading) return { docs: false, partners: false };
    const failed = error !== null;
    return { docs: failed || unavailable.includes("documents"), partners: failed || unavailable.includes("partners") };
}

/** Cifra de una tarjeta: "—" si la fuente no respondió, "-" mientras no hay dato. */
export function kpiValue(unavailable: boolean, value: number | undefined): number | string {
    if (unavailable) return "—";
    return value ?? "-";
}

/** "850 · Orden de compra" si el tipo tiene nombre; si no, solo el código. */
export function x12TypeLabel(code: string, name: string): string {
    return name ? `${code} · ${name}` : code;
}
