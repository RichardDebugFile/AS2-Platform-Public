import "@testing-library/jest-dom/vitest";
import { cleanup } from "@testing-library/react";
import { afterEach, beforeEach } from "vitest";
import i18n from "./i18n";
import { stubMatchMedia } from "./test/media";

// jsdom no implementa matchMedia ni ResizeObserver, que usa Ant Design (ver test/media.ts).
stubMatchMedia();
if (!("ResizeObserver" in window)) {
    class ResizeObserverStub {
        observe() {}
        unobserve() {}
        disconnect() {}
    }
    (window as unknown as { ResizeObserver: typeof ResizeObserverStub }).ResizeObserver = ResizeObserverStub;
}

beforeEach(async () => {
    stubMatchMedia();
    await i18n.changeLanguage("es");
});

afterEach(() => {
    cleanup();
});
