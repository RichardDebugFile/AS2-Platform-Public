import { describe, expect, it } from "vitest";
import { kpiValue, previousPeriod, sourcesUnavailable, variation, x12TypeLabel } from "../pages/home/homeView";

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

describe("comparacion con el periodo anterior", () => {
    it("toma los mismos dias justo antes del rango, tambien al cruzar de mes", () => {
        expect(previousPeriod("2026-11-04", "2026-11-10")).toEqual({ from: "2026-10-28", to: "2026-11-03" });
        expect(previousPeriod("2026-03-01", "2026-03-01")).toEqual({ from: "2026-02-28", to: "2026-02-28" });
    });

    it("la variacion necesita las dos cifras y se redondea a un decimal", () => {
        expect(variation(80, 77.55)).toBe(2.5);
        expect(variation(3, null)).toBeNull();
        expect(variation(undefined, 3)).toBeNull();
    });
});
