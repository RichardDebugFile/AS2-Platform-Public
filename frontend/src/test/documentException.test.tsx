import { render, screen, waitFor, within } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi, type Mock } from "vitest";
import AppProviders from "../AppProviders";
import AuditPage from "../pages/audit/AuditPage";
import DocumentsPage from "../pages/documents/DocumentsPage";
import { useAuditStore } from "../store/auditStore";
import { useAuthStore, type AuthUser } from "../store/authStore";
import { usePartnersStore } from "../store/partnersStore";
import { AUDITOR, json, resetAuth, stubFetch } from "./helpers";

const OPERATOR: AuthUser = { username: "operador1", email: "operador1@example.com", roles: ["OPERATOR"] };
const BASE = "https://as2.example.com/api";

const failedDoc = {
    id: "22222222-2222-2222-2222-222222222222",
    partnerAs2Name: "SOCIO-A",
    direction: "OUTBOUND",
    typeCode: "810",
    version: "4010",
    as2From: "ID-EMPRESA",
    as2To: "ID-SOCIO",
    messageId: "<fallo@example.com>",
    isaControl: "000000124",
    gsControl: "457",
    stControl: "0790",
    mic: null,
    micAlgorithm: null,
    signingAlgorithm: null,
    encryptionAlgorithm: null,
    sizeBytes: 300,
    sha256: "b".repeat(64),
    status: "SEND_FAILED",
    validationDetail: null,
    attributes: null,
    fileName: "EDI_810.edi",
    partnerCopyStatus: "COPIED",
    createdBy: "operador1",
    createdAt: "2026-11-01T14:30:00Z",
    updatedAt: "2026-11-01T14:31:00Z",
};

const failureEvent = {
    id: "e1",
    occurredAt: "2026-11-01T14:31:00Z",
    eventType: "DOCUMENT_SEND_FAILED",
    status: "FAILURE",
    actor: "operador1",
    source: "as2-adapter",
    messageId: failedDoc.messageId,
    detail: "El socio respondió HTTP 503 en https://as2.socio.example/as2",
    changes: {},
};

let fetchMock: Mock;
let doc: Record<string, unknown> = failedDoc;
let events: unknown[] = [failureEvent];

const urls = () => fetchMock.mock.calls.map((c) => String(c[0]).replace(BASE, ""));

beforeEach(() => {
    resetAuth();
    doc = failedDoc;
    events = [failureEvent];
    usePartnersStore.setState({ partners: [] });
    useAuditStore.setState({ events: [], filters: {}, loading: false, error: null });
    fetchMock = stubFetch();
    fetchMock.mockImplementation(async (url: string) => {
        const path = String(url).replace(BASE, "");
        if (path.startsWith("/documents/search")) {
            return json(200, { content: [], number: 0, size: 20, totalElements: 0, totalPages: 0 });
        }
        if (path === "/documents/stats") return json(200, { total: 0, byStatus: {}, byType: {}, byDirection: {}, lastDays: [] });
        if (path === `/documents/${failedDoc.id}`) return json(200, doc);
        if (path === `/documents/${failedDoc.id}/payload`) return new Response("ISA*00~", { status: 200 });
        if (path === `/documents/${failedDoc.id}/storage-status`) {
            return json(200, { database: true, repositoryFile: true, fileName: "EDI_810.edi", partnerCopy: true, partnerCopyStatus: "COPIED" });
        }
        if (path.endsWith("/event-types")) return json(200, ["DOCUMENT_SEND_FAILED"]);
        if (path.startsWith("/audit-logs?")) {
            return json(200, { content: events, number: 0, size: 20, totalElements: events.length, totalPages: 1 });
        }
        return json(404);
    });
});

afterEach(() => vi.unstubAllGlobals());

function renderAt(node: React.ReactNode, path: string, user: AuthUser) {
    useAuthStore.setState({ isAuthenticated: true, user });
    render(
        <MemoryRouter initialEntries={[path]}>
            <AppProviders>{node}</AppProviders>
        </MemoryRouter>,
    );
}

describe("excepcion en el detalle de un documento (AS2-149, H09)", () => {
    it("?doc= abre el detalle y un documento fallido dice la causa, que hacer y enlaza la bitacora", async () => {
        renderAt(<DocumentsPage />, `/documents?doc=${failedDoc.id}`, OPERATOR);

        const card = await screen.findByTestId("document-exception");
        expect(within(card).getByText(/Envío fallido · No se pudo entregar el documento al socio/)).toBeInTheDocument();
        expect(await within(card).findByText("El socio respondió HTTP 503 en https://as2.socio.example/as2")).toBeInTheDocument();
        expect(within(card).getByText(/Socios → Prueba/)).toBeInTheDocument();
        expect(within(card).getByText("Ver sus eventos en la bitácora")).toHaveAttribute(
            "href",
            "/audit?messageId=%3Cfallo%40example.com%3E",
        );
        expect(urls()).toContain("/audit-logs?messageId=%3Cfallo%40example.com%3E&status=FAILURE&page=0&size=1");
    });

    it("sin evento en la bitacora usa el detalle de validacion o lo dice", async () => {
        doc = { ...failedDoc, status: "VALIDATION_FAILED", validationDetail: "Falta el segmento BIG" };
        events = [];
        renderAt(<DocumentsPage />, `/documents?doc=${failedDoc.id}`, OPERATOR);
        const card = await screen.findByTestId("document-exception");
        expect(await within(card).findByText("Falta el segmento BIG")).toBeInTheDocument();
        expect(within(card).getByText(/corrija el segmento señalado/)).toBeInTheDocument();
    });

    it("un documento correcto no muestra la excepcion", async () => {
        doc = { ...failedDoc, status: "MDN_RECEIVED" };
        renderAt(<DocumentsPage />, `/documents?doc=${failedDoc.id}`, OPERATOR);
        expect(await screen.findByText("Documento 810 · SOCIO-A")).toBeInTheDocument();
        expect(screen.queryByTestId("document-exception")).not.toBeInTheDocument();
        expect(urls().some((u) => u.startsWith("/audit-logs"))).toBe(false);
    });
});

describe("bitacora filtrada desde un documento", () => {
    it("?messageId= llena el filtro y consulta con el", async () => {
        renderAt(<AuditPage />, "/audit?messageId=%3Cfallo%40example.com%3E", AUDITOR);
        await waitFor(() => expect(urls().some((u) => u.includes("messageId=%3Cfallo%40example.com%3E&page=0"))).toBe(true));
        expect(screen.getByLabelText("Message-ID")).toHaveValue("<fallo@example.com>");
    });
});
