import { dataService } from "./dataService";

export type AlertKind = "API" | "DATA" | "CERT";
export type Severity = "LOW" | "MEDIUM" | "HIGH" | "CRITICAL";
export type RuleState = "ACTIVE" | "PAUSED" | "SNOOZED";
export type NotificationStatus = "PENDING" | "SENT" | "FAILED" | "ACKNOWLEDGED";

export interface ApiSpec {
    pathPattern: string;
    method?: string | null;
    statusMin: number;
    statusMax: number;
    minLatencyMs?: number | null;
}

export interface DataSpec {
    sql: string;
    cron: string;
    maxRows?: number;
    cooldownMinutes?: number;
}

/** Regla de alerta (HU-21) tal como la devuelve alerts-service. */
export interface AlertRule {
    id: string;
    kind: AlertKind;
    name: string;
    severity: Severity;
    enabled: boolean;
    snoozedUntil: string | null;
    state: RuleState;
    updatedAt: string;
    updatedBy: string;
    subscribers: number;
    api: (ApiSpec & { method: string | null; minLatencyMs: number | null }) | null;
    data:
        | (Required<DataSpec> & {
              lastRunAt: string | null;
              lastCount: number | null;
              lastNotifiedAt: string | null;
              lastError: string | null;
          })
        | null;
    cert: { thresholds: number[]; lastRunAt: string | null; lastError: string | null } | null;
}

export interface RuleRequest {
    name: string;
    severity: Severity;
    api?: ApiSpec;
    data?: DataSpec;
    thresholds?: number[];
}

export interface QueryResult {
    columns: string[];
    rows: Record<string, string | null>[];
    truncated: boolean;
}

export interface Subscription {
    id: string;
    email: string;
    createdAt: string;
    createdBy: string;
}

export interface AlertNotification {
    id: string;
    ruleId: string;
    ruleName: string;
    kind: AlertKind;
    severity: Severity;
    title: string;
    /** JSON con los datos del evento, en el orden en que se muestran. */
    payload: string;
    status: NotificationStatus;
    createdAt: string;
    sentAt: string | null;
    attempts: number;
    lastError: string | null;
    acknowledgedBy: string | null;
    acknowledgedAt: string | null;
    ackNote: string | null;
    resolvedAt: string | null;
}

export interface NotificationPage {
    items: AlertNotification[];
    total: number;
    page: number;
    size: number;
}

export interface DeliveryAttempt {
    attemptedAt: string;
    recipients: number;
    success: boolean;
    error: string | null;
}

/** Campos del aviso como pares, para mostrarlos; un JSON ilegible se muestra tal cual. */
export function payloadFields(payload: string): [string, string][] {
    try {
        const obj = JSON.parse(payload) as Record<string, unknown>;
        return Object.entries(obj).map(([k, v]) => [k, typeof v === "string" ? v : JSON.stringify(v)]);
    } catch {
        return [["", payload]];
    }
}

const RULES = "/alerts/rules";

export const alertsApi = {
    rules: () => dataService.get<AlertRule[]>(RULES),
    createApiRule: (req: RuleRequest) => dataService.post<AlertRule>(`${RULES}/api`, req),
    createDataRule: (req: RuleRequest) => dataService.post<AlertRule>(`${RULES}/data`, req),
    updateRule: (id: string, req: RuleRequest) => dataService.put<AlertRule>(`${RULES}/${id}`, req),
    deleteRule: (id: string) => dataService.delete<void>(`${RULES}/${id}`),
    setEnabled: (id: string, enabled: boolean) => dataService.post<AlertRule>(`${RULES}/${id}/enabled`, { enabled }),
    snooze: (id: string, minutes: number) => dataService.post<AlertRule>(`${RULES}/${id}/snooze`, { minutes }),
    unsnooze: (id: string) => dataService.delete<AlertRule>(`${RULES}/${id}/snooze`),
    previewSql: (sql: string, maxRows = 20) => dataService.post<QueryResult>(`${RULES}/data/preview`, { sql, maxRows }),
    runNow: (id: string) => dataService.post<Record<string, unknown>>(`${RULES}/${id}/run-now`, {}),
    subscriptions: (ruleId: string) => dataService.get<Subscription[]>(`${RULES}/${ruleId}/subscriptions`),
    subscribe: (ruleId: string, email: string) =>
        dataService.post<Subscription>(`${RULES}/${ruleId}/subscriptions`, { email }),
    unsubscribe: (ruleId: string, id: string) => dataService.delete<void>(`${RULES}/${ruleId}/subscriptions/${id}`),
    notifications: (status: NotificationStatus | undefined, page: number, size: number) => {
        const q = new URLSearchParams({ page: String(page), size: String(size) });
        if (status) q.set("status", status);
        return dataService.get<NotificationPage>(`/alerts/notifications?${q.toString()}`);
    },
    attempts: (id: string) => dataService.get<DeliveryAttempt[]>(`/alerts/notifications/${id}/attempts`),
    acknowledge: (id: string, note: string) =>
        dataService.post<AlertNotification>(`/alerts/notifications/${id}/acknowledge`, { note }),
    retry: (id: string) => dataService.post<AlertNotification>(`/alerts/notifications/${id}/retry`, {}),
};
