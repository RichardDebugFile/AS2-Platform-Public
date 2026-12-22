import { createDemoState, handle, type DemoResponse } from "./demoApi";

/** Origen ficticio del API en la demostración: el dominio .invalid nunca resuelve (RFC 2606). */
export const DEMO_ORIGIN = "https://demo.invalid";

/** Ruta y consulta de una URL del API ficticio; null si apunta a cualquier otro origen. */
function demoPath(url: string): string | null {
    const parsed = new URL(url, DEMO_ORIGIN + "/");
    return parsed.origin === DEMO_ORIGIN ? parsed.pathname + parsed.search : null;
}

function toResponse(r: DemoResponse): Response {
    if (r.status === 204 || r.body === undefined) return new Response(null, { status: r.status === 200 ? 204 : r.status });
    const text = typeof r.body === "string" ? r.body : JSON.stringify(r.body);
    const type = typeof r.body === "string" ? "text/plain;charset=utf-8" : "application/json";
    return new Response(text, { status: r.status, headers: { "Content-Type": type } });
}

async function bodyOf(init: RequestInit | undefined): Promise<unknown> {
    const b = init?.body;
    if (typeof b !== "string") return undefined;
    try {
        return JSON.parse(b);
    } catch {
        return b;
    }
}

/**
 * Consola de demostración sin backend (HU-23, AS2-164): todas las peticiones de la consola se
 * responden en el navegador con datos ficticios. Ninguna sale a la red: fetch se reemplaza y los
 * enlaces de descarga del API se resuelven aquí mismo.
 */
export function installDemo(win: Window & typeof globalThis = window): void {
    const state = createDemoState();
    win.APP_CONFIG = { VITE_API_HOST: `${DEMO_ORIGIN}/api`, VITE_API_AUTH: DEMO_ORIGIN };
    // Cookie CSRF ya presente: la consola no pide el token al servidor.
    win.document.cookie = "XSRF-TOKEN=demo; path=/";

    win.fetch = async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = typeof input === "string" ? input : input instanceof URL ? input.href : input.url;
        const path = demoPath(url);
        if (path === null) {
            return new Response(JSON.stringify({ message: "La demostración no hace peticiones de red" }), { status: 451 });
        }
        const method = (init?.method ?? "GET").toUpperCase();
        return toResponse(handle(state, method, path, await bodyOf(init)));
    };

    // Descargas (reporte CSV, MDN, archivos de carpetas): se generan en el navegador.
    win.document.addEventListener(
        "click",
        (e) => {
            const a = (e.target as Element | null)?.closest?.("a[href]") as HTMLAnchorElement | null;
            const path = a ? demoPath(a.href) : null;
            if (!a || path === null) return;
            e.preventDefault();
            const r = handle(state, "GET", path, undefined);
            const text = typeof r.body === "string" ? r.body : JSON.stringify(r.body ?? "");
            const link = win.document.createElement("a");
            link.href = URL.createObjectURL(new Blob([text], { type: "text/plain" }));
            link.download = a.getAttribute("download") || "demo.txt";
            link.click();
            URL.revokeObjectURL(link.href);
        },
        true,
    );

    const banner = win.document.createElement("div");
    banner.className = "demo-banner";
    banner.setAttribute("role", "note");
    banner.textContent = win.navigator.language?.startsWith("en")
        ? "Demo with fictitious data: sign in with any user and password. Changes are lost on reload."
        : "Demostración con datos ficticios: entre con cualquier usuario y contraseña. Los cambios se pierden al recargar.";
    win.document.body.prepend(banner);
}
