import { describe, expect, it } from "vitest";
import { kpiValue, sourcesUnavailable, x12TypeLabel } from "../pages/home/homeView";

describe("reglas de presentación del Inicio", () => {
    it("mientras carga no marca ninguna fuente como no disponible", () => {
        expect(sourcesUnavailable(true, "falló", ["documents"])).toEqual({ docs: false, partners: false });
    });

    it("si la petición falla, ninguna fuente está disponible", () => {
        expect(sourcesUnavailable(false, "Servicio no disponible", [])).toEqual({ docs: true, partners: true });
    });

    it("con dato parcial, solo la fuente marcada", () => {
        expect(sourcesUnavailable(false, null, ["partners"])).toEqual({ docs: false, partners: true });
        expect(sourcesUnavailable(false, null, [])).toEqual({ docs: false, partners: false });
    });

    it("cifras: raya larga si no respondió, guion si aún no hay dato", () => {
        expect(kpiValue(true, 5)).toBe("—");
        expect(kpiValue(false, undefined)).toBe("-");
        expect(kpiValue(false, 0)).toBe(0);
    });

    it("tipo X12 con nombre o solo el código", () => {
        expect(x12TypeLabel("850", "Orden de compra")).toBe("850 · Orden de compra");
        expect(x12TypeLabel("999", "")).toBe("999");
    });
});
