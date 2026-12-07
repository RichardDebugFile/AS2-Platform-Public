import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi, type Mock } from "vitest";
import FolderTransmissions from "../pages/partners/FolderTransmissions";
import { json, resetAuth, stubFetch } from "./helpers";

let fetchMock: Mock;
const status = { enabled: true, partners: ["SOCIO-A"], pending: 1, lastPoll: null };
const entry = { name: "aviso-856.edi", bytes: 11, modifiedAt: "2026-11-29T21:00:00Z" };

beforeEach(() => {
    resetAuth();
    fetchMock = stubFetch().mockImplementation(async (url: string, init?: RequestInit) => {
        const path = new URL(url).pathname;
        if (path.endsWith("/status")) return json(200, status);
        if (path.includes("/stats/")) return json(200, { Outgoing: 2, Archive: 1, Error: 0 });
        if (path.endsWith("/Outgoing")) return json(200, [entry, { ...entry, name: ".processing-s07.edi" }]);
        if (path.endsWith("/Archive")) return json(200, [{ ...entry, name: "enviado.edi" }]);
        if (init?.method === "POST") return json(202);
        return json(503, { message: "La carpeta está caída" });
    });
});

afterEach(() => vi.unstubAllGlobals());

it("muestra archivos, contador por carpeta y reserva envíos en curso", async () => {
    render(<FolderTransmissions partner="SOCIO-A" canEdit />);
    expect(await screen.findByText("Envío automático activo")).toBeInTheDocument();
    expect(screen.getByText("Archivo reservado por el ciclo de envío")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Descargar" })).toHaveAttribute("href",
        "https://as2.example.com/api/as2/filewatcher/folders/SOCIO-A/Outgoing/download?fileName=aviso-856.edi");
    fireEvent.mouseDown(screen.getByRole("combobox", { name: "Carpeta de archivos" }));
    fireEvent.click(await screen.findByTitle("Archive (1)"));
    expect(await screen.findByText("enviado.edi")).toBeInTheDocument();
    expect(screen.queryByText("Archivo reservado por el ciclo de envío")).not.toBeInTheDocument();
});

it("permite al operador encolar el archivo sin modificar sus bytes", async () => {
    const { container } = render(<FolderTransmissions partner="SOCIO-A" canEdit />);
    await screen.findByRole("button", { name: "Subir para enviar" });
    const file = new File(["ISA*"], "salida.edi");
    fireEvent.change(container.querySelector('input[type="file"]')!, { target: { files: [file] } });
    await waitFor(() => expect(fetchMock.mock.calls.some(([url, init]) =>
        String(url).endsWith("/upload/SOCIO-A?fileName=salida.edi")
        && init.method === "POST" && init.headers["Content-Type"] === "application/octet-stream"
        && init.body.name === file.name)).toBe(true));
});

it("el auditor puede consultar y recibe el error de una carpeta no disponible", async () => {
    render(<FolderTransmissions partner="SOCIO-A" canEdit={false} />);
    await screen.findByText("Envío automático activo");
    expect(screen.queryByRole("button", { name: "Subir para enviar" })).not.toBeInTheDocument();
    fireEvent.mouseDown(screen.getByRole("combobox", { name: "Carpeta de archivos" }));
    fireEvent.click(await screen.findByTitle("Error (0)"));
    expect(await screen.findByText("La carpeta está caída")).toBeInTheDocument();
});
