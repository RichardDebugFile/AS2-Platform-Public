import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi, type Mock } from "vitest";
import AppProviders from "../AppProviders";
import NotificationsPage from "../pages/alerts/NotificationsPage";
import type { AlertNotification } from "../service/alertsApi";
import { useAuthStore } from "../store/authStore";
import { ADMIN, json, resetAuth, stubFetch } from "./helpers";

const BASE = "https://as2.example.com/api";

const failed: AlertNotification = {
    id: "n1",
    ruleId: "r-cert",
    ruleName: "Caducidad de certificados",
    kind: "CERT",
    severity: "CRITICAL",
    title: "URGENTE: el certificado de firma de Socio Demo caduca en 6 dias",
    payload: JSON.stringify({ Certificado: "CN=socio.example.com", Caduca: "24/12/2026" }),
    status: "FAILED",
    createdAt: "2026-12-18T13:00:00Z",
    sentAt: null,
    attempts: 1,
    lastError: "La regla no tiene suscriptores",
    acknowledgedBy: null,
    acknowledgedAt: null,
    ackNote: null,
    resolvedAt: null,
};

const sent: AlertNotification = {
    ...failed,
    id: "n2",
    ruleId: "r-api",
    ruleName: "Errores del API",
    kind: "API",
    severity: "HIGH",
    title: "500 en POST /api/documents",
    payload: "texto sin formato",
    status: "SENT",
    sentAt: "2026-12-18T13:00:05Z",
    lastError: null,
    resolvedAt: "2026-12-18T14:00:00Z",
};

let fetchMock: Mock;

const calls = () =>
    fetchMock.mock.calls.map((c) => ({
        url: String(c[0]).replace(BASE, ""),
        method: (c[1]?.method as string | undefined) ?? "GET",
        body: c[1]?.body as string | undefined,
    }));

beforeEach(() => {
    resetAuth();
    fetchMock = stubFetch();
    fetchMock.mockImplementation(async (url: string, init?: RequestInit) => {
        const path = String(url).replace(BASE, "");
        const method = init?.method ?? "GET";
        if (path.startsWith("/alerts/notifications?")) {
            const items = path.includes("status=FAILED") ? [failed] : [failed, sent];
            return json(200, { items, total: items.length, page: 0, size: 20 });
        }
        if (path === "/alerts/notifications/n1/attempts") {
            return json(200, [{ attemptedAt: "2026-12-18T13:00:05Z", recipients: 0, success: false, error: "La regla no tiene suscriptores" }]);
        }
        if (path === "/alerts/notifications/n2/attempts") {
            return json(200, [{ attemptedAt: "2026-12-18T13:00:05Z", recipients: 2, success: true, error: null }]);
        }
        if (path === "/alerts/notifications/n1/acknowledge" && method === "POST") {
            return json(200, { ...failed, status: "ACKNOWLEDGED", acknowledgedBy: "admin", acknowledgedAt: "2026-12-18T15:00:00Z", ackNote: "Renovando" });
        }
        if (path === "/alerts/notifications/n1/retry") return json(200, { ...failed, status: "PENDING", lastError: null });
        return json(404);
    });
    useAuthStore.setState({ isAuthenticated: true, user: ADMIN });
});

afterEach(() => vi.unstubAllGlobals());

function renderPage() {
    render(
        <MemoryRouter>
            <AppProviders>
                <NotificationsPage />
            </AppProviders>
        </MemoryRouter>,
    );
}

describe("avisos de alerta", () => {
    it("lista los avisos con su severidad y estado de envio", async () => {
        renderPage();

        expect(await screen.findByText(failed.title)).toBeInTheDocument();
        expect(screen.getByText("Crítica")).toBeInTheDocument();
        expect(screen.getByText("Fallido")).toBeInTheDocument();
        expect(screen.getByText("Enviado")).toBeInTheDocument();
        expect(screen.getByText("Ya no se cumple la condición")).toBeInTheDocument();
        expect(screen.getAllByRole("button", { name: /Reintentar/ })).toHaveLength(1);
        expect(calls()[0].url).toBe("/alerts/notifications?page=0&size=20");
    });

    it("filtra por estado", async () => {
        renderPage();
        await screen.findByText(sent.title);

        fireEvent.mouseDown(screen.getByRole("combobox", { name: "Filtrar por estado" }));
        fireEvent.click(await screen.findByTitle("Fallido"));

        await waitFor(() => expect(screen.queryByText(sent.title)).not.toBeInTheDocument());
        expect(calls().some((c) => c.url === "/alerts/notifications?page=0&size=20&status=FAILED")).toBe(true);
    });

    it("reconoce un aviso con una nota", async () => {
        renderPage();
        await screen.findByText(failed.title);

        fireEvent.click(screen.getAllByRole("button", { name: /Reconocer/ })[0]);
        const dialog = await screen.findByRole("dialog");
        fireEvent.change(within(dialog).getByLabelText("Nota"), { target: { value: "Renovando " } });
        fireEvent.click(within(dialog).getByRole("button", { name: /Reconocer/ }));

        expect(await screen.findByText("Aviso reconocido")).toBeInTheDocument();
        expect(screen.getByText("Reconocido")).toBeInTheDocument();
        const ack = calls().find((c) => c.url === "/alerts/notifications/n1/acknowledge")!;
        expect(JSON.parse(ack.body!)).toEqual({ note: "Renovando" });
    });

    it("reintenta un aviso fallido", async () => {
        renderPage();
        await screen.findByText(failed.title);

        fireEvent.click(screen.getByRole("button", { name: /Reintentar/ }));

        expect(await screen.findByText("El aviso se volverá a enviar")).toBeInTheDocument();
        expect(screen.getByText("Por enviar")).toBeInTheDocument();
    });

    it("muestra el detalle del evento y los envios", async () => {
        renderPage();
        fireEvent.click(await screen.findByText(failed.title));

        const drawer = await screen.findByRole("dialog");
        expect(within(drawer).getByText("CN=socio.example.com")).toBeInTheDocument();
        expect(within(drawer).getByText("Certificado")).toBeInTheDocument();
        expect(await within(drawer).findAllByText("La regla no tiene suscriptores")).not.toHaveLength(0);
    });

    it("un aviso enviado muestra a cuantos destinatarios llego", async () => {
        renderPage();
        fireEvent.click(await screen.findByText(sent.title));

        const drawer = await screen.findByRole("dialog");
        expect(within(drawer).getByText("texto sin formato")).toBeInTheDocument();
        expect(await within(drawer).findByText("Enviado a 2 destinatarios")).toBeInTheDocument();
    });

    it("si no puede cargar los avisos lo dice", async () => {
        fetchMock.mockImplementation(async () => json(503, { status: 503, code: "UNAVAILABLE", message: "Sin servicio" }));
        renderPage();
        expect(await screen.findByText("No se pudieron cargar los avisos: Sin servicio")).toBeInTheDocument();
    });
});
