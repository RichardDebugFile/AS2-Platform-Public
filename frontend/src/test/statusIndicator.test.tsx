import { fireEvent, render, screen } from "@testing-library/react";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import StatusIndicator from "../components/StatusIndicator";
import { copyNeedsAttention, documentStatusLevel, folderHealthLevel, validityLevel } from "../components/status";
import { DOCUMENT_STATUSES, type DocumentStatus } from "../service/documentsApi";

describe("indicador único de estado (AS2-147)", () => {
    it.each(["ok", "progress", "warning", "error", "neutral"] as const)("nivel %s: forma propia, texto visible y clase de color", (level) => {
        const { container } = render(<StatusIndicator level={level} label={`Texto ${level}`} />);
        expect(screen.getByText(`Texto ${level}`)).toBeInTheDocument();
        expect(container.querySelector(".status-indicator")).toHaveClass(`status-${level}`);
        expect(container.querySelector(`svg[data-level="${level}"]`)).toHaveAttribute("aria-hidden", "true");
    });

    it("cada nivel dibuja una forma distinta", () => {
        const shapes = (["ok", "progress", "warning", "error", "neutral"] as const).map((level) => {
            const { container, unmount } = render(<StatusIndicator level={level} label={level} />);
            const svg = container.querySelector("svg")!.innerHTML;
            unmount();
            return svg;
        });
        expect(new Set(shapes).size).toBe(5);
    });

    it("el código técnico y la explicación solo aparecen en el tooltip", async () => {
        render(<StatusIndicator level="error" label="Envío fallido" hint="No se pudo entregar." code="SEND_FAILED" />);
        expect(screen.queryByText("SEND_FAILED")).not.toBeInTheDocument();
        fireEvent.mouseEnter(screen.getByTestId("status-indicator"));
        expect(await screen.findByText("SEND_FAILED")).toBeInTheDocument();
        expect(screen.getByText("No se pudo entregar.")).toBeInTheDocument();
    });

    it("solo con el código, el tooltip muestra el código", async () => {
        render(<StatusIndicator level="ok" label="En línea" code="UP" />);
        fireEvent.mouseEnter(screen.getByTestId("status-indicator"));
        expect(await screen.findByText("UP")).toBeInTheDocument();
    });
});

describe("tabla única de niveles", () => {
    it("los documentos siguen la clasificación del tablero del backend (Dashboard.outcome)", () => {
        const java = readFileSync(resolve(__dirname, "../../../documents-service/src/main/java/edi/documents/query/Dashboard.java"), "utf8");
        const set = (name: string) => new Set([...(new RegExp(`${name} = EnumSet\\.of\\(([^;]+)\\);`).exec(java)?.[1] ?? "").matchAll(/DocumentStatus\.([A-Z_]+)/g)].map((m) => m[1]));
        const ok = set("OK");
        const failed = set("FAILED");
        expect(ok.size).toBeGreaterThan(0);
        expect(failed.size).toBeGreaterThan(0);
        for (const status of DOCUMENT_STATUSES as readonly DocumentStatus[]) {
            let expected = "progress";
            if (status === "DUPLICATE") expected = "neutral";
            else if (ok.has(status)) expected = "ok";
            else if (failed.has(status)) expected = "error";
            expect(documentStatusLevel(status), status).toBe(expected);
        }
    });

    it("copia, salud de carpetas y vigencia", () => {
        expect(copyNeedsAttention("COPIED")).toBe(false);
        expect(copyNeedsAttention("WATCHER_MANAGED")).toBe(false);
        expect(copyNeedsAttention("PENDING")).toBe(true);
        expect(folderHealthLevel("OK")).toBe("ok");
        expect(folderHealthLevel("MISSING")).toBe("warning");
        expect(folderHealthLevel("NO_ACCESS")).toBe("warning");
        expect(folderHealthLevel("ERROR")).toBe("error");
        expect(validityLevel("VALID")).toBe("ok");
        expect(validityLevel("EXPIRING")).toBe("warning");
        expect(validityLevel("EXPIRED")).toBe("error");
        expect(validityLevel("NOT_YET_VALID")).toBe("neutral");
    });
});
