import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import dayjs from "dayjs";
import { MemoryRouter } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi, type Mock } from "vitest";
import AppProviders from "../AppProviders";
import HomePage, { DEFAULT_DAYS } from "../pages/HomePage";
import { dashboardParams } from "../service/dashboardApi";
import { useAuthStore } from "../store/authStore";
import { useSystemStatusStore } from "../store/systemStatusStore";
import { AUDITOR, json, resetAuth, stubFetch } from "./helpers";

const dashboard = {
    from: "2026-11-04",
    to: "2026-11-10",
    total: 12,
    ok: 8,
    failed: 2,
    inProgress: 1,
    duplicates: 1,
    successRate: 80.0,
    byStatus: { DELIVERED: 8, SEND_FAILED: 2, MDN_PENDING: 1, DUPLICATE: 1 },
    byDirection: { INBOUND: 5, OUTBOUND: 7 },
    byPartner: [
        { partner: "SOCIO-A", inbound: 3, outbound: 6, ok: 7, failed: 1, total: 9 },
        { partner: "SOCIO-B", inbound: 2, outbound: 1, ok: 1, failed: 1, total: 3 },
    ],
    byDay: [
        { day: "2026-11-09", ok: 3, failed: 1, other: 0, total: 4 },
        { day: "2026-11-10", ok: 5, failed: 1, other: 2, total: 8 },
    ],
};

const empty = {
    ...dashboard,
    total: 0,
    ok: 0,
    failed: 0,
    inProgress: 0,
    duplicates: 0,
    successRate: null,
    byStatus: {},
    byDirection: {},
    byPartner: [],
    byDay: [],
};

const status = {
    checkedAt: "2026-11-10T15:00:00Z",
    services: [
        { service: "gateway", status: "UP", latencyMs: 0 },
        { service: "partners-service", status: "UP", latencyMs: 12 },
        { service: "documents-service", status: "UNREACHABLE", latencyMs: null },
    ],
};

let fetchMock: Mock;
let dashboardBody: unknown = dashboard;
let directory: Record<string, unknown> = {};
let unavailable: string[] = [];
const paths = () => fetchMock.mock.calls.map((c) => String(c[0]).replace("https://as2.example.com/api", ""));

beforeEach(() => {
    resetAuth();
    dashboardBody = dashboard;
    directory = { partners: ["SOCIO-A", "SOCIO-B"], expiring: [] };
    unavailable = [];
    useSystemStatusStore.setState({ data: null, error: null, loading: false, checkedAt: 0 });
    fetchMock = stubFetch();
    fetchMock.mockImplementation(async (url: string) => {
        const path = String(url).replace("https://as2.example.com/api", "");
        if (path.startsWith("/dashboard?")) return json(200, { documents: dashboardBody, directory, unavailable });
        if (path === "/system/status") return json(200, status);
        if (path.startsWith("/partners")) {
            return json(200, [
                { id: "p1", as2Name: "SOCIO-B", partnerName: "Socio B", active: true },
                { id: "p2", as2Name: "SOCIO-A", partnerName: "Socio A", active: true },
            ]);
        }
        return json(404);
    });
});

afterEach(() => vi.unstubAllGlobals());

function renderHome() {
    useAuthStore.setState({ isAuthenticated: true, user: AUDITOR });
    render(
        <MemoryRouter>
            <AppProviders>
                <HomePage />
            </AppProviders>
        </MemoryRouter>,
    );
}

describe("inicio: requiere atencion y variacion (AS2-149)", () => {
    it("los documentos con error van primero y cada uno abre su detalle", async () => {
        dashboardBody = {
            ...dashboard,
            recentErrors: [
                { id: "d-1", partner: "SOCIO-A", type: "850", status: "SEND_FAILED", createdAt: "2026-11-10T14:00:00Z" },
                { id: "d-2", partner: "SOCIO-B", type: "810", status: "MDN_FAILED", createdAt: "2026-11-10T13:00:00Z" },
            ],
        };
        directory = {
            partners: ["SOCIO-A"],
            expiring: [{ partner: "SOCIO-A", usage: "SIGNING", validTo: "2026-11-20", daysRemaining: 10 }],
        };
        renderHome();

        const strip = (await screen.findByText("Requiere atención (3)")).closest(".attention-strip") as HTMLElement;
        const link = within(strip).getByText(/SOCIO-A · 850/).closest("a")!;
        expect(link).toHaveAttribute("href", "/documents?doc=d-1");
        expect(within(strip).getByText("Envío fallido")).toBeInTheDocument();
        expect(within(strip).getByText("Por caducar")).toBeInTheDocument();
        expect(within(strip).getByText(/quedan 10 días/)).toBeInTheDocument();
        expect(screen.queryByText("Errores recientes")).not.toBeInTheDocument();
    });

    it("sin pendientes lo dice en la franja", async () => {
        renderHome();
        expect(await screen.findByText("Nada requiere atención en el rango elegido.")).toBeInTheDocument();
    });

    it("con mas errores que los listados enlaza a Documentos", async () => {
        dashboardBody = {
            ...dashboard,
            failed: 9,
            recentErrors: [{ id: "d-1", partner: "SOCIO-A", type: "850", status: "SEND_FAILED", createdAt: "2026-11-10T14:00:00Z" }],
        };
        renderHome();
        expect(await screen.findByText("Ver los 9 documentos con error en Documentos")).toHaveAttribute("href", "/documents");
    });

    it("cada cifra se compara con el periodo anterior de igual duracion", async () => {
        fetchMock.mockImplementation(async (url: string) => {
            const path = String(url).replace("https://as2.example.com/api", "");
            const from = dayjs().subtract(DEFAULT_DAYS - 1, "day").format("YYYY-MM-DD");
            if (path.startsWith(`/dashboard?from=${from}`)) return json(200, { documents: dashboard, directory, unavailable });
            if (path.startsWith("/dashboard?")) {
                return json(200, { documents: { ...dashboard, total: 10, ok: 8, failed: 0, successRate: 77.5 }, directory, unavailable });
            }
            if (path === "/system/status") return json(200, status);
            return json(404);
        });
        renderHome();

        // Documentos 12 frente a 10 y con error 2 frente a 0.
        expect(await screen.findAllByText("+2 frente al periodo anterior")).toHaveLength(2);
        expect(screen.getByText("Igual que en el periodo anterior")).toBeInTheDocument();
        expect(screen.getByText("+2,5 puntos frente al periodo anterior")).toBeInTheDocument();
        const prevFrom = dayjs().subtract(2 * DEFAULT_DAYS - 1, "day").format("YYYY-MM-DD");
        const prevTo = dayjs().subtract(DEFAULT_DAYS, "day").format("YYYY-MM-DD");
        expect(paths()).toContain(`/dashboard?from=${prevFrom}&to=${prevTo}`);
    });
});

describe("inicio (tablero)", () => {
    it("los filtros vacios no viajan", () => {
        expect(dashboardParams({ from: "2026-11-01", to: "2026-11-07", partner: " ", direction: undefined })).toBe(
            "from=2026-11-01&to=2026-11-07",
        );
    });

    it("pide los últimos 30 días al abrirse", async () => {
        renderHome();
        const to = dayjs().format("YYYY-MM-DD");
        const from = dayjs().subtract(DEFAULT_DAYS - 1, "day").format("YYYY-MM-DD");
        await waitFor(() => expect(paths()).toContain(`/dashboard?from=${from}&to=${to}`));
    });

    it("muestra las cifras, el resultado y el trafico por socio", async () => {
        renderHome();

        expect(await screen.findByText("SOCIO-B")).toBeInTheDocument();
        expect(screen.getByText("Tasa de éxito")).toBeInTheDocument();
        expect(screen.getByText("En curso: 1 · Repetidos: 1")).toBeInTheDocument();
        // Socios en el orden del servidor (de mas a menos documentos).
        const rows = screen.getAllByRole("row").map((r) => r.textContent ?? "");
        expect(rows.findIndex((r) => r.includes("SOCIO-A"))).toBeLessThan(rows.findIndex((r) => r.includes("SOCIO-B")));
        // Barra de resultados: un segmento por resultado presente, con su leyenda.
        expect(screen.getByTestId("outcome-OK")).toBeInTheDocument();
        expect(screen.getByTestId("outcome-FAILED")).toBeInTheDocument();
        expect(screen.getByText("66,7 %")).toBeInTheDocument();
    });

    it("sin documentos lo dice y no inventa una tasa de exito", async () => {
        dashboardBody = empty;
        renderHome();

        expect(await screen.findByText("Ningún documento con resultado final")).toBeInTheDocument();
        expect(screen.getAllByText("No hay documentos en el rango elegido.").length).toBeGreaterThan(0);
        expect(screen.getByText(/Recibidos 0 · Enviados 0/)).toBeInTheDocument();
        expect(screen.queryByTestId("outcome-OK")).not.toBeInTheDocument();
    });

    it("filtra por direccion", async () => {
        renderHome();
        await screen.findByText("SOCIO-B");

        fireEvent.mouseDown(screen.getByRole("combobox", { name: "Dirección" }));
        fireEvent.click(await screen.findByTitle("Saliente"));

        await waitFor(() => expect(paths().some((p) => p.includes("direction=OUTBOUND"))).toBe(true));
    });

    it("informa si el tablero no carga", async () => {
        fetchMock.mockImplementation(async (url: string) => {
            const path = String(url).replace("https://as2.example.com/api", "");
            if (path.startsWith("/dashboard?")) return json(400, { message: "El rango no puede superar 366 dias" });
            if (path === "/system/status") return json(200, status);
            return json(200, []);
        });
        renderHome();

        expect(await screen.findByText("No se pudo cargar el tablero: El rango no puede superar 366 dias")).toBeInTheDocument();
    });

    it("muestra la salud de cada servicio", async () => {
        renderHome();

        const docs = await screen.findByTestId("service-documents-service");
        expect(within(docs).getByText("Sin respuesta")).toBeInTheDocument();
        const partners = screen.getByTestId("service-partners-service");
        expect(within(partners).getByText("En línea")).toBeInTheDocument();
        expect(within(partners).getByText("12 ms")).toBeInTheDocument();
    });

    it("mantiene las cifras cuando falla el directorio y avisa del dato parcial", async () => {
        directory = {};
        unavailable = ["partners"];
        renderHome();
        expect(await screen.findByText(/Datos parciales.*Socios y certificados/)).toBeInTheDocument();
        expect(screen.getByText("En curso: 1 · Repetidos: 1")).toBeInTheDocument();
    });

    it("muestra el certificado por caducar y prepara el CSV con el socio seleccionado", async () => {
        directory.expiring = [{ partner: "SOCIO-A", usage: "SIGNATURE", daysRemaining: 20 }];
        renderHome();
        expect(await screen.findByText("SOCIO-A · Firma · quedan 20 días")).toBeInTheDocument();
        fireEvent.mouseDown(screen.getByRole("combobox", { name: "Socio" }));
        fireEvent.click(await screen.findByTitle("SOCIO-A"));
        const download = screen.getByRole("link", { name: "Descargar CSV" });
        expect(download.getAttribute("href")).toMatch(/\/documents\/report\.csv\?from=.+&to=.+&partner=SOCIO-A$/);
    });

    it("si la consulta falla muestra 'no se pudo consultar', no 'no hay datos' (AS2-147)", async () => {
        fetchMock.mockImplementation(async (url: string) => {
            const path = String(url).replace("https://as2.example.com/api", "");
            if (path.startsWith("/dashboard?")) return json(503, { message: "Servicio no disponible" });
            if (path === "/system/status") return json(200, status);
            return json(404);
        });
        renderHome();

        expect(await screen.findByText(/Servicio no disponible/)).toBeInTheDocument();
        expect(screen.getAllByText("No se pudo consultar").length).toBeGreaterThanOrEqual(4);
        expect(screen.queryByText("No hay documentos en el rango elegido.")).not.toBeInTheDocument();
        expect(screen.queryByText("No hay certificados próximos a caducar")).not.toBeInTheDocument();
        expect(screen.queryByText(/En curso: 0/)).not.toBeInTheDocument();

        // Cada carga pide el rango y el periodo anterior: reintentar suma otras dos consultas.
        const before = paths().filter((p) => p.startsWith("/dashboard?")).length;
        fireEvent.click(screen.getAllByRole("button", { name: /Reintentar/ })[0]);
        await waitFor(() => expect(paths().filter((p) => p.startsWith("/dashboard?")).length).toBe(before + 2));
    });

    it("el reporte nombra cada tipo de documento", async () => {
        dashboardBody = { ...dashboard, byType: { "850": 3, "999": 1 } };
        renderHome();
        expect(await screen.findByText("850 · Orden de compra · 3")).toBeInTheDocument();
        expect(screen.getByText("999 · 1")).toBeInTheDocument();
    });
});
