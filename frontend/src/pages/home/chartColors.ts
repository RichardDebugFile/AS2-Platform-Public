import { useThemeStore } from "../../store/themeStore";
import { outcomeColorsFor, type OutcomeColors } from "../../theme";

export type Outcome = keyof OutcomeColors;
export const OUTCOMES: readonly Outcome[] = ["OK", "FAILED", "IN_PROGRESS", "DUPLICATE"];

/** Colores de resultado del modo activo, compartidos por la barra de resultado y el tráfico por día. */
export function useOutcomeColors(): OutcomeColors {
    return outcomeColorsFor(useThemeStore((s) => s.mode));
}
