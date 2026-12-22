import { DeleteOutlined, EditOutlined, MailOutlined, PlayCircleOutlined, PlusOutlined } from "@ant-design/icons";
import { Alert, App, Button, Card, Space, Table, Tabs, Tooltip, Typography } from "antd";
import type { ColumnsType } from "antd/es/table";
import { useCallback, useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import EmptyState from "../../components/EmptyState";
import StatusIndicator from "../../components/StatusIndicator";
import { tableStates } from "../../components/tableStates";
import { alertsApi, type AlertKind, type AlertRule } from "../../service/alertsApi";
import { hasAnyRole, useAuthStore } from "../../store/authStore";
import { formatDateTime } from "../../utils/dateTime";
import { ruleCondition, severityLevel } from "./alertsView";
import RuleFormModal from "./RuleFormModal";
import RuleStateControl from "./RuleStateControl";
import SubscriptionsDrawer from "./SubscriptionsDrawer";

const KINDS: AlertKind[] = ["API", "DATA", "CERT"];

/**
 * Reglas de alerta (HU-21): llamadas a la API, consultas de datos y caducidad de certificados. Todos los
 * usuarios las consultan; solo ADMIN las crea, cambia, pausa, silencia y les asigna destinatarios.
 */
export default function AlertRulesPage() {
    const { t, i18n } = useTranslation("alerts");
    const { message, modal } = App.useApp();
    const admin = useAuthStore((s) => hasAnyRole(s.user, ["ADMIN"]));
    const [rules, setRules] = useState<AlertRule[] | null>(null);
    const [error, setError] = useState<string | null>(null);
    const [tab, setTab] = useState<AlertKind>("API");
    const [editing, setEditing] = useState<{ kind: AlertKind; rule?: AlertRule } | null>(null);
    const [subscriptionsOf, setSubscriptionsOf] = useState<AlertRule | null>(null);

    const show = useCallback((res: Awaited<ReturnType<typeof alertsApi.rules>>) => {
        if (res.ok) {
            setRules(res.data);
            setError(null);
        } else {
            setError(res.error.message);
        }
    }, []);

    useEffect(() => {
        void alertsApi.rules().then(show);
    }, [show]);

    const replace = (rule: AlertRule) =>
        setRules((list) => {
            const current = list ?? [];
            return current.some((r) => r.id === rule.id)
                ? current.map((r) => (r.id === rule.id ? rule : r))
                : [...current, rule];
        });

    const apply = async (call: Promise<{ ok: true; data: AlertRule } | { ok: false; error: { message: string } }>) => {
        const res = await call;
        if (res.ok) replace(res.data);
        else void message.error(res.error.message);
    };

    const runNow = async (rule: AlertRule) => {
        const res = await alertsApi.runNow(rule.id);
        if (!res.ok) {
            void message.error(res.error.message);
            return;
        }
        void message.success(t("rules.ranNow"));
        show(await alertsApi.rules());
    };

    const remove = (rule: AlertRule) =>
        modal.confirm({
            title: t("rules.deleteTitle", { name: rule.name }),
            content: t("rules.deleteContent"),
            okText: t("rules.delete"),
            okButtonProps: { danger: true },
            cancelText: t("rules.cancel"),
            onOk: async () => {
                const res = await alertsApi.deleteRule(rule.id);
                if (!res.ok) {
                    void message.error(res.error.message);
                    return;
                }
                setRules((list) => (list ?? []).filter((r) => r.id !== rule.id));
            },
        });

    const columns: ColumnsType<AlertRule> = [
        { title: t("rules.name"), dataIndex: "name", key: "name" },
        {
            title: t("rules.severity"),
            key: "severity",
            render: (_, r) => <StatusIndicator level={severityLevel(r.severity)} label={t(`severity.${r.severity}`)} />,
        },
        { title: t("rules.condition"), key: "condition", render: (_, r) => ruleCondition(r, t) },
        {
            title: t("rules.lastRun"),
            key: "lastRun",
            render: (_, r) => {
                const last = r.data ?? r.cert;
                if (!last) return null;
                return (
                    <Space direction="vertical" size={0}>
                        <span>
                            {last.lastRunAt ? formatDateTime(last.lastRunAt, i18n.language) : t("rules.neverRan")}
                        </span>
                        {r.data?.lastCount != null && (
                            <Typography.Text type="secondary">
                                {t("rules.lastCount", { count: r.data.lastCount })}
                            </Typography.Text>
                        )}
                        {last.lastError && <Typography.Text type="danger">{last.lastError}</Typography.Text>}
                    </Space>
                );
            },
        },
        {
            title: t("rules.state"),
            key: "state",
            render: (_, r) => (
                <RuleStateControl
                    rule={r}
                    editable={admin}
                    onEnabled={(enabled) => void apply(alertsApi.setEnabled(r.id, enabled))}
                    onSnooze={(minutes) => void apply(alertsApi.snooze(r.id, minutes))}
                    onUnsnooze={() => void apply(alertsApi.unsnooze(r.id))}
                />
            ),
        },
        {
            title: t("rules.subscribers"),
            key: "subscribers",
            render: (_, r) => (
                <Button size="small" icon={<MailOutlined />} onClick={() => setSubscriptionsOf(r)}>
                    {t("rules.subscriberCount", { count: r.subscribers })}
                </Button>
            ),
        },
    ];
    if (admin) {
        columns.push({
            title: t("rules.actions"),
            key: "actions",
            render: (_, r) => (
                <Space size={4}>
                    <Tooltip title={t("rules.edit")}>
                        <Button
                            size="small"
                            icon={<EditOutlined />}
                            aria-label={t("rules.editRule", { name: r.name })}
                            onClick={() => setEditing({ kind: r.kind, rule: r })}
                        />
                    </Tooltip>
                    {r.kind !== "API" && (
                        <Tooltip title={t("rules.runNow")}>
                            <Button
                                size="small"
                                icon={<PlayCircleOutlined />}
                                aria-label={t("rules.runNowRule", { name: r.name })}
                                onClick={() => void runNow(r)}
                            />
                        </Tooltip>
                    )}
                    {r.kind !== "CERT" && (
                        <Tooltip title={t("rules.delete")}>
                            <Button
                                size="small"
                                danger
                                icon={<DeleteOutlined />}
                                aria-label={t("rules.deleteRule", { name: r.name })}
                                onClick={() => remove(r)}
                            />
                        </Tooltip>
                    )}
                </Space>
            ),
        });
    }

    const ofKind = (kind: AlertKind) => (Array.isArray(rules) ? rules : []).filter((r) => r.kind === kind);

    return (
        <Card
            title={t("rules.title")}
            extra={
                admin && tab !== "CERT" ? (
                    <Button type="primary" icon={<PlusOutlined />} onClick={() => setEditing({ kind: tab })}>
                        {t(`rules.new.${tab}`)}
                    </Button>
                ) : null
            }
        >
            <Space direction="vertical" size="middle" style={{ width: "100%" }}>
                <Typography.Text type="secondary">{t("rules.intro")}</Typography.Text>
                {error && <Alert type="error" showIcon message={t("rules.loadError", { message: error })} />}
                <Tabs
                    activeKey={tab}
                    onChange={(k) => setTab(k as AlertKind)}
                    items={KINDS.map((kind) => ({
                        key: kind,
                        label: `${t(`kind.${kind}`)} (${ofKind(kind).length})`,
                        children: (
                            <Space direction="vertical" style={{ width: "100%" }}>
                                <Typography.Text type="secondary">{t(`kindHelp.${kind}`)}</Typography.Text>
                                <Table<AlertRule>
                                    rowKey="id"
                                    size="middle"
                                    {...tableStates(
                                        rules === null && !error,
                                        ofKind(kind).length,
                                        <EmptyState message={t(`empty.${kind}`)} />,
                                    )}
                                    dataSource={ofKind(kind)}
                                    columns={kind === "API" ? columns.filter((c) => c.key !== "lastRun") : columns}
                                    pagination={false}
                                    scroll={{ x: true }}
                                />
                            </Space>
                        ),
                    }))}
                />
            </Space>
            {editing && (
                <RuleFormModal
                    kind={editing.kind}
                    rule={editing.rule}
                    onClose={() => setEditing(null)}
                    onSaved={(rule) => {
                        replace(rule);
                        setEditing(null);
                    }}
                />
            )}
            <SubscriptionsDrawer
                key={subscriptionsOf?.id ?? "none"}
                rule={subscriptionsOf}
                editable={admin}
                onClose={() => setSubscriptionsOf(null)}
                onChanged={(ruleId, count) =>
                    setRules((list) => (list ?? []).map((r) => (r.id === ruleId ? { ...r, subscribers: count } : r)))
                }
            />
        </Card>
    );
}
