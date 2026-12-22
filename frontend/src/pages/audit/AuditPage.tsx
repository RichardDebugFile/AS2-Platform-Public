import { DownloadOutlined, SearchOutlined } from "@ant-design/icons";
import { App, Button, DatePicker, Descriptions, Form, Input, Select, Space, Table, Tag, Typography } from "antd";
import type { ColumnsType } from "antd/es/table";
import { useEffect } from "react";
import { useTranslation } from "react-i18next";
import { useSearchParams } from "react-router-dom";
import { useAuditStore, type AuditEvent } from "../../store/auditStore";
import { formatDateTime } from "../../utils/dateTime";
import { useSearchAsYouType } from "../../hooks/useSearchAsYouType";
import { toFilters, type FilterForm } from "./auditFilters";
import EmptyState from "../../components/EmptyState";
import StatusIndicator from "../../components/StatusIndicator";
import { tableStates } from "../../components/tableStates";

/** Texto de un valor anterior o nuevo en la tabla de cambios. */
function shown(v: unknown): string {
    if (v === null || v === undefined || v === "") return "—";
    if (typeof v === "string") return v;
    if (typeof v === "number" || typeof v === "boolean") return v.toString();
    return JSON.stringify(v);
}

/** Descarga un texto como archivo en el navegador. */
function download(text: string, filename: string) {
    const url = URL.createObjectURL(new Blob([text], { type: "text/csv;charset=utf-8" }));
    const a = document.createElement("a");
    a.href = url;
    a.download = filename;
    a.click();
    URL.revokeObjectURL(url);
}

/** Bitacora de auditoria: consulta con filtros y exportacion. Solo lectura para todos los roles. */
export default function AuditPage() {
    const { t, i18n } = useTranslation("audit");
    const { t: tc } = useTranslation("common");
    const { message } = App.useApp();
    const { events, loading, error, pagination, eventTypes, fetchEvents, fetchEventTypes, exportCsv } = useAuditStore();
    const [form] = Form.useForm<FilterForm>();
    const searchAsYouType = useSearchAsYouType(form);

    // ?messageId= llega desde el detalle de un documento con error (AS2-149, H09).
    const [params] = useSearchParams();
    const initialMessageId = params.get("messageId") ?? undefined;

    useEffect(() => {
        if (initialMessageId) form.setFieldsValue({ messageId: initialMessageId });
        void fetchEvents(initialMessageId ? { messageId: initialMessageId } : {}, 0, 20);
        void fetchEventTypes();
    }, [fetchEvents, fetchEventTypes, form, initialMessageId]);

    const clearFilters = () => {
        searchAsYouType.cancel();
        form.resetFields();
        void fetchEvents({}, 0, pagination.pageSize);
    };

    const typeLabel = (type: string) => t(`types.${type}`, { defaultValue: type });
    const when = (iso: string) => formatDateTime(iso, i18n.language);

    const onExport = async () => {
        const csv = await exportCsv();
        if (csv === null) return void message.error(t("exportError"));
        download(csv, `bitacora-${new Date().toISOString().slice(0, 10)}.csv`);
    };

    const columns: ColumnsType<AuditEvent> = [
        { title: t("columns.occurredAt"), dataIndex: "occurredAt", width: 190, render: (v: string) => <span className="nowrap">{when(v)}</span> },
        // Tipo, socio y actor tambien se parten: un nombre largo (p. ej. un socio de pruebas) no debe
        // ensanchar la tabla mas alla de la pantalla.
        { title: t("columns.eventType"), dataIndex: "eventType", render: (v: string) => <Tag className="tag-wrap">{typeLabel(v)}</Tag> },
        { title: t("columns.partner"), dataIndex: "partnerAs2Name", render: (v?: string | null) => <span className="cell-break">{v ?? "—"}</span> },
        { title: t("columns.actor"), dataIndex: "actor", render: (v: string) => <span className="cell-break">{v}</span> },
        {
            title: t("columns.status"),
            dataIndex: "status",
            render: (v: AuditEvent["status"]) => <StatusIndicator level={v === "SUCCESS" ? "ok" : "error"} label={t(`status.${v}`)} />,
        },
        // Sin "ellipsis": con el ancho automatico de la tabla no recorta y empuja las demas columnas fuera
        // de la vista. El detalle se parte en varias lineas.
        {
            title: t("columns.detail"),
            dataIndex: "detail",
            render: (v?: string | null) => <span className="cell-wrap">{v ?? ""}</span>,
        },
    ];

    const expanded = (e: AuditEvent) => {
        const changes = Object.entries(e.changes ?? {});
        return (
            <Space direction="vertical" style={{ width: "100%" }}>
                <Descriptions size="small" column={{ xs: 1, md: 3 }}>
                    <Descriptions.Item label={t("columns.source")}>{e.source}</Descriptions.Item>
                    <Descriptions.Item label={t("columns.messageId")}>{e.messageId ?? "—"}</Descriptions.Item>
                    <Descriptions.Item label={t("columns.eventType")}>{e.eventType}</Descriptions.Item>
                </Descriptions>
                {changes.length === 0 ? (
                    <Typography.Text type="secondary">{t("noChanges")}</Typography.Text>
                ) : (
                    <Table
                        size="small"
                        pagination={false}
                        rowKey="field"
                        dataSource={changes.map(([field, c]) => ({ field, from: shown(c?.from), to: shown(c?.to) }))}
                        columns={[
                            { title: t("changes.field"), dataIndex: "field" },
                            { title: t("changes.from"), dataIndex: "from" },
                            { title: t("changes.to"), dataIndex: "to" },
                        ]}
                    />
                )}
            </Space>
        );
    };

    return (
        <>
            <Form<FilterForm>
                form={form}
                layout="inline"
                style={{ marginBottom: 16, rowGap: 8 }}
                onValuesChange={searchAsYouType.schedule}
                onFinish={(v) => {
                    searchAsYouType.cancel();
                    void fetchEvents(toFilters(v), 0, pagination.pageSize);
                }}
            >
                <Form.Item name="partnerAs2Name">
                    <Input allowClear aria-label={t("filters.partner")} placeholder={t("filters.partner")} style={{ width: 180 }} />
                </Form.Item>
                <Form.Item name="eventType">
                    <Select
                        allowClear
                        showSearch
                        aria-label={t("filters.eventType")}
                        prefix={<span className="select-prefix-label">{t("filters.eventType")}</span>}
                        placeholder={tc("filters.any")}
                        style={{ width: 290 }}
                        options={eventTypes.map((v) => ({ value: v, label: typeLabel(v) }))}
                    />
                </Form.Item>
                <Form.Item name="status">
                    <Select
                        allowClear
                        aria-label={t("filters.status")}
                        prefix={<span className="select-prefix-label">{t("filters.status")}</span>}
                        placeholder={tc("filters.any")}
                        style={{ width: 200 }}
                        options={(["SUCCESS", "FAILURE"] as const).map((v) => ({ value: v, label: t(`status.${v}`) }))}
                    />
                </Form.Item>
                <Form.Item name="actor">
                    <Input allowClear aria-label={t("filters.actor")} placeholder={t("filters.actor")} style={{ width: 150 }} />
                </Form.Item>
                <Form.Item name="messageId">
                    <Input allowClear aria-label={t("filters.messageId")} placeholder={t("filters.messageId")} style={{ width: 220 }} />
                </Form.Item>
                <Form.Item name="range">
                    <DatePicker.RangePicker allowEmpty={[true, true]} placeholder={[t("filters.from"), t("filters.to")]} />
                </Form.Item>
                <Space>
                    <Button type="primary" htmlType="submit" icon={<SearchOutlined />}>
                        {t("filters.search")}
                    </Button>
                    <Button onClick={clearFilters}>
                        {t("filters.clear")}
                    </Button>
                    <Button icon={<DownloadOutlined />} onClick={() => void onExport()}>
                        {t("export")}
                    </Button>
                </Space>
            </Form>
            {error && <Typography.Text type="danger">{error}</Typography.Text>}
            <Table<AuditEvent>
                rowKey="id"
                columns={columns}
                dataSource={events}
                {...tableStates(
                    loading,
                    events.length,
                    <EmptyState message={t("empty")} actionLabel={t("filters.clear")} onAction={clearFilters} />,
                )}
                expandable={{ expandedRowRender: expanded }}
                scroll={{ x: true }}
                pagination={{
                    current: pagination.current,
                    pageSize: pagination.pageSize,
                    total: pagination.total,
                    showSizeChanger: true,
                    onChange: (page, size) => void fetchEvents(undefined, page - 1, size),
                }}
            />
        </>
    );
}
