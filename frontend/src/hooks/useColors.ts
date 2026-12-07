import { useThemeStore } from "../store/themeStore";
import { colorsFor, type SemanticColors } from "../theme";

/** Colores semánticos del modo activo, para lo que no pasa por Ant Design (gráficos, iconos). */
export function useColors(): SemanticColors {
    return colorsFor(useThemeStore((s) => s.mode));
}
