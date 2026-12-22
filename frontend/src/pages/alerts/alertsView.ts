import type { IndicatorLevel } from "../../components/StatusIndicator";
import type { AlertRule, NotificationStatus, RuleState, Severity } from "../../service/alertsApi";

/** Nivel del indicador de cada estado de una regla: activa, pausada o silenciada. */
export function ruleStateLevel(state: RuleState): IndicatorLevel {
    switch (state) {
        case "ACTIVE":
            return "ok";
        case "SNOOZED":
            return "warning";
        default:
            return "neutral";
    }
}

/** Nivel del indicador de un aviso: pendiente en curso, enviado, fallido o reconocido. */
export function notificationLevel(status: NotificationStatus): IndicatorLevel {
    switch (status) {
        case "SENT":
            return "ok";
        case "FAILED":
            return "error";
        case "PENDING":
            return "progress";
        default:
            return "neutral";
    }
}

export function severityLevel(severity: Severity): IndicatorLevel {
    switch (severity) {
        case "CRITICAL":
            return "error";
        case "HIGH":
            return "warning";
        case "MEDIUM":
            return "progress";
        default:
            return "neutral";
    }
}

/** Condicion de la regla en una linea, para la tabla. */
export function ruleCondition(rule: AlertRule, t: (key: string, opts?: Record<string, unknown>) => string): string {
    if (rule.api) {
        const a = rule.api;
        const status = a.statusMin === a.statusMax ? String(a.statusMin) : `${a.statusMin}–${a.statusMax}`;
        const parts = [`${a.method ?? t("rules.anyMethod")} ${a.pathPattern}`, t("rules.statusRange", { status })];
        if (a.minLatencyMs != null) parts.push(t("rules.minLatency", { ms: a.minLatencyMs }));
        return parts.join(" · ");
    }
    if (rule.data) {
        return t("rules.dataCondition", { cron: rule.data.cron, cooldown: rule.data.cooldownMinutes });
    }
    if (rule.cert) {
        return t("rules.certCondition", { days: rule.cert.thresholds.join(" / ") });
    }
    return "";
}

/** Umbrales escritos como "30, 15, 7": numeros enteros positivos sin repetir, de mayor a menor. */
export function parseThresholds(text: string): number[] | null {
    const parts = text.split(/[\s,;/]+/).filter(Boolean);
    if (parts.length === 0) return null;
    const days = parts.map(Number);
    if (days.some((d) => !Number.isInteger(d) || d < 1 || d > 365)) return null;
    return [...new Set(days)].sort((a, b) => b - a);
}

export const SEVERITIES: Severity[] = ["LOW", "MEDIUM", "HIGH", "CRITICAL"];

export const SNOOZE_OPTIONS = [60, 120, 480, 1440] as const;

/** Una sola @, sin espacios y con un punto dentro del dominio; sin expresión regular con retroceso. */
export function looksLikeEmail(value: string): boolean {
    const at = value.indexOf("@");
    if (at < 1 || at !== value.lastIndexOf("@") || /\s/.test(value)) return false;
    const domain = value.slice(at + 1);
    const dot = domain.lastIndexOf(".");
    return dot > 0 && dot < domain.length - 1;
}
