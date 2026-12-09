import { readdirSync, readFileSync, statSync } from "node:fs";
import { join, resolve } from "node:path";
import { describe, expect, it } from "vitest";
import auditEn from "../i18n/locales/en/audit.json";
import auditEs from "../i18n/locales/es/audit.json";

/**
 * Tipos de evento que los servicios publican en la bitácora, leídos del código Java del repositorio:
 * el primer argumento de `new AuditEvent(...)` (literal, ternario o constante) y las constantes de
 * AuditEventTypes. Así un evento nuevo sin traducción falla aquí y no aparece en crudo en la consola
 * (AS2-145, H07).
 */
const ROOT = resolve(__dirname, "../../..");
const EVENT = /"([A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+)"/g;
const CONSTANT = /String\s+([A-Z][A-Z0-9_]*)\s*=\s*"([A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+)"/g;

function javaFiles(dir: string, out: string[] = []): string[] {
    for (const name of readdirSync(dir)) {
        if (name === "node_modules" || name === "target" || name.startsWith(".")) continue;
        const path = join(dir, name);
        if (statSync(path).isDirectory()) javaFiles(path, out);
        else if (name.endsWith(".java") && path.includes(join("src", "main"))) out.push(path);
    }
    return out;
}

function literals(text: string): string[] {
    return [...text.matchAll(EVENT)].map((m) => m[1]);
}

function emittedEventTypes(): Set<string> {
    const found = new Set<string>();
    const services = readdirSync(ROOT).filter((d) => d.endsWith("-service") || d === "as2-adapter" || d === "gateway");
    for (const file of services.flatMap((s) => javaFiles(join(ROOT, s)))) {
        const src = readFileSync(file, "utf8");
        const constants = new Map([...src.matchAll(CONSTANT)].map((m) => [m[1], m[2]]));
        if (file.endsWith("AuditEventTypes.java")) constants.forEach((v) => found.add(v));
        for (const call of src.matchAll(/new AuditEvent\(\s*([^,]+),/g)) {
            const arg = call[1].trim();
            const direct = literals(arg);
            if (direct.length > 0) {
                direct.forEach((v) => found.add(v));
                continue;
            }
            const name = arg.split(".").pop() ?? arg;
            if (constants.has(name)) {
                found.add(constants.get(name)!);
                continue;
            }
            // Variable local o parámetro: sus asignaciones y, si llega como parámetro, las constantes del archivo.
            const assigned = [...src.matchAll(new RegExp(`\\b${name}\\s*=\\s*([^;]+);`, "g"))].flatMap((m) => literals(m[1]));
            (assigned.length > 0 ? assigned : [...constants.values()]).forEach((v) => found.add(v));
        }
    }
    return found;
}

describe("tipos de evento de la bitácora", () => {
    const emitted = emittedEventTypes();

    it("encuentra los eventos de los servicios", () => {
        // Muestra de cada servicio: si el análisis deja de encontrarlos, la prueba no sirve.
        for (const known of ["PARTNER_CREATED", "DOCUMENT_SEND_FAILED", "MDN_TIMEOUT", "SMTP_CONFIG_UPDATED"]) {
            expect(emitted, known).toContain(known);
        }
    });

    it.each([["es", auditEs.types], ["en", auditEn.types]] as const)("todos tienen traducción en %s", (_, types) => {
        const missing = [...emitted].filter((type) => !(type in types)).sort((a, b) => a.localeCompare(b));
        expect(missing).toEqual([]);
    });
});
