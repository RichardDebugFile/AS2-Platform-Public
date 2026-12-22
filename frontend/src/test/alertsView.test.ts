import { describe, expect, it } from "vitest";
import { looksLikeEmail, notificationLevel, parseThresholds, ruleStateLevel, severityLevel } from "../pages/alerts/alertsView";
import { payloadFields } from "../service/alertsApi";

describe("vista de alertas", () => {
    it("lee los umbrales en cualquier orden y sin repetir", () => {
        expect(parseThresholds("7, 30 15;30")).toEqual([30, 15, 7]);
        expect(parseThresholds("")).toBeNull();
        expect(parseThresholds("0")).toBeNull();
        expect(parseThresholds("366")).toBeNull();
        expect(parseThresholds("7.5")).toBeNull();
        expect(parseThresholds("siete")).toBeNull();
    });

    it("asigna un nivel fijo a cada estado y severidad", () => {
        expect(["ACTIVE", "SNOOZED", "PAUSED"].map((s) => ruleStateLevel(s as never))).toEqual(["ok", "warning", "neutral"]);
        expect(["SENT", "FAILED", "PENDING", "ACKNOWLEDGED"].map((s) => notificationLevel(s as never))).toEqual([
            "ok",
            "error",
            "progress",
            "neutral",
        ]);
        expect(["CRITICAL", "HIGH", "MEDIUM", "LOW"].map((s) => severityLevel(s as never))).toEqual([
            "error",
            "warning",
            "progress",
            "neutral",
        ]);
    });

    it("muestra los datos del aviso como pares y el texto sin formato tal cual", () => {
        expect(payloadFields(JSON.stringify({ Filas: "3", Detalle: { a: 1 } }))).toEqual([
            ["Filas", "3"],
            ["Detalle", '{"a":1}'],
        ]);
        expect(payloadFields("no es json")).toEqual([["", "no es json"]]);
    });

    it("reconoce un correo sin expresion regular con retroceso", () => {
        expect(looksLikeEmail("ops@example.com")).toBe(true);
        for (const bad of ["", "ops", "@example.com", "ops@", "ops@example", "ops@example.", "o ps@example.com", "a@b@example.com", "ops@.com"]) {
            expect(looksLikeEmail(bad), bad).toBe(false);
        }
        expect(looksLikeEmail("a@" + "b".repeat(50_000))).toBe(false);
    });
});
