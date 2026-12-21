import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi, type Mock } from "vitest";
import AppProviders from "../AppProviders";
import { prefersReducedMotion } from "../hooks/useReducedMotion";
import AuditPage from "../pages/audit/AuditPage";
import DocumentsPage from "../pages/documents/DocumentsPage";
import PartnersPage from "../pages/partners/PartnersPage";
import ServerProfilePage from "../pages/system/ServerProfilePage";
import AppRoutes from "../routes/AppRoutes";
import { SIDER_STORAGE_KEY } from "../routes/AppLayout";
import { startSession } from "../session/sessionSync";
import { useAuthStore, type AuthUser } from "../store/authStore";
import { usePartnersStore } from "../store/partnersStore";
import { buildTheme } from "../theme";
import { ADMIN, AUDITOR, json, resetAuth, stubFetch } from "./helpers";
import { stubMatchMedia } from "./media";

const OPERATOR: AuthUser = { username: "operador1", email: "operador1@example.com", roles: ["OPERATOR"] };
const EMPTY_PAGE = { content: [], number: 0, size: 20, totalElements: 0, totalPages: 0 };
const BASE = "https://as2.example.com/api";

let fetchMock: Mock;

function signIn(user: AuthUser) {
    const now = Date.now();
    startSession({
        sessionExpiresAt: now + 3_600_000,
        refreshExpiresAt: now + 900_000,
        idleTimeoutMs: 900_000,
        accessTtlMs: 300_000,
        sessionMaxMs: 3_600_000,
        issuedAt: now,
    });
    useAuthStore.setState({ isAuthenticated: true, user });
}

function renderAt(path: string) {
    return render(
        <MemoryRouter initialEntries={[path]}>
            <AppProviders>
                <AppRoutes />
            </AppProviders>
        </MemoryRouter>,
    );
}

function renderPage(node: React.ReactNode) {
    return render(
        <MemoryRouter>
            <AppProviders>{node}</AppProviders>
        </MemoryRouter>,
    );
}

beforeEach(() => {
    resetAuth();
    usePartnersStore.setState({ partners: [], showInactive: false, loading: false, error: null, catalog: null });
    fetchMock = stubFetch();
    fetchMock.mockImplementation(async (url: string) => {
        const path = String(url).replace(BASE, "");
        if (path === "/partners" || path === "/partners/inactive") return json(200, []);
        if (path === "/documents/stats") return json(200, { total: 0, byStatus: {}, byType: {}, byDirection: {}, lastDays: [] });
        return json(200, EMPTY_PAGE);
    });
});

afterEach(() => vi.unstubAllGlobals());

describe("barra lateral y menu", () => {
    it("se pliega a iconos con el nombre al pasar el cursor y lo recuerda", async () => {
        signIn(ADMIN);
        const view = renderAt("/audit");
        const nav = await screen.findByRole("navigation", { name: "Menú principal" });
        expect(within(nav).getByText("Operación")).toBeInTheDocument();
        expect(screen.getByText("Consola de operación")).toBeInTheDocument();

        fireEvent.click(screen.getByRole("button", { name: "Plegar el menú" }));

        expect(within(nav).queryByText("Operación")).not.toBeInTheDocument();
        expect(within(nav).getAllByRole("menuitem").every((i) => i.querySelector(".anticon"))).toBe(true);
        expect(screen.queryByText("Consola de operación")).not.toBeInTheDocument();
        expect(localStorage.getItem(SIDER_STORAGE_KEY)).toBe("collapsed");

        view.unmount();
        renderAt("/audit");
        expect(await screen.findByRole("button", { name: "Desplegar el menú" })).toHaveAttribute("aria-expanded", "false");
        fireEvent.click(screen.getByRole("button", { name: "Desplegar el menú" }));
        expect(localStorage.getItem(SIDER_STORAGE_KEY)).toBe("expanded");
    });

    it("en una pantalla angosta el menu se abre desde un boton y se cierra al navegar", async () => {
        stubMatchMedia(600);
        signIn(AUDITOR);
        renderAt("/audit");
        await screen.findByRole("heading", { level: 1, name: "Bitácora de auditoría" });
        expect(screen.queryByRole("navigation", { name: "Menú principal" })).not.toBeInTheDocument();
        expect(screen.queryByRole("button", { name: "Plegar el menú" })).not.toBeInTheDocument();

        const open = screen.getByRole("button", { name: "Abrir el menú" });
        fireEvent.click(open);
        const nav = await screen.findByRole("navigation", { name: "Menú principal" });
        expect(open).toHaveAttribute("aria-expanded", "true");

        fireEvent.click(within(nav).getByText("Socios comerciales"));
        expect(await screen.findByRole("heading", { level: 1, name: "Socios comerciales" })).toBeInTheDocument();
        await waitFor(() => expect(open).toHaveAttribute("aria-expanded", "false"));
    });

    it("en una pantalla mediana la barra queda plegada a iconos", async () => {
        stubMatchMedia(900);
        signIn(ADMIN);
        renderAt("/audit");
        const nav = await screen.findByRole("navigation", { name: "Menú principal" });
        expect(within(nav).queryByText("Operación")).not.toBeInTheDocument();
        expect(screen.queryByRole("button", { name: /Plegar el menú|Desplegar el menú/ })).not.toBeInTheDocument();
    });

    it("el idioma se cambia con el mismo control compacto que en el inicio de sesion", async () => {
        signIn(ADMIN);
        renderAt("/audit");
        await screen.findByRole("heading", { level: 1, name: "Bitácora de auditoría" });
        fireEvent.click(screen.getByText("EN"));
        expect(await screen.findByRole("heading", { level: 1, name: "Audit log" })).toBeInTheDocument();
    });
});

describe("movimiento", () => {
    it("las transiciones duran 200 ms o menos y se apagan con reducir movimiento", () => {
        const normal = buildTheme("light").token!;
        expect(normal.motion).toBe(true);
        for (const d of [normal.motionDurationFast, normal.motionDurationMid, normal.motionDurationSlow]) {
            expect(Number.parseFloat(String(d))).toBeLessThanOrEqual(0.2);
        }
        expect(buildTheme("dark", true).token!.motion).toBe(false);
    });

    it("las pruebas corren con reducir movimiento activo", () => {
        expect(prefersReducedMotion()).toBe(true);
    });
});

describe("carga y estados vacios", () => {
    it("mientras cargan los socios se ve el esqueleto, no 'no hay socios'", async () => {
        fetchMock.mockImplementation(() => new Promise(() => {}));
        useAuthStore.setState({ isAuthenticated: true, user: OPERATOR });
        renderPage(<PartnersPage />);
        expect(await screen.findByTestId("table-skeleton")).toBeInTheDocument();
        expect(screen.queryByText("No hay socios registrados")).not.toBeInTheDocument();
    });

    it("sin socios, quien puede editar recibe el boton para registrar el primero", async () => {
        useAuthStore.setState({ isAuthenticated: true, user: OPERATOR });
        renderPage(<PartnersPage />);
        const empty = await screen.findByTestId("empty-state");
        expect(within(empty).getByText("No hay socios registrados")).toBeInTheDocument();
        fireEvent.click(within(empty).getByRole("button", { name: /Nuevo socio/ }));
        expect(await screen.findByRole("dialog")).toBeInTheDocument();
    });

    it("un AUDITOR ve el vacio sin acciones y los dados de baja tienen su propio mensaje", async () => {
        useAuthStore.setState({ isAuthenticated: true, user: AUDITOR });
        renderPage(<PartnersPage />);
        const empty = await screen.findByTestId("empty-state");
        expect(within(empty).queryByRole("button")).not.toBeInTheDocument();

        fireEvent.click(screen.getByText("Dados de baja"));
        expect(await screen.findByText("No hay socios dados de baja")).toBeInTheDocument();
    });

    it("repositorio vacio: registrar el primer documento o, con filtros, quitarlos", async () => {
        useAuthStore.setState({ isAuthenticated: true, user: OPERATOR });
        renderPage(<DocumentsPage />);
        let empty = await screen.findByTestId("empty-state");
        expect(within(empty).getByText("Todavía no hay documentos en el repositorio.")).toBeInTheDocument();
        fireEvent.click(within(empty).getByRole("button", { name: /Registrar documento/ }));
        expect(await screen.findByRole("dialog")).toBeInTheDocument();
        fireEvent.keyDown(screen.getByRole("dialog"), { key: "Escape" });

        fireEvent.change(screen.getByPlaceholderText(/Message-ID/), { target: { value: "<nada@example.com>" } });
        fireEvent.click(screen.getByRole("button", { name: /Buscar/ }));
        empty = await screen.findByTestId("empty-state");
        await within(empty).findByText("No hay documentos para estos filtros");
        fireEvent.click(within(empty).getByRole("button", { name: "Limpiar" }));
        expect(await screen.findByText("Todavía no hay documentos en el repositorio.")).toBeInTheDocument();
        expect(screen.getByPlaceholderText(/Message-ID/)).toHaveValue("");
    });

    it("un AUDITOR con el repositorio vacio no recibe la accion de registrar", async () => {
        useAuthStore.setState({ isAuthenticated: true, user: AUDITOR });
        renderPage(<DocumentsPage />);
        const empty = await screen.findByTestId("empty-state");
        expect(within(empty).queryByRole("button")).not.toBeInTheDocument();
    });

    it("bitacora sin eventos ofrece limpiar los filtros", async () => {
        useAuthStore.setState({ isAuthenticated: true, user: AUDITOR });
        renderPage(<AuditPage />);
        const empty = await screen.findByTestId("empty-state");
        expect(within(empty).getByText("No hay eventos para estos filtros")).toBeInTheDocument();
        const before = fetchMock.mock.calls.length;
        fireEvent.click(within(empty).getByRole("button", { name: "Limpiar" }));
        await waitFor(() => expect(fetchMock.mock.calls.length).toBeGreaterThan(before));
    });

    it("el perfil del servidor muestra el esqueleto mientras carga", async () => {
        fetchMock.mockImplementation(() => new Promise(() => {}));
        useAuthStore.setState({ isAuthenticated: true, user: ADMIN });
        renderPage(<ServerProfilePage />);
        expect(await screen.findByTestId("profile-skeleton")).toBeInTheDocument();
    });
});
