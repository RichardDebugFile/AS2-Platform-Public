import { App as AntApp, ConfigProvider } from "antd";
// Rutas ESM: las de "antd/locale/*" son CommonJS y Vite las entrega envueltas en { default }, con lo
// que ConfigProvider no reconoce el idioma y los componentes quedan en ingles.
import enUS from "antd/es/locale/en_US";
import esES from "antd/es/locale/es_ES";
import { useEffect, useMemo, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { useReducedMotion } from "./hooks/useReducedMotion";
import { useThemeStore } from "./store/themeStore";
import { buildTheme } from "./theme";

/**
 * Idioma de Ant Design acorde al idioma activo y tema del sistema de diseño (theme.ts) en el modo
 * elegido, sin animaciones si el sistema pide reducir el movimiento. El modo también se publica en <html data-theme> para las variables CSS de index.css.
 */
export default function AppProviders({ children }: Readonly<{ children: ReactNode }>) {
    const { i18n } = useTranslation();
    const mode = useThemeStore((s) => s.mode);
    const locale = i18n.language?.startsWith("en") ? enUS : esES;
    const reducedMotion = useReducedMotion();
    const theme = useMemo(() => buildTheme(mode, reducedMotion), [mode, reducedMotion]);

    useEffect(() => {
        document.documentElement.dataset.theme = mode;
        document.documentElement.style.colorScheme = mode;
    }, [mode]);

    return (
        <ConfigProvider locale={locale} theme={theme}>
            <AntApp>{children}</AntApp>
        </ConfigProvider>
    );
}
