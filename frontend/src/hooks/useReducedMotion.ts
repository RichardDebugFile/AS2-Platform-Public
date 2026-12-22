import { useSyncExternalStore } from "react";

const QUERY = "(prefers-reduced-motion: reduce)";

function media(): MediaQueryList | null {
    return typeof globalThis.matchMedia === "function" ? globalThis.matchMedia(QUERY) : null;
}

function subscribe(onChange: () => void): () => void {
    const m = media();
    m?.addEventListener?.("change", onChange);
    return () => m?.removeEventListener?.("change", onChange);
}

/** Preferencia del sistema "reducir movimiento" (WCAG 2.3.3): con ella la consola no anima. */
export function prefersReducedMotion(): boolean {
    return media()?.matches ?? false;
}

export function useReducedMotion(): boolean {
    return useSyncExternalStore(subscribe, prefersReducedMotion, () => false);
}
