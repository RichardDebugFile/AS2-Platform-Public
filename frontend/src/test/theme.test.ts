import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { buildTheme, colorsFor, outcomeColorsFor, statusFor, type StatusLevel, type ThemeMode } from "../theme";

/** Contraste WCAG 2.x entre dos colores #RRGGBB. */
function luminance(hex: string): number {
    const [r, g, b] = [1, 3, 5].map((i) => Number.parseInt(hex.slice(i, i + 2), 16) / 255)
        .map((c) => (c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4));
    return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

function contrast(a: string, b: string): number {
    const [hi, lo] = [luminance(a), luminance(b)].sort((x, y) => y - x);
    return (hi + 0.05) / (lo + 0.05);
}

const MODES: ThemeMode[] = ["light", "dark"];
const LEVELS: StatusLevel[] = ["ok", "progress", "warning", "error", "info", "neutral", "accent"];
const css = readFileSync(resolve(__dirname, "../index.css"), "utf8");

describe("tema: contraste WCAG 2.2 AA (AS2-146)", () => {
    it.each(MODES)("texto principal, secundario y de enlace ≥ 4,5:1 en modo %s", (mode) => {
        const c = colorsFor(mode);
        for (const bg of [c.bgSurface, c.bgApp, c.bgSubtle]) {
            expect(contrast(c.textPrimary, bg)).toBeGreaterThanOrEqual(4.5);
            expect(contrast(c.textSecondary, bg)).toBeGreaterThanOrEqual(4.5);
            expect(contrast(c.primary, bg)).toBeGreaterThanOrEqual(4.5);
        }
        expect(contrast(c.textPlaceholder, c.bgSurface)).toBeGreaterThanOrEqual(4.5);
    });

    it.each(MODES)("colores de estado como texto ≥ 4,5:1 sobre la superficie en modo %s", (mode) => {
        const c = colorsFor(mode);
        for (const fg of [c.success, c.warning, c.error, c.info, c.neutral]) {
            expect(contrast(fg, c.bgSurface)).toBeGreaterThanOrEqual(4.5);
        }
    });

    it.each(MODES)("etiquetas de estado ≥ 4,5:1 sobre su fondo en modo %s", (mode) => {
        const tones = statusFor(mode);
        for (const level of LEVELS) {
            expect(contrast(tones[level].text, tones[level].bg), level).toBeGreaterThanOrEqual(4.5);
        }
    });

    it.each(MODES)("colores de los gráficos ≥ 3:1 sobre la superficie en modo %s", (mode) => {
        const surface = colorsFor(mode).bgSurface;
        for (const fill of Object.values(outcomeColorsFor(mode))) {
            expect(contrast(fill, surface)).toBeGreaterThanOrEqual(3);
        }
    });

    it("las variables CSS de estado coinciden con theme.ts en los dos modos", () => {
        const [lightBlock, darkBlock] = [
            css.slice(css.indexOf("--as2-status-ok-text"), css.indexOf(':root[data-theme="dark"]')),
            css.slice(css.indexOf(':root[data-theme="dark"]')),
        ];
        for (const [mode, block] of [["light", lightBlock], ["dark", darkBlock]] as const) {
            const tones = statusFor(mode);
            for (const level of LEVELS.filter((l) => l !== "neutral")) {
                for (const part of ["text", "bg", "border"] as const) {
                    const value = new RegExp(`--as2-status-${level}-${part}:\\s*(#[0-9a-f]{6})`, "i").exec(block)?.[1];
                    expect(value?.toLowerCase(), `${mode} ${level} ${part}`).toBe(tones[level][part].toLowerCase());
                }
            }
        }
    });

    it("el texto del botón principal ≥ 4,5:1 sobre el azul primario en los dos modos", () => {
        const dark = colorsFor("dark");
        expect(buildTheme("dark").components?.Button?.primaryColor).toBe(dark.bgApp);
        expect(contrast(dark.bgApp, dark.primary)).toBeGreaterThanOrEqual(4.5);
        expect(contrast("#FFFFFF", colorsFor("light").primary)).toBeGreaterThanOrEqual(4.5);
    });

    it("el tema de Ant Design usa el algoritmo y los textos del modo", () => {
        const dark = buildTheme("dark");
        expect(dark.token?.colorTextDescription).toBe(colorsFor("dark").textSecondary);
        expect(dark.token?.colorBgContainer).toBe(colorsFor("dark").bgSurface);
        expect(buildTheme("light").token?.colorTextDescription).toBe(colorsFor("light").textSecondary);
        expect(dark.algorithm).not.toBe(buildTheme("light").algorithm);
    });
});
