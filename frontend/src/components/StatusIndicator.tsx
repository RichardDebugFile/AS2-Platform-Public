import { Tooltip } from "antd";
import type { ReactNode } from "react";
import type { StatusLevel } from "../theme";

/** Niveles que usa el indicador: cinco con significado fijo, que no se reasignan. */
export type IndicatorLevel = Extract<StatusLevel, "ok" | "progress" | "warning" | "error" | "neutral">;

const STROKE = { fill: "none", strokeWidth: 1.8, strokeLinecap: "round", strokeLinejoin: "round" } as const;

/**
 * Forma y símbolo fijos por nivel: círculo con visto, círculo con reloj, triángulo con exclamación,
 * rombo con equis y círculo con barra. La forma no depende del color (WCAG 1.4.1).
 */
function Shape({ level }: Readonly<{ level: IndicatorLevel }>) {
    const mark = { ...STROKE, stroke: "var(--status-mark)" };
    let body: ReactNode;
    switch (level) {
        case "ok":
            body = <><circle cx="8" cy="8" r="7.5" fill="currentColor" /><path d="M4.8 8.2l2.2 2.2 4.2-4.6" {...mark} /></>;
            break;
        case "progress":
            body = <><circle cx="8" cy="8" r="7.5" fill="currentColor" /><path d="M8 4.6V8l2.4 1.6" {...mark} /></>;
            break;
        case "warning":
            body = <><path d="M8 0.8l7.4 13.4H0.6z" fill="currentColor" /><path d="M8 5.4v4" {...mark} /><circle cx="8" cy="11.9" r="1" fill="var(--status-mark)" /></>;
            break;
        case "error":
            body = <><path d="M8 0.4L15.6 8 8 15.6 0.4 8z" fill="currentColor" /><path d="M5.8 5.8l4.4 4.4M10.2 5.8l-4.4 4.4" {...mark} /></>;
            break;
        default:
            body = <><circle cx="8" cy="8" r="7.5" fill="currentColor" /><path d="M5 11l6-6" {...mark} /></>;
    }
    return (
        <svg className="status-indicator-shape" width="14" height="14" viewBox="0 0 16 16" aria-hidden="true" data-level={level}>
            {body}
        </svg>
    );
}

interface Props {
    level: IndicatorLevel;
    /** Texto en lenguaje del operador. */
    label: string;
    /** Explicación breve para el tooltip. */
    hint?: string;
    /** Código técnico (p. ej. MDN_RECEIVED): solo aparece en el tooltip. */
    code?: string;
}

/** Indicador único de estado de la consola (HU-25, AS2-147): forma, color y texto, nunca solo color. */
export default function StatusIndicator({ level, label, hint, code }: Readonly<Props>) {
    const indicator = (
        <span className={`status-indicator status-${level}`} data-testid="status-indicator">
            <Shape level={level} />
            <span>{label}</span>
        </span>
    );
    if (!hint && !code) return indicator;
    return (
        <Tooltip
            title={
                <span>
                    {hint}
                    {hint && code && <br />}
                    {code && <code className="status-indicator-code">{code}</code>}
                </span>
            }
        >
            {indicator}
        </Tooltip>
    );
}
