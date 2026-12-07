import { render, screen } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import DocumentMdnPanel from "../pages/documents/DocumentMdnPanel";
import { json, resetAuth, stubFetch } from "./helpers";

const receipt = {
    documentId: "mdn-id", direction: "OUTBOUND", deliveryMode: "SYNC",
    disposition: "automatic-action/MDN-sent-automatically; processed", receivedMic: "QUJD",
    expectedMic: "QUJD", micMatches: true, signatureValid: true, deliverySucceeded: null,
    receivedAt: "2026-11-29T02:00:00Z",
};

beforeEach(resetAuth);
afterEach(() => vi.unstubAllGlobals());

it("muestra cómo se verificó el MDN recibido y ofrece descargar el archivo", async () => {
    stubFetch().mockResolvedValueOnce(json(200, receipt));
    render(<DocumentMdnPanel id="mdn-id" />);
    expect(await screen.findByText("MDN recibido")).toBeInTheDocument();
    expect(screen.getAllByText("QUJD")).toHaveLength(2);
    expect(screen.getByText("SYNC")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Descargar MDN" }))
        .toHaveAttribute("href", "https://as2.example.com/api/documents/mdn-id/mdn/content");
});

it("distingue un MDN asíncrono emitido con error y muestra su entrega", async () => {
    stubFetch().mockResolvedValueOnce(json(200, {
        ...receipt, direction: "INBOUND", deliveryMode: "ASYNC", micMatches: null,
        signatureValid: false, deliverySucceeded: false, expectedMic: null, receivedMic: null,
        disposition: "automatic-action/MDN-sent-automatically; processed/error: decryption-failed",
    }));
    render(<DocumentMdnPanel id="mdn-id" />);
    expect(await screen.findByText("MDN emitido")).toBeInTheDocument();
    expect(screen.getByText("ASYNC")).toBeInTheDocument();
    // La disposición técnica queda en el tooltip; a la vista, el resultado en palabras del operador.
    expect(screen.getByText("Rechazado o con error").closest(".status-indicator")).toHaveClass("status-error");
    expect(screen.queryByText(/decryption-failed/)).not.toBeInTheDocument();
    expect(screen.getAllByText("No")).toHaveLength(2);
});

it("presenta como aceptado el acuse emitido con disposición procesada", async () => {
    stubFetch().mockResolvedValueOnce(json(200, { ...receipt, direction: "INBOUND", disposition: "processed" }));
    render(<DocumentMdnPanel id="mdn-id" />);
    expect((await screen.findByText("Procesado por el socio")).closest(".status-indicator")).toHaveClass("status-ok");
});

it.each([
    [404, "Este documento aún no tiene un MDN registrado."],
    [503, "Repositorio no disponible"],
])("informa cuando no se puede consultar el acuse (%s)", async (status, message) => {
    stubFetch().mockResolvedValueOnce(json(status, { message }));
    render(<DocumentMdnPanel id="mdn-id" />);
    expect(await screen.findByRole("alert")).toHaveTextContent(message);
});
