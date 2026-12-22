import { afterEach, describe, expect, it, vi } from "vitest";
import { createDemoState, dashboardOf, handle, type DemoState } from "../demo/demoApi";
import { initialDocuments, seeded } from "../demo/demoData";
import { DEMO_ORIGIN, installDemo } from "../demo/installDemo";

const NOW = Date.UTC(2026, 11, 21, 15, 0, 0);
const get = (s: DemoState, path: string) => handle(s, "GET", path, undefined);
const body = <T>(s: DemoState, path: string) => get(s, path).body as T;

describe("datos de la demostracion (AS2-164)", () => {
    it("son ficticios y siempre los mismos", () => {
        expect(seeded(1)()).toBe(seeded(1)());
        const docs = initialDocuments(NOW);
        expect(docs).toEqual(initialDocuments(NOW));
        expect(docs.length).toBeGreaterThan(60);
        const s = createDemoState(NOW);
        const text = JSON.stringify([s.partners, s.users, s.smtp, s.docs.slice(0, 5)]);
        const hosts = [...text.matchAll(/(?:https?:\/\/|@)([a-z0-9.-]+)/g)].map((m) => m[1]);
        expect(hosts.length).toBeGreaterThan(5);
        for (const host of hosts) {
            expect(/(^|\.)example\.com$/.test(host) || /^192\.0\.2\.\d+$/.test(host), host).toBe(true);
        }
    });

    it("los estados son coherentes con la direccion", () => {
        for (const d of initialDocuments(NOW)) {
            if (d.direction === "INBOUND") expect(["SENT", "MDN_RECEIVED", "MDN_PENDING", "SEND_FAILED", "MDN_FAILED"]).not.toContain(d.status);
            else expect(["RECEIVED", "DELIVERED", "VALIDATED", "VALIDATION_FAILED", "DUPLICATE"]).not.toContain(d.status);
        }
    });
});

describe("backend imitado", () => {
    it("cualquier usuario entra como administrador de la demo", () => {
        const s = createDemoState(NOW);
        const login = handle(s, "POST", "/auth/login", { username: "x", password: "y" });
        expect(login.status).toBe(200);
        expect(login.body).toMatchObject({ username: "demo", roles: ["ADMIN"] });
        expect(body(s, "/users/me")).toMatchObject({ username: "demo" });
        expect(handle(s, "POST", "/auth/logout", {}).status).toBe(204);
        expect(get(s, "/.well-known/jwks.json").status).toBe(200);
    });

    it("el tablero cuenta con las reglas del backend y respeta los filtros", () => {
        const s = createDemoState(NOW);
        const d = dashboardOf(s, new URLSearchParams({ from: "2026-11-22", to: "2026-12-21" }));
        expect(d.total).toBe(d.ok + d.failed + d.inProgress + d.duplicates);
        expect(d.byDay).toHaveLength(30);
        expect(d.byDay.reduce((n, x) => n + x.total, 0)).toBe(d.total);
        expect(d.successRate).toBeGreaterThan(0);
        const outbound = dashboardOf(s, new URLSearchParams({ from: "2026-11-22", to: "2026-12-21", direction: "OUTBOUND" }));
        expect(outbound.byDirection.INBOUND).toBeUndefined();
        const one = dashboardOf(s, new URLSearchParams({ partner: "MAYORISTA-SUR" }));
        expect(one.byPartner.map((p) => p.partner)).toEqual(["MAYORISTA-SUR"]);
        const overview = body<{ directory: { expiring: { partner: string }[] } }>(s, "/api/dashboard?from=2026-11-22&to=2026-12-21");
        expect(overview.directory.expiring.map((c) => c.partner)).toContain("DISTRIB-NORTE");
        expect(dashboardOf(s, new URLSearchParams({ from: "2000-01-01", to: "2000-01-02" })).successRate).toBeNull();
    });

    it("documentos: busqueda, detalle, contenido, MDN y borrado", () => {
        const s = createDemoState(NOW);
        const page = body<{ content: { id: string; status: string }[]; totalElements: number }>(s, "/api/documents/search?direction=INBOUND&page=0&size=5");
        expect(page.content).toHaveLength(5);
        const id = page.content[0].id;
        expect(body<{ id: string }>(s, `/api/documents/${id}`).id).toBe(id);
        expect(String(get(s, `/api/documents/${id}/payload`).body)).toMatch(/^ISA\*/);
        expect(body(s, `/api/documents/${id}/storage-status`)).toMatchObject({ database: true });
        const withMdn = s.docs.find((d) => d.status === "MDN_RECEIVED")!;
        expect(body(s, `/api/documents/${withMdn.id}/mdn`)).toMatchObject({ micMatches: true });
        expect(get(s, `/api/documents/${id}/mdn`).status).toBe(404);
        expect(body<unknown[]>(s, "/api/documents/recent?limit=3")).toHaveLength(3);
        expect(body(s, "/api/documents/stats")).toMatchObject({ total: s.docs.length });
        expect(get(s, "/api/documents/no-existe").status).toBe(404);
        expect(handle(s, "DELETE", `/api/documents/${id}`, undefined).status).toBe(204);
        expect(get(s, `/api/documents/${id}`).status).toBe(404);
        const created = handle(s, "POST", "/api/documents/ingest/as2?partner=FLORES-ANDES&direction=OUTBOUND", "ISA*");
        expect(created.status).toBe(201);
        expect(body<unknown[]>(s, "/api/documents/x12/schemas").length).toBeGreaterThan(0);
        expect(handle(s, "POST", "/api/documents/x12/parse", "ISA").body).toMatchObject({ typeCode: "850" });
        expect(handle(s, "POST", "/api/documents/x12/validate", "ISA").body).toMatchObject({ status: "VALIDATED" });
        expect(String(handle(s, "POST", "/api/documents/x12/generate", {}).body)).toContain("ST*850");
    });

    it("bitacora con filtros y la causa de los fallos", () => {
        const s = createDemoState(NOW);
        const failed = s.docs.find((d) => d.status === "SEND_FAILED")!;
        const page = body<{ content: { detail: string }[] }>(s, `/api/audit-logs?messageId=${encodeURIComponent(failed.messageId)}&status=FAILURE&page=0&size=1`);
        expect(page.content[0].detail).toContain("HTTP 503");
        expect(body<string[]>(s, "/api/audit-logs/event-types")).toContain("DOCUMENT_SEND_FAILED");
        expect(String(get(s, "/api/audit-logs/export").body)).toContain("fecha_utc");
    });

    it("socios: alta, configuracion, baja, reactivacion y borrado", () => {
        const s = createDemoState(NOW);
        expect(body<unknown[]>(s, "/api/partners")).toHaveLength(3);
        expect(body<unknown[]>(s, "/api/partners/inactive")).toHaveLength(1);
        const created = handle(s, "POST", "/api/partners/complete", { partner: { as2Name: "NUEVO", serverAddress: "as2.nuevo.example.com", port: 443 } });
        const id = (created.body as { partner: { id: string } }).partner.id;
        expect(body(s, `/api/partners/${id}`)).toMatchObject({ endpointUrl: "https://as2.nuevo.example.com/as2" });
        expect(handle(s, "PUT", `/api/partners/${id}/incoming-config`, { incomingFolder: "/x" }).status).toBe(200);
        expect(body(s, `/api/partners/${id}/incoming-config`)).toEqual({ incomingFolder: "/x" });
        expect(handle(s, "PUT", `/api/partners/${id}`, { partnerName: "Nuevo nombre" }).body).toMatchObject({ partnerName: "Nuevo nombre" });
        expect(body<unknown[]>(s, `/api/partners/${id}/certificates`)).toHaveLength(2);
        expect(String(get(s, `/api/partners/${id}/certificates/x/pem`).body)).toContain("BEGIN CERTIFICATE");
        expect(body(s, `/api/partners/${id}/folders`)).toMatchObject({ health: "OK" });
        expect(body<unknown[]>(s, `/api/partners/${id}/document-types`)).toHaveLength(2);
        expect(handle(s, "DELETE", `/api/partners/${id}`, undefined).status).toBe(204);
        expect(handle(s, "PATCH", `/api/partners/${id}/status`, { active: true }).body).toMatchObject({ active: true });
        expect(handle(s, "DELETE", `/api/partners/${id}/purge?confirm=NUEVO`, undefined).status).toBe(204);
        expect(get(s, `/api/partners/${id}`).status).toBe(404);
        for (const path of [`/api/partners/${id}/mdn-config`, `/api/partners/${id}/folders`, `/api/partners/${id}/certificates`]) {
            expect(get(s, path).status).toBe(404);
        }
        expect(handle(s, "PUT", `/api/partners/${id}/mdn-config`, {}).status).toBe(404);
        expect(handle(s, "PUT", `/api/partners/${id}`, {}).status).toBe(404);
        expect(handle(s, "PATCH", `/api/partners/${id}/status`, {}).status).toBe(404);
        expect(handle(s, "DELETE", `/api/partners/${id}`, undefined).status).toBe(404);
        expect(body<unknown[]>(s, "/api/partners/folder-statuses")).toHaveLength(3);
        expect(body(s, "/api/catalogs/algorithms")).toHaveProperty("signing");
        expect(body<unknown[]>(s, "/api/catalogs/document-types")).toHaveLength(4);
    });

    it("usuarios, correo, motor AS2, estado y alertas", () => {
        const s = createDemoState(NOW);
        expect(body<{ totalElements: number }>(s, "/users?page=0&size=20").totalElements).toBe(3);
        const u = handle(s, "POST", "/users", { username: "nuevo", email: "nuevo@example.com", roles: ["AUDITOR"] }).body as { id: string };
        expect(handle(s, "PATCH", `/users/${u.id}/active`, { active: false }).body).toMatchObject({ active: false });
        expect(handle(s, "PATCH", "/users/u-99/roles", { roles: [] }).status).toBe(404);
        const saved = handle(s, "PUT", "/api/smtp-config", { host: "smtp2.example.com", password: "no-se-guarda" }).body;
        expect(saved).toMatchObject({ host: "smtp2.example.com", passwordSet: true });
        expect(JSON.stringify(saved)).not.toContain("no-se-guarda");
        expect(handle(s, "POST", "/api/smtp-config/test", { to: "x@example.com" }).body).toMatchObject({ sent: true });
        expect(body(s, "/api/system/status")).toHaveProperty("services");
        expect(body(s, "/api/as2/certificate/info")).toMatchObject({ as2Id: "PLATAFORMA-DEMO" });
        expect(body(s, "/api/as2/certificate/tls")).toHaveProperty("pem");
        expect(handle(s, "POST", "/api/as2/partner-ping?partner=X", undefined).body).toMatchObject({ reachable: true });
        expect(body<unknown[]>(s, "/api/as2/partner-tls?partner=X")).toEqual([]);
        expect(handle(s, "POST", "/api/as2/send?partner=X&fileName=a.edi", "ISA").body).toMatchObject({ mdnReceived: true });
        expect(handle(s, "POST", "/api/as2/test-send?fileName=a.edi", "ISA").body).toMatchObject({ delivered: true });
        expect(body(s, "/api/as2/filewatcher/status")).toMatchObject({ enabled: true });
        expect(body(s, "/api/as2/filewatcher/stats/X")).toHaveProperty("Archive");
        expect(body(s, "/api/as2/filewatcher/folders/X/Outgoing")).toEqual([]);
        expect(body(s, "/api/alerts/rules")).toEqual([]);
        expect(body(s, "/api/alerts/notifications?page=0&size=20")).toMatchObject({ total: 0 });
        expect(body(s, "/api/documents/dashboard?from=2026-12-21&to=2026-12-21")).toHaveProperty("total");
        expect(handle(s, "POST", "/api/no-existe", {}).body).toMatchObject({ code: "NOT_IN_DEMO" });
    });
});

describe("instalacion en el navegador", () => {
    afterEach(() => vi.unstubAllGlobals());

    it("responde fetch sin red, resuelve descargas aqui y muestra el aviso", async () => {
        const original = globalThis.fetch;
        installDemo();
        try {
            expect(window.APP_CONFIG?.VITE_API_HOST).toBe(`${DEMO_ORIGIN}/api`);
            const me = await fetch(`${DEMO_ORIGIN}/users/me`, { credentials: "include" });
            expect(await me.json()).toMatchObject({ username: "demo" });
            const saved = await fetch(`${DEMO_ORIGIN}/api/smtp-config`, { method: "PUT", body: JSON.stringify({ host: "h.example.com" }) });
            expect(await saved.json()).toMatchObject({ host: "h.example.com" });
            const text = await fetch(new URL(`${DEMO_ORIGIN}/api/documents/x12/generate`), { method: "POST", body: "{}" });
            expect(await text.text()).toContain("ST*850");
            expect((await fetch(`${DEMO_ORIGIN}/auth/logout`, { method: "POST" })).status).toBe(204);
            expect((await fetch("https://otro.example.com/x")).status).toBe(451);
            expect(document.querySelector(".demo-banner")?.textContent).toMatch(/datos ficticios|fictitious data/);

            const create = vi.fn(() => "blob:demo");
            const revoke = vi.fn();
            const prev = { c: URL.createObjectURL, r: URL.revokeObjectURL };
            URL.createObjectURL = create;
            URL.revokeObjectURL = revoke;
            const clicks = vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(() => {});
            const a = document.createElement("a");
            a.href = `${DEMO_ORIGIN}/api/audit-logs/export`;
            a.setAttribute("download", "bitacora.csv");
            document.body.append(a);
            const event = new MouseEvent("click", { bubbles: true, cancelable: true });
            a.dispatchEvent(event);
            expect(event.defaultPrevented).toBe(true);
            expect(create).toHaveBeenCalled();
            const other = document.createElement("a");
            other.href = "https://otro.example.com/";
            document.body.append(other);
            const plain = new MouseEvent("click", { bubbles: true, cancelable: true });
            clicks.mockRestore();
            other.addEventListener("click", (e) => e.preventDefault());
            other.dispatchEvent(plain);
            expect(create).toHaveBeenCalledTimes(1);
            URL.createObjectURL = prev.c;
            URL.revokeObjectURL = prev.r;
        } finally {
            globalThis.fetch = original;
            document.querySelector(".demo-banner")?.remove();
        }
    });
});
