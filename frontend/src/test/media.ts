/** Ancho de pantalla con el que corren las pruebas: escritorio, con la barra lateral desplegada. */
export const TEST_VIEWPORT_WIDTH = 1280;

/**
 * jsdom no implementa matchMedia, que usa Ant Design (breakpoints, tema). Las consultas de ancho responden
 * según TEST_VIEWPORT_WIDTH y "reducir movimiento" está activo: las pruebas corren sin animaciones.
 */
export function mediaMatches(query: string, width = TEST_VIEWPORT_WIDTH): boolean {
    if (query.includes("prefers-reduced-motion: reduce")) return true;
    const min = /min-width:\s*(\d+)px/.exec(query);
    const max = /max-width:\s*(\d+(?:\.\d+)?)px/.exec(query);
    if (min || max) return (!min || width >= Number(min[1])) && (!max || width <= Number(max[1]));
    return false;
}

export function stubMatchMedia(width = TEST_VIEWPORT_WIDTH) {
    window.matchMedia = (query: string) =>
        ({
            matches: mediaMatches(query, width),
            media: query,
            onchange: null,
            addListener: () => {},
            removeListener: () => {},
            addEventListener: () => {},
            removeEventListener: () => {},
            dispatchEvent: () => false,
        }) as MediaQueryList;
}
