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

/** Periodo anterior de la misma duración, justo antes del rango (AAAA-MM-DD), para comparar las cifras. */
export function previousPeriod(from: string, to: string): { from: string; to: string } {
    const day = 86_400_000;
    const start = Date.parse(`${from}T00:00:00Z`);
    const end = Date.parse(`${to}T00:00:00Z`);
    const days = Math.round((end - start) / day) + 1;
    const iso = (ms: number) => new Date(ms).toISOString().slice(0, 10);
    return { from: iso(start - days * day), to: iso(start - day) };
}

/** Diferencia con el periodo anterior; null si falta alguna de las dos cifras. */
export function variation(current: number | null | undefined, previous: number | null | undefined): number | null {
    if (current == null || previous == null) return null;
    return Math.round((current - previous) * 10) / 10;
}
