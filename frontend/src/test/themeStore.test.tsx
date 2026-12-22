import { fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import AppProviders from "../AppProviders";
import ThemeToggle from "../components/ThemeToggle";
import { initialMode, THEME_STORAGE_KEY, useThemeStore } from "../store/themeStore";

function mockPrefersDark(dark: boolean) {
    vi.stubGlobal("matchMedia", (query: string) => ({
        matches: dark && query.includes("dark"),
        media: query,
        addEventListener: vi.fn(),
        removeEventListener: vi.fn(),
        addListener: vi.fn(),
        removeListener: vi.fn(),
        onchange: null,
        dispatchEvent: vi.fn(),
    }));
}

describe("modo claro y oscuro (AS2-146)", () => {
    beforeEach(() => {
        localStorage.clear();
        useThemeStore.setState({ mode: "light" });
    });
    afterEach(() => {
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
    });

    it("usa el modo guardado antes que la preferencia del sistema", () => {
        mockPrefersDark(false);
        localStorage.setItem(THEME_STORAGE_KEY, "dark");
        expect(initialMode()).toBe("dark");
    });

    it("sin modo guardado sigue la preferencia del sistema", () => {
        mockPrefersDark(true);
        expect(initialMode()).toBe("dark");
        mockPrefersDark(false);
        expect(initialMode()).toBe("light");
    });

    it("ignora un valor guardado que no es un modo", () => {
        mockPrefersDark(false);
        localStorage.setItem(THEME_STORAGE_KEY, "sepia");
        expect(initialMode()).toBe("light");
    });

    it("si el almacenamiento falla, usa la preferencia y no rompe al cambiar", () => {
        mockPrefersDark(true);
        vi.spyOn(Storage.prototype, "getItem").mockImplementation(() => {
            throw new Error("bloqueado");
        });
        vi.spyOn(Storage.prototype, "setItem").mockImplementation(() => {
            throw new Error("bloqueado");
        });
        expect(initialMode()).toBe("dark");
        useThemeStore.getState().setMode("dark");
        expect(useThemeStore.getState().mode).toBe("dark");
    });

    it("el botón alterna el modo, lo recuerda y lo publica en <html>", () => {
        render(
            <AppProviders>
                <ThemeToggle />
            </AppProviders>,
        );
        const toDark = screen.getByRole("button", { name: "Cambiar a modo oscuro" });
        expect(toDark).toHaveAttribute("aria-pressed", "false");
        expect(document.documentElement.dataset.theme).toBe("light");

        fireEvent.click(toDark);

        const toLight = screen.getByRole("button", { name: "Cambiar a modo claro" });
        expect(toLight).toHaveAttribute("aria-pressed", "true");
        expect(localStorage.getItem(THEME_STORAGE_KEY)).toBe("dark");
        expect(document.documentElement.dataset.theme).toBe("dark");

        fireEvent.click(toLight);
        expect(useThemeStore.getState().mode).toBe("light");
        expect(document.documentElement.dataset.theme).toBe("light");
    });
});
