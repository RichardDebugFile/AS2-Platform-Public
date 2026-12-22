import { theme as antdThemeApi, type ThemeConfig } from "antd";

/**
 * Sistema de diseño de la consola (HU-24 y HU-25): primitivas, colores semánticos por modo (claro y
 * oscuro) y tema de Ant Design. Los nombres siguen a las variables CSS `--as2-*` de index.css; si cambia
 * un valor, cambia en los dos lugares. theme.test.ts comprueba el contraste WCAG 2.2 AA de cada par.
 */
export const palette = {
    navy950: "#0B1726",
    navy800: "#1C2F4A",
    blue600: "#1D5FD1",
    blue700: "#174CA8",
    blue50: "#EAF1FC",
    gray900: "#101828",
    gray700: "#475467",
    gray600: "#5B6577",
    gray500: "#6B7486",
    gray400: "#98A2B3",
    gray200: "#E4E7EC",
    gray100: "#EEF0F3",
    gray50: "#F5F7FA",
    white: "#FFFFFF",
    green700: "#0E6B4D",
    green600: "#12805C",
    green50: "#E7F5EF",
    amber700: "#93370D",
    amber600: "#B54708",
    amber50: "#FEF3E2",
    red700: "#B42318",
    red600: "#D92D20",
    red50: "#FDECEB",
    cyan700: "#155B75",
    cyan600: "#0E7490",
    cyan50: "#E6F4F7",
    violet700: "#5925DC",
    violet50: "#F4F3FF",
} as const;

export type ThemeMode = "light" | "dark";

/** Colores con significado de un modo. */
export interface SemanticColors {
    bgApp: string;
    bgSurface: string;
    bgSubtle: string;
    bgSidebar: string;
    bgSidebarActive: string;
    bgSelected: string;
    textPrimary: string;
    textSecondary: string;
    textPlaceholder: string;
    textOnDark: string;
    textOnDarkMuted: string;
    border: string;
    primary: string;
    primaryHover: string;
    success: string;
    warning: string;
    error: string;
    info: string;
    neutral: string;
}

/** Texto, fondo y borde de una etiqueta de estado (texto ≥ 4,5:1 sobre su fondo). */
export interface StatusTone {
    text: string;
    bg: string;
    border: string;
}

export type StatusLevel = "ok" | "progress" | "warning" | "error" | "info" | "neutral" | "accent";

const light: SemanticColors = {
    bgApp: palette.gray50,
    bgSurface: palette.white,
    bgSubtle: palette.gray100,
    bgSidebar: palette.navy950,
    bgSidebarActive: palette.navy800,
    bgSelected: palette.blue50,
    textPrimary: palette.gray900,
    textSecondary: palette.gray600,
    textPlaceholder: palette.gray500,
    textOnDark: palette.white,
    textOnDarkMuted: palette.gray400,
    border: palette.gray200,
    primary: palette.blue600,
    primaryHover: palette.blue700,
    success: palette.green600,
    warning: palette.amber600,
    error: palette.red600,
    info: palette.cyan600,
    neutral: palette.gray700,
};

const dark: SemanticColors = {
    bgApp: "#0B1220",
    bgSurface: "#121A2B",
    bgSubtle: "#1A2436",
    bgSidebar: "#070D18",
    bgSidebarActive: palette.navy800,
    bgSelected: "#1A2C4D",
    textPrimary: "#E6EAF0",
    textSecondary: "#A3ADBD",
    textPlaceholder: "#8C96A8",
    textOnDark: palette.white,
    textOnDarkMuted: palette.gray400,
    border: "#2A3548",
    primary: "#6EA0F7",
    primaryHover: "#8DB4F9",
    success: "#3CC48A",
    warning: "#F2A13B",
    error: "#F47A70",
    info: "#3CB8D4",
    neutral: "#A3ADBD",
};

const lightStatus: Record<StatusLevel, StatusTone> = {
    ok: { text: palette.green700, bg: palette.green50, border: "#A6D9C5" },
    progress: { text: palette.blue700, bg: palette.blue50, border: "#B5CDF3" },
    warning: { text: palette.amber700, bg: palette.amber50, border: "#F5C98A" },
    error: { text: palette.red700, bg: palette.red50, border: "#F4B4AE" },
    info: { text: palette.cyan700, bg: palette.cyan50, border: "#B3DDE6" },
    neutral: { text: palette.gray700, bg: palette.gray100, border: palette.gray200 },
    accent: { text: palette.violet700, bg: palette.violet50, border: "#D9D6FE" },
};

const darkStatus: Record<StatusLevel, StatusTone> = {
    ok: { text: "#3CC48A", bg: "#0F2E24", border: "#1E5A44" },
    progress: { text: "#8DB4F9", bg: "#14274A", border: "#2B4C85" },
    warning: { text: "#F2A13B", bg: "#33240F", border: "#6B4A1A" },
    error: { text: "#F47A70", bg: "#3A1A1A", border: "#73302B" },
    info: { text: "#3CB8D4", bg: "#0E2A33", border: "#1D5566" },
    neutral: { text: "#C3CAD5", bg: "#232D3F", border: "#334057" },
    accent: { text: "#B9A8FB", bg: "#251C47", border: "#43348A" },
};

export function colorsFor(mode: ThemeMode): SemanticColors {
    return mode === "dark" ? dark : light;
}

export function statusFor(mode: ThemeMode): Record<StatusLevel, StatusTone> {
    return mode === "dark" ? darkStatus : lightStatus;
}

/**
 * Colores de los gráficos de resultado. Validados para que cada par se distinga también con deuteranopía y
 * protanopía (distancia OKLab ≥ 10) y con ≥ 3:1 sobre la superficie. Repetido es neutro: no es un fallo y
 * el ámbar se confundía con el rojo con protanopía (AS2-145, H17).
 */
export interface OutcomeColors {
    OK: string;
    FAILED: string;
    IN_PROGRESS: string;
    DUPLICATE: string;
}

export function outcomeColorsFor(mode: ThemeMode): OutcomeColors {
    return mode === "dark"
        ? { OK: "#3CC48A", FAILED: palette.red600, IN_PROGRESS: "#6EA0F7", DUPLICATE: palette.gray500 }
        : { OK: palette.green600, FAILED: palette.red600, IN_PROGRESS: palette.blue600, DUPLICATE: "#8A94A6" };
}

/** Colores del modo claro: se mantiene para el código que aún no depende del modo. */
export const color = light;

export const FONT_FAMILY = "Inter, system-ui, -apple-system, 'Segoe UI', Roboto, sans-serif";
export const FONT_MONO = "'Roboto Mono', ui-monospace, 'Cascadia Mono', Consolas, monospace";

/**
 * Tema de Ant Design para un modo, construido con los tokens anteriores. Las transiciones duran 200 ms
 * o menos y, con "reducir movimiento" (reducedMotion), se desactivan (HU-25, AS2-148).
 */
export function buildTheme(mode: ThemeMode, reducedMotion = false): ThemeConfig {
    const c = colorsFor(mode);
    return {
        algorithm: mode === "dark" ? antdThemeApi.darkAlgorithm : antdThemeApi.defaultAlgorithm,
        token: {
            colorPrimary: c.primary,
            colorInfo: c.info,
            colorSuccess: c.success,
            colorWarning: c.warning,
            colorError: c.error,
            colorLink: c.primary,
            colorText: c.textPrimary,
            colorTextSecondary: c.textSecondary,
            // Typography secundario, Statistic y las descripciones usan colorTextDescription: sin fijarlo
            // quedaba el gris por defecto de Ant Design, con 3,35:1 (AS2-145, H04).
            colorTextDescription: c.textSecondary,
            colorTextPlaceholder: c.textPlaceholder,
            colorBorder: c.border,
            colorBorderSecondary: c.border,
            colorBgLayout: c.bgApp,
            colorBgContainer: c.bgSurface,
            colorBgElevated: c.bgSurface,
            // Foco visible: anillo de 2 px además del borde del color primario (AS2-145, H22).
            controlOutlineWidth: 2,
            controlOutline: mode === "dark" ? "rgba(110, 160, 247, 0.45)" : "rgba(29, 95, 209, 0.35)",
            fontFamily: FONT_FAMILY,
            fontFamilyCode: FONT_MONO,
            fontSize: 14,
            borderRadius: 6,
            borderRadiusLG: 8,
            controlHeight: 36,
            boxShadowTertiary: mode === "dark" ? "0 1px 2px rgba(0, 0, 0, 0.4)" : "0 1px 2px rgba(16, 24, 40, 0.06)",
            motion: !reducedMotion,
            motionDurationFast: "0.1s",
            motionDurationMid: "0.15s",
            motionDurationSlow: "0.2s",
        },
        components: {
            Layout: {
                siderBg: c.bgSidebar,
                triggerBg: c.bgSidebarActive,
                headerBg: c.bgSurface,
                headerHeight: 64,
                headerPadding: "0 32px",
                bodyBg: c.bgApp,
            },
            Menu: {
                darkItemBg: c.bgSidebar,
                darkSubMenuItemBg: c.bgSidebar,
                darkItemColor: c.textOnDarkMuted,
                darkItemHoverColor: c.textOnDark,
                darkItemHoverBg: c.bgSidebarActive,
                darkItemSelectedBg: c.bgSidebarActive,
                darkItemSelectedColor: c.textOnDark,
                darkGroupTitleColor: c.textOnDarkMuted,
                itemHeight: 40,
                itemBorderRadius: 6,
                itemMarginInline: 8,
            },
            Table: {
                headerBg: c.bgSubtle,
                headerColor: c.textSecondary,
                headerSplitColor: "transparent",
                rowHoverBg: mode === "dark" ? c.bgSubtle : palette.gray50,
                cellPaddingBlock: 14,
            },
            // En oscuro el azul primario es claro: el texto del botón principal va oscuro (≥ 4,5:1).
            Button: mode === "dark" ? { primaryColor: c.bgApp } : {},
            Card: { headerFontSize: 16 },
            Tabs: { itemColor: c.textSecondary, inkBarColor: c.primary },
            Tag: { defaultBg: c.bgSubtle, defaultColor: c.textPrimary },
        },
    };
}

/** Tema del modo claro (compatibilidad con el código anterior a HU-25). */
export const antdTheme: ThemeConfig = buildTheme("light");
