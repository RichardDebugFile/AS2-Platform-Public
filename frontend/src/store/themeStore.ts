import { create } from "zustand";
import type { ThemeMode } from "../theme";

export const THEME_STORAGE_KEY = "as2.theme";

/** Modo guardado en el navegador o, si no hay, el que prefiere el sistema operativo. */
export function initialMode(): ThemeMode {
    try {
        const saved = globalThis.localStorage?.getItem(THEME_STORAGE_KEY);
        if (saved === "light" || saved === "dark") return saved;
    } catch {
        // Sin acceso al almacenamiento (modo privado o política del navegador): se usa la preferencia.
    }
    const prefersDark = typeof globalThis.matchMedia === "function"
        && globalThis.matchMedia("(prefers-color-scheme: dark)").matches;
    return prefersDark ? "dark" : "light";
}

function remember(mode: ThemeMode): void {
    try {
        globalThis.localStorage?.setItem(THEME_STORAGE_KEY, mode);
    } catch {
        // No se pudo guardar: el modo dura hasta recargar la página.
    }
}

interface ThemeState {
    mode: ThemeMode;
    setMode: (mode: ThemeMode) => void;
    toggle: () => void;
}

/** Modo claro u oscuro de la consola (HU-25, AS2-146). */
export const useThemeStore = create<ThemeState>()((set, get) => ({
    mode: initialMode(),
    setMode: (mode) => {
        remember(mode);
        set({ mode });
    },
    toggle: () => get().setMode(get().mode === "dark" ? "light" : "dark"),
}));
