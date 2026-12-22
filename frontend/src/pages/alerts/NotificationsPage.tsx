import { CheckOutlined, RedoOutlined } from "@ant-design/icons";
import {
    Alert,
    App,
    Button,
    Card,
    Descriptions,
    Drawer,
    Input,
    Modal,
    Select,
    Space,
    Table,
    Timeline,
    Typography,
} from "antd";
import type { ColumnsType } from "antd/es/table";
import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import EmptyState from "../../components/EmptyState";
import StatusIndicator from "../../components/StatusIndicator";
import { tableStates } from "../../components/tableStates";
import {
    alertsApi,
    payloadFields,
    type AlertNotification,
    type DeliveryAttempt,
    type NotificationPage,
    type NotificationStatus,
} from "../../service/alertsApi";
import { formatDateTime } from "../../utils/dateTime";
import { notificationLevel, severityLevel } from "./alertsView";

const STATUSES: NotificationStatus[] = ["PENDING", "SENT", "FAILED", "ACKNOWLEDGED"];
const PAGE_SIZE = 20;

/**
 * Avisos generados por las reglas (HU-21): estado del envio por correo, detalle del evento, reconocimiento
 * con nota (deja de repetirse) y reintento de los que fallaron. Lo usan todos los roles.
 */
export default function NotificationsPage() {
    const { t, i18n } = useTranslation("alerts");
    const { message } = App.useApp();
    const [status, setStatus] = useState<NotificationStatus | undefined>(undefined);
    const [page, setPage] = useState(0);
    const [data, setData] = useState<NotificationPage | null>(null);
    const [error, setError] = useState<string | null>(null);
    const [detail, setDetail] = useState<AlertNotification | null>(null);
    const [attempts, setAttempts] = useState<DeliveryAttempt[]>([]);
    const [acking, setAcking] = useState<AlertNotification | null>(null);
    const [note, setNote] = useState("");

    useEffect(() => {
        void alertsApi.notifications(status, page, PAGE_SIZE).then((res) => {
            if (res.ok) {
                setData(res.data);
                setError(null);
            } else {
                setError(res.error.message);
            }
        });
    }, [status, page]);

    useEffect(() => {
        if (!detail) return;
        void alertsApi.attempts(detail.id).then((res) => setAttempts(res.ok ? res.data : []));
    }, [detail]);

    const replace = (n: AlertNotification) => {
        setData((d) => (d ? { ...d, items: d.items.map((x) => (x.id === n.id ? n : x)) } : d));
        setDetail((d) => (d?.id === n.id ? n : d));
    };

    const acknowledge = async () => {
        if (!acking) return;
        const res = await alertsApi.acknowledge(acking.id, note.trim());
        if (!res.ok) {
            void message.error(res.error.message);
            return;
        }
        replace(res.data);
        setAcking(null);
        setNote("");
        void message.success(t("notifications.acknowledged"));
    };

    const retry = async (n: AlertNotification) => {
        const res = await alertsApi.retry(n.id);
        if (!res.ok) {
            void message.error(res.error.message);
            return;
        }
        replace(res.data);
        void message.success(t("notifications.retried"));
    };

    const actions = (n: AlertNotification) => (
        <Space size={4}>
            {n.status !== "ACKNOWLEDGED" && (
                <Button size="small" icon={<CheckOutlined />} onClick={() => setAcking(n)}>
                    {t("notifications.ack")}
                </Button>
            )}
            {n.status === "FAILED" && (
                <Button size="small" icon={<RedoOutlined />} onClick={() => void retry(n)}>
                    {t("notifications.retry")}
                </Button>
            )}
        </Space>
    );

    const columns: ColumnsType<AlertNotification> = [
        {
            title: t("notifications.createdAt"),
            key: "createdAt",
            render: (_, n) => formatDateTime(n.createdAt, i18n.language),
        },
        {
            title: t("rules.severity"),
            key: "severity",
            render: (_, n) => <StatusIndicator level={severityLevel(n.severity)} label={t(`severity.${n.severity}`)} />,
        },
        {
            title: t("notifications.titleColumn"),
            key: "title",
            render: (_, n) => (
                <Space direction="vertical" size={0}>
                    <Typography.Link onClick={() => setDetail(n)}>{n.title}</Typography.Link>
                    <Typography.Text type="secondary">{n.ruleName}</Typography.Text>
                </Space>
            ),
        },
        {
            title: t("notifications.status"),
            key: "status",
            render: (_, n) => (
                <Space direction="vertical" size={0}>
                    <StatusIndicator
                        level={notificationLevel(n.status)}
                        label={t(`notificationStatus.${n.status}`)}
                        hint={n.lastError ?? undefined}
                    />
                    {n.resolvedAt && <Typography.Text type="secondary">{t("notifications.resolved")}</Typography.Text>}
                </Space>
            ),
        },
        { title: t("rules.actions"), key: "actions", render: (_, n) => actions(n) },
    ];

    return (
        <Card
            title={t("notifications.title")}
            extra={
                <Select
                    allowClear
                    aria-label={t("notifications.filter")}
                    placeholder={t("notifications.allStatuses")}
                    style={{ minWidth: 180 }}
                    value={status}
                    onChange={(v: NotificationStatus | undefined) => {
                        setStatus(v);
                        setPage(0);
                    }}
                    options={STATUSES.map((s) => ({ value: s, label: t(`notificationStatus.${s}`) }))}
                />
            }
        >
            <Space direction="vertical" size="middle" style={{ width: "100%" }}>
                <Typography.Text type="secondary">{t("notifications.intro")}</Typography.Text>
                {error && <Alert type="error" showIcon message={t("notifications.loadError", { message: error })} />}
                <Table<AlertNotification>
                    rowKey="id"
                    {...tableStates(
                        data === null && !error,
                        data?.items?.length ?? 0,
                        <EmptyState message={t("notifications.empty")} />,
                    )}
                    dataSource={data?.items ?? []}
                    columns={columns}
                    scroll={{ x: true }}
                    pagination={{
                        current: page + 1,
                        pageSize: PAGE_SIZE,
                        total: data?.total ?? 0,
                        showSizeChanger: false,
                        onChange: (p) => setPage(p - 1),
                    }}
                />
            </Space>
            <Drawer
                open={detail !== null}
                title={detail?.title}
                width={520}
                onClose={() => setDetail(null)}
                extra={detail && actions(detail)}
            >
                {detail && (
                    <Space direction="vertical" size="large" style={{ width: "100%" }}>
                        <Descriptions column={1} size="small" bordered>
                            <Descriptions.Item label={t("notifications.rule")}>{detail.ruleName}</Descriptions.Item>
                            <Descriptions.Item label={t("rules.severity")}>
                                {t(`severity.${detail.severity}`)}
                            </Descriptions.Item>
                            <Descriptions.Item label={t("notifications.status")}>
                                {t(`notificationStatus.${detail.status}`)}
                            </Descriptions.Item>
                            <Descriptions.Item label={t("notifications.createdAt")}>
                                {formatDateTime(detail.createdAt, i18n.language)}
                            </Descriptions.Item>
                            {detail.acknowledgedBy && detail.acknowledgedAt && (
                                <Descriptions.Item label={t("notifications.ackBy")}>
                                    {t("notifications.ackByValue", {
                                        by: detail.acknowledgedBy,
                                        at: formatDateTime(detail.acknowledgedAt, i18n.language),
                                    })}
                                    {detail.ackNote && <div>{detail.ackNote}</div>}
                                </Descriptions.Item>
                            )}
                            {detail.lastError && (
                                <Descriptions.Item label={t("notifications.lastError")}>
                                    {detail.lastError}
                                </Descriptions.Item>
                            )}
                        </Descriptions>
                        <div>
                            <Typography.Title level={5}>{t("notifications.details")}</Typography.Title>
                            <Descriptions column={1} size="small" bordered>
                                {payloadFields(detail.payload).map(([k, v]) => (
                                    <Descriptions.Item key={k || "raw"} label={k || "—"}>
                                        <span style={{ whiteSpace: "pre-wrap" }}>{v}</span>
                                    </Descriptions.Item>
                                ))}
                            </Descriptions>
                        </div>
                        <div>
                            <Typography.Title level={5}>{t("notifications.attempts")}</Typography.Title>
                            {attempts.length === 0 ? (
                                <Typography.Text type="secondary">{t("notifications.noAttempts")}</Typography.Text>
                            ) : (
                                <Timeline
                                    items={attempts.map((a) => ({
                                        color: a.success ? "green" : "red",
                                        children: (
                                            <>
                                                <div>{formatDateTime(a.attemptedAt, i18n.language)}</div>
                                                <Typography.Text type={a.success ? undefined : "danger"}>
                                                    {a.success
                                                        ? t("notifications.attemptOk", { count: a.recipients })
                                                        : a.error}
                                                </Typography.Text>
                                            </>
                                        ),
                                    }))}
                                />
                            )}
                        </div>
                    </Space>
                )}
            </Drawer>
            <Modal
                open={acking !== null}
                title={t("notifications.ackTitle")}
                okText={t("notifications.ack")}
                cancelText={t("rules.cancel")}
                onOk={() => void acknowledge()}
                onCancel={() => {
                    setAcking(null);
                    setNote("");
                }}
            >
                <Space direction="vertical" style={{ width: "100%" }}>
                    <Typography.Text>{acking?.title}</Typography.Text>
                    <Typography.Text type="secondary">{t("notifications.ackHelp")}</Typography.Text>
                    <Input.TextArea
                        aria-label={t("notifications.note")}
                        placeholder={t("notifications.note")}
                        maxLength={500}
                        rows={3}
                        value={note}
                        onChange={(e) => setNote(e.target.value)}
                    />
                </Space>
            </Modal>
        </Card>
    );
}
