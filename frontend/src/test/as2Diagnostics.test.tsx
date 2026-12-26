import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import AppProviders from "../AppProviders";
import PartnerTestPanel from "../pages/partners/PartnerTestPanel";
import ServerProfilePage from "../pages/system/ServerProfilePage";
import type { Partner } from "../store/partnersStore";
import { json, resetAuth, stubFetch } from "./helpers";

const partner = { id: "partner-1", as2Name: "SOCIO A", folderState: "LOCAL" } as Partner;
const certificate = {
    subject: "CN=as2.example.com", issuer: "CN=Autoridad de prueba", fingerprintSha256: "0f".repeat(32),
    validFrom: "2026-01-01T00:00:00Z", validTo: "2027-01-01T00:00:00Z",
    pem: "-----BEGIN CERTIFICATE-----\nY2VydGlmaWNhdGU=\n-----END CERTIFICATE-----\n",
};
const response = {
    documentId: "doc-1", messageId: "<997@example.com>", status: "MDN_RECEIVED", mdnReceived: true,
    mdnDisposition: "automatic-action/MDN-sent-automatically; processed", reason: null,
};
const click = (name: string) => fireEvent.click(screen.getByRole("button", { name }));
const failed = (message: string) => json(502, { message });

beforeEach(resetAuth);
afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
});

it("muestra el alcance, confirma la huella antes de cargar SSL y muestra el MDN del 997", async () => {
    const fetch = stubFetch();
    fetch.mockResolvedValueOnce(json(200, { reachable: true, httpStatus: 405, elapsedMs: 12 }))
        .mockResolvedValueOnce(json(200, [certificate]))
        .mockResolvedValueOnce(json(201, { outcome: "CREATED" }))
        .mockResolvedValueOnce(json(200, []))
        .mockResolvedValueOnce(json(200, response));
    render(<AppProviders><PartnerTestPanel partner={partner} canEdit isAdmin={false} /></AppProviders>);

    click("Probar conexión");
    expect(await screen.findByText("Alcanzable (HTTP 405, 12 ms)")).toBeInTheDocument();
    click("Ver certificado TLS");
    expect(await screen.findByText(certificate.fingerprintSha256)).toBeInTheDocument();
    click("Cargar como SSL");
    expect(await screen.findByText(/Comprueba la huella/)).toBeInTheDocument();
    click("Aceptar");
    expect(await screen.findByText("Certificado SSL registrado")).toBeInTheDocument();
    click("Enviar 997 de prueba");
    expect(await screen.findByText(response.messageId)).toBeInTheDocument();

    expect(String(fetch.mock.calls[0][0])).toContain("/partner-ping?partner=SOCIO+A");
    expect(String(fetch.mock.calls[1][0])).toContain("/partner-tls?partner=SOCIO+A");
    expect(fetch.mock.calls[2][1].body.get("keyUsage")).toBe("SSL");
    expect(String(fetch.mock.calls[4][0])).toContain("confirmProduction=false");
});

it("exige confirmación al administrador de producción y muestra un MDN rechazado", async () => {
    const fetch = stubFetch().mockResolvedValueOnce(json(200, {
        ...response, status: "SEND_FAILED", mdnDisposition: null, reason: "OpenAS2 rechazó el envío",
    }));
    render(<AppProviders><PartnerTestPanel partner={{ ...partner, folderState: "PRODUCTION" }} canEdit isAdmin /></AppProviders>);
    click("Enviar 997 de prueba");
    expect(await screen.findByText("Enviar un 997 de prueba al socio en producción")).toBeInTheDocument();
    expect(fetch).not.toHaveBeenCalled();
    click("Aceptar");
    expect(await screen.findByText("OpenAS2 rechazó el envío")).toBeInTheDocument();
    expect(screen.getByText("SEND_FAILED")).toBeInTheDocument();
    expect(String(fetch.mock.calls[0][0])).toContain("confirmProduction=true");
});

it("mantiene deshabilitado el envío en producción para un operador y oculta la carga SSL al auditor", async () => {
    const fetch = stubFetch().mockResolvedValueOnce(json(200, [certificate]));
    const production = { ...partner, folderState: "PRODUCTION" } as Partner;
    const panel = (canEdit: boolean) => <AppProviders><PartnerTestPanel partner={production} canEdit={canEdit} isAdmin={false} /></AppProviders>;
    const { rerender } = render(panel(true));
    expect(screen.getByRole("button", { name: "Enviar 997 de prueba" })).toBeDisabled();
    rerender(panel(false));
    expect(screen.getByRole("button", { name: "Probar conexión" })).toBeDisabled();
    click("Ver certificado TLS");
    expect(await screen.findByText(certificate.subject)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Cargar como SSL" })).not.toBeInTheDocument();
    expect(fetch).toHaveBeenCalledTimes(1);
});

it("comunica un fallo DNS, un endpoint HTTP sin TLS y el error de envío", async () => {
    stubFetch().mockResolvedValueOnce(json(200, { reachable: false, problem: "DNS" }))
        .mockResolvedValueOnce(json(200, []))
        .mockResolvedValueOnce(failed("Envío no disponible"));
    render(<AppProviders><PartnerTestPanel partner={partner} canEdit isAdmin={false} /></AppProviders>);
    click("Probar conexión");
    expect(await screen.findByText(/No se pudo resolver/)).toBeInTheDocument();
    click("Ver certificado TLS");
    expect(await screen.findByText(/no presenta certificados TLS/)).toBeInTheDocument();
    click("Enviar 997 de prueba");
    expect(await screen.findByText("Envío no disponible")).toBeInTheDocument();
});

it("distingue los errores HTTP del diagnóstico y de la inspección del certificado", async () => {
    stubFetch().mockResolvedValueOnce(failed("Diagnóstico no disponible"))
        .mockResolvedValueOnce(failed("Inspección no disponible"))
        .mockResolvedValueOnce(json(200, [certificate]))
        .mockResolvedValueOnce(failed("Carga SSL rechazada"));
    render(<AppProviders><PartnerTestPanel partner={partner} canEdit isAdmin={false} /></AppProviders>);
    click("Probar conexión");
    expect(await screen.findByText("Diagnóstico no disponible")).toBeInTheDocument();
    click("Ver certificado TLS");
    expect(await screen.findByText("Inspección no disponible")).toBeInTheDocument();
    click("Ver certificado TLS");
    fireEvent.click(await screen.findByRole("button", { name: "Cargar como SSL" }));
    click("Aceptar");
    expect(await screen.findByText("Carga SSL rechazada")).toBeInTheDocument();
});

it("muestra la huella y descarga ambos certificados en .cer, .crt y .pem", async () => {
    const fetch = stubFetch().mockResolvedValueOnce(json(200, { as2Id: "PLATAFORMA", url: "https://as2.example.com/as2/receive", certificate }))
        .mockResolvedValueOnce(json(200, certificate));
    const objectUrl = vi.spyOn(URL, "createObjectURL").mockReturnValue("blob:certificado");
    const revoke = vi.spyOn(URL, "revokeObjectURL").mockImplementation(() => {});
    const names: string[] = [];
    vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(function (this: HTMLAnchorElement) { names.push(this.download); });
    render(<ServerProfilePage />);
    expect(await screen.findByText("PLATAFORMA")).toBeInTheDocument();
    expect(screen.getByText("Certificado AS2 público")).toBeInTheDocument();
    expect(screen.getByText("Certificado TLS público")).toBeInTheDocument();
    expect(screen.getAllByText(Array(32).fill("0F").join(":"))).toHaveLength(2);
    for (const label of [".cer (DER)", ".crt (PEM)", ".pem"]) {
        screen.getAllByText(label).forEach(link => fireEvent.click(link));
    }
    expect(names).toEqual(["as2-public.cer", "tls-public.cer", "as2-public.crt", "tls-public.crt", "as2-public.pem", "tls-public.pem"]);
    expect(objectUrl.mock.calls.map(([blob]) => (blob as Blob).type)).toEqual([
        "application/pkix-cert", "application/pkix-cert", "application/x-x509-ca-cert", "application/x-x509-ca-cert",
        "application/x-pem-file", "application/x-pem-file"]);
    expect(revoke).toHaveBeenCalledTimes(6);
    expect(fetch.mock.calls.map(([url]) => new URL(url).pathname)).toEqual(["/api/as2/certificate/info", "/api/as2/certificate/tls"]);
});

it("conserva el perfil público cuando TLS falla y presenta un aviso", async () => {
    stubFetch().mockResolvedValueOnce(json(200, { as2Id: "PLATAFORMA", url: "https://as2.example.com/as2/receive", certificate }))
        .mockResolvedValueOnce(failed("TLS público no disponible"));
    render(<ServerProfilePage />);
    const warning = await screen.findByRole("alert");
    expect(within(warning).getByText("TLS público no disponible")).toBeInTheDocument();
    expect(screen.getByText("Certificado AS2 público")).toBeInTheDocument();
    expect(screen.queryByText("Certificado TLS público")).not.toBeInTheDocument();
});

it("ignora las respuestas del perfil al desmontar la pantalla", async () => {
    const fetch = stubFetch();
    const responses: Array<(value: Response) => void> = [];
    fetch.mockImplementation(() => new Promise<Response>(resolve => responses.push(resolve)));
    const { unmount } = render(<ServerProfilePage />);
    await waitFor(() => expect(responses).toHaveLength(2));
    unmount();
    await act(async () => {
        responses.forEach(resolve => resolve(json(200, certificate)));
    });
});
