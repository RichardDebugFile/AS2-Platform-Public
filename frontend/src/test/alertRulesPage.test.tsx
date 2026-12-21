import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi, type Mock } from "vitest";
import AppProviders from "../AppProviders";
import AlertRulesPage from "../pages/alerts/AlertRulesPage";
import type { AlertRule } from "../service/alertsApi";
import { useAuthStore } from "../store/authStore";
import { ADMIN, AUDITOR, json, resetAuth, stubFetch } from "./helpers";

const BASE = "https://as2.example.com/api";

const apiRule: AlertRule = {
    id: "r-api",
    kind: "API",
    name: "Errores del API de documentos",
    severity: "HIGH",
    enabled: true,
    snoozedUntil: null,
    state: "ACTIVE",
    updatedAt: "2026-12-18T15:00:00Z",
    updatedBy: "admin",
    subscribers: 1,
    api: { pathPattern: "/api/documents/**", method: "POST", statusMin: 500, statusMax: 599, minLatencyMs: null },
    data: null,
    cert: null,
};

const dataRule: AlertRule = {
    ...apiRule,
    id: "r-data",
    kind: "DATA",
    name: "Documentos sin acuse",
    severity: "MEDIUM",
    subscribers: 0,
    api: null,
    data: {
        sql: "select id from document where status = 'MDN_PENDING'",
        cron: "*/15 * * * *",
        maxRows: 50,
        cooldownMinutes: 60,
        lastRunAt: "2026-12-18T15:15:00Z",
        lastCount: 3,
        lastNotifiedAt: "2026-12-18T15:15:00Z",
        lastError: null,
    },
};

const certRule: AlertRule = {
    ...apiRule,
    id: "r-cert",
    kind: "CERT",
    name: "Caducidad de certificados",
    subscribers: 2,
    api: null,
    cert: { thresholds: [30, 15, 7], lastRunAt: null, lastError: null },
};

let fetchMock: Mock;
let rules: AlertRule[];

const calls = () =>
    fetchMock.mock.calls.map((c) => ({
        url: String(c[0]).replace(BASE, ""),
        method: (c[1]?.method as string | undefined) ?? "GET",
        body: c[1]?.body as string | undefined,
    }));
const bodyOf = (url: string, method = "POST") => {
    const call = calls().find((c) => c.url === url && c.method === method);
    return call?.body ? JSON.parse(call.body) : undefined;
};

beforeEach(() => {
    resetAuth();
    rules = [apiRule, dataRule, certRule];
    fetchMock = stubFetch();
    fetchMock.mockImplementation(async (url: string, init?: RequestInit) => {
        const path = String(url).replace(BASE, "");
        const method = init?.method ?? "GET";
        const body = init?.body ? JSON.parse(String(init.body)) : undefined;
        if (path === "/alerts/rules" && method === "GET") return json(200, rules);
        if (path === "/alerts/rules/api") return json(201, { ...apiRule, id: "r-new", ...body, api: body.api, subscribers: 0 });
        if (path === "/alerts/rules/data/preview") {
            return json(200, { columns: ["id", "status"], rows: [{ id: "D-1", status: "MDN_PENDING" }], truncated: false });
        }
        if (path === "/alerts/rules/r-api/snooze" && method === "POST") {
            return json(200, { ...apiRule, state: "SNOOZED", snoozedUntil: "2026-12-18T17:00:00Z" });
        }
        if (path === "/alerts/rules/r-api/enabled") return json(200, { ...apiRule, enabled: body.enabled, state: "PAUSED" });
        if (path === "/alerts/rules/r-cert" && method === "PUT") return json(200, { ...certRule, cert: { ...certRule.cert, thresholds: body.thresholds } });
        if (path === "/alerts/rules/r-data/run-now") return json(200, { count: 4 });
        if (path === "/alerts/rules/r-data" && method === "DELETE") return json(204);
        if (path === "/alerts/rules/r-api/subscriptions" && method === "GET") {
            return json(200, [{ id: "s1", email: "ops@example.com", createdAt: "2026-12-18T15:00:00Z", createdBy: "admin" }]);
        }
        if (path === "/alerts/rules/r-api/subscriptions" && method === "POST") {
            return json(201, { id: "s2", email: body.email, createdAt: "2026-12-18T16:00:00Z", createdBy: "admin" });
        }
        if (path === "/alerts/rules/r-api/subscriptions/s1") return json(204);
        return json(404, { status: 404, code: "NOT_FOUND", message: "No existe" });
    });
    useAuthStore.setState({ isAuthenticated: true, user: ADMIN });
});

afterEach(() => vi.unstubAllGlobals());

function renderPage() {
    render(
        <MemoryRouter>
            <AppProviders>
                <AlertRulesPage />
            </AppProviders>
        </MemoryRouter>,
    );
}

describe("reglas de alerta", () => {
    it("muestra las reglas por tipo con su condicion, estado y destinatarios", async () => {
        renderPage();

        expect(await screen.findByText("Errores del API de documentos")).toBeInTheDocument();
        expect(screen.getByText("POST /api/documents/** · respuesta 500–599")).toBeInTheDocument();
        expect(screen.getByText("Activa")).toBeInTheDocument();
        expect(screen.getByRole("button", { name: /1 correo/ })).toBeInTheDocument();
        expect(screen.getByRole("tab", { name: "Consultas de datos (1)" })).toBeInTheDocument();

        fireEvent.click(screen.getByRole("tab", { name: "Consultas de datos (1)" }));
        expect(await screen.findByText("Documentos sin acuse")).toBeInTheDocument();
        expect(screen.getByText("Horario */15 * * * * · repite cada 60 min")).toBeInTheDocument();
        expect(screen.getByText("3 filas")).toBeInTheDocument();
    });

    it("crea una regla de API con la condicion indicada", async () => {
        renderPage();
        await screen.findByText("Errores del API de documentos");

        fireEvent.click(screen.getByRole("button", { name: /Nueva regla de API/ }));
        const dialog = await screen.findByRole("dialog");
        fireEvent.change(within(dialog).getByLabelText("Nombre"), { target: { value: "Login lento" } });
        fireEvent.change(within(dialog).getByLabelText("Ruta"), { target: { value: "/api/auth/**" } });
        fireEvent.change(within(dialog).getByLabelText("Tiempo mínimo (ms)"), { target: { value: "2000" } });
        fireEvent.click(within(dialog).getByRole("button", { name: "Guardar" }));

        await waitFor(() => expect(bodyOf("/alerts/rules/api")).toBeDefined());
        expect(bodyOf("/alerts/rules/api")).toEqual({
            name: "Login lento",
            severity: "HIGH",
            api: { pathPattern: "/api/auth/**", method: null, statusMin: 500, statusMax: 599, minLatencyMs: 2000 },
        });
        expect(await screen.findByText("Regla guardada")).toBeInTheDocument();
        expect(screen.getByText("Login lento")).toBeInTheDocument();
    });

    it("prueba la consulta de una regla de datos antes de guardarla", async () => {
        renderPage();
        await screen.findByText("Errores del API de documentos");
        fireEvent.click(screen.getByRole("tab", { name: "Consultas de datos (1)" }));
        fireEvent.click(screen.getByRole("button", { name: /Nueva regla de datos/ }));
        const dialog = await screen.findByRole("dialog");

        fireEvent.change(within(dialog).getByLabelText("Consulta SQL"), {
            target: { value: "select id, status from document" },
        });
        fireEvent.click(within(dialog).getByRole("button", { name: /Probar consulta/ }));

        expect(await within(dialog).findByText("La consulta devuelve 1 fila.")).toBeInTheDocument();
        expect(within(dialog).getByText("D-1")).toBeInTheDocument();
        expect(bodyOf("/alerts/rules/data/preview")).toEqual({ sql: "select id, status from document", maxRows: 20 });
    });

    it("silencia y pausa una regla", async () => {
        renderPage();
        await screen.findByText("Errores del API de documentos");

        fireEvent.mouseOver(screen.getAllByRole("button", { name: "Silenciar" })[0]);
        fireEvent.click(await screen.findByText("2 h"));
        expect(await screen.findByText(/Silenciada hasta/)).toBeInTheDocument();
        expect(bodyOf("/alerts/rules/r-api/snooze")).toEqual({ minutes: 120 });

        fireEvent.click(screen.getByRole("switch", { name: "Pausar Errores del API de documentos" }));
        expect(await screen.findByText("Pausada")).toBeInTheDocument();
        expect(bodyOf("/alerts/rules/r-api/enabled")).toEqual({ enabled: false });
    });

    it("cambia los umbrales de la vigilancia de certificados y no deja eliminarla", async () => {
        renderPage();
        await screen.findByText("Errores del API de documentos");
        fireEvent.click(screen.getByRole("tab", { name: "Certificados (1)" }));
        await screen.findByText("Avisa a 30 / 15 / 7 días");

        expect(screen.queryByRole("button", { name: "Eliminar Caducidad de certificados" })).not.toBeInTheDocument();
        fireEvent.click(screen.getByRole("button", { name: "Editar Caducidad de certificados" }));
        const dialog = await screen.findByRole("dialog");
        const thresholds = within(dialog).getByLabelText("Umbrales (días antes de caducar)");

        fireEvent.change(thresholds, { target: { value: "0, 400" } });
        fireEvent.click(within(dialog).getByRole("button", { name: "Guardar" }));
        expect(await within(dialog).findByText("Use números enteros entre 1 y 365.")).toBeInTheDocument();

        fireEvent.change(thresholds, { target: { value: "7, 60 30" } });
        fireEvent.click(within(dialog).getByRole("button", { name: "Guardar" }));
        await waitFor(() => expect(bodyOf("/alerts/rules/r-cert", "PUT")).toBeDefined());
        expect(bodyOf("/alerts/rules/r-cert", "PUT")).toEqual({
            name: "Caducidad de certificados",
            severity: "HIGH",
            thresholds: [60, 30, 7],
        });
        expect(await screen.findByText("Avisa a 60 / 30 / 7 días")).toBeInTheDocument();
    });

    it("ejecuta ahora y elimina una regla de datos", async () => {
        renderPage();
        await screen.findByText("Errores del API de documentos");
        fireEvent.click(screen.getByRole("tab", { name: "Consultas de datos (1)" }));
        await screen.findByText("Documentos sin acuse");

        fireEvent.click(screen.getByRole("button", { name: "Ejecutar ahora Documentos sin acuse" }));
        expect(await screen.findByText("Regla ejecutada")).toBeInTheDocument();

        rules = [apiRule, certRule];
        fireEvent.click(screen.getByRole("button", { name: "Eliminar Documentos sin acuse" }));
        fireEvent.click(await screen.findByRole("button", { name: "Eliminar" }));
        await waitFor(() => expect(screen.queryByText("Documentos sin acuse")).not.toBeInTheDocument());
        expect(calls().some((c) => c.url === "/alerts/rules/r-data" && c.method === "DELETE")).toBe(true);
    });

    it("administra los destinatarios de una regla", async () => {
        renderPage();
        await screen.findByText("Errores del API de documentos");

        fireEvent.click(screen.getByRole("button", { name: /1 correo/ }));
        expect(await screen.findByText("ops@example.com")).toBeInTheDocument();

        const add = screen.getByRole("button", { name: "Agregar" });
        fireEvent.change(screen.getByLabelText("Correo electrónico"), { target: { value: "no-es-correo" } });
        expect(add).toBeDisabled();
        fireEvent.change(screen.getByLabelText("Correo electrónico"), { target: { value: "noc@example.com" } });
        fireEvent.click(add);
        expect(await screen.findByText("noc@example.com")).toBeInTheDocument();
        expect(bodyOf("/alerts/rules/r-api/subscriptions")).toEqual({ email: "noc@example.com" });

        fireEvent.click(screen.getByRole("button", { name: "Quitar ops@example.com" }));
        await waitFor(() => expect(screen.queryByText("ops@example.com")).not.toBeInTheDocument());
        expect(screen.getByRole("button", { name: /1 correo/ })).toBeInTheDocument();
    });

    it("quien no es ADMIN consulta las reglas sin poder cambiarlas", async () => {
        useAuthStore.setState({ isAuthenticated: true, user: AUDITOR });
        renderPage();
        await screen.findByText("Errores del API de documentos");

        expect(screen.queryByRole("button", { name: /Nueva regla/ })).not.toBeInTheDocument();
        expect(screen.queryByRole("switch")).not.toBeInTheDocument();
        expect(screen.queryByRole("button", { name: /Editar/ })).not.toBeInTheDocument();

        fireEvent.click(screen.getByRole("button", { name: /1 correo/ }));
        expect(await screen.findByText("ops@example.com")).toBeInTheDocument();
        expect(screen.queryByRole("button", { name: "Agregar" })).not.toBeInTheDocument();
    });

    it("si no puede cargar las reglas lo dice", async () => {
        fetchMock.mockImplementation(async () => json(503, { status: 503, code: "UNAVAILABLE", message: "Servicio de alertas no disponible" }));
        renderPage();
        expect(await screen.findByText("No se pudieron cargar las reglas: Servicio de alertas no disponible")).toBeInTheDocument();
    });
});
