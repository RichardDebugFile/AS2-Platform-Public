import { PlusOutlined, SearchOutlined } from "@ant-design/icons";
import { Alert, Button, Card, Col, DatePicker, Form, Input, Row, Select, Space, Statistic, Table, Tag, Typography } from "antd";
import type { ColumnsType } from "antd/es/table";
import type { Dayjs } from "dayjs";
import { useCallback, useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import { useSearchParams } from "react-router-dom";
import {
    DIRECTIONS,
    DOCUMENT_STATUSES,
    FAILED_STATUSES,
    documentsApi,
    type Direction,
    type DocumentFilter,
    type DocumentStats,
    type DocumentStatus,
    type EdiDocument,
    type Page,
} from "../../service/documentsApi";
import type { ApiResponse } from "../../service/dataService";
import { X12_TYPES } from "../../service/x12Api";
import { useSearchAsYouType } from "../../hooks/useSearchAsYouType";
import { formatDateTime } from "../../utils/dateTime";
import DocumentDrawer from "./DocumentDrawer";
import { DirectionTag, StatusTag } from "./documentTags";
import IngestModal from "./IngestModal";
import StatusIndicator from "../../components/StatusIndicator";
import UnavailableState from "../../components/UnavailableState";
import EmptyState from "../../components/EmptyState";
import { tableStates } from "../../components/tableStates";
import { copyNeedsAttention } from "../../components/status";

interface Props {
    canEdit: boolean;
    canDelete: boolean;
    onOpenInViewer: (text: string) => void;
    /** Documento que llega del generador para registrarlo. */
    pending: { content: string; direction: Direction } | null;
    onPendingHandled: () => void;
}

interface FilterForm {
    partner?: string;
    direction?: Direction;
    type?: string;
    status?: DocumentStatus;
    mdn?: NonNullable<DocumentFilter["mdn"]>;
    messageId?: string;
    isa?: string;
    range?: [Dayjs | null, Dayjs | null] | null;
}

function toFilter(v: FilterForm): DocumentFilter {
    const { range, ...rest } = v;
    return {
        ...rest,
        from: range?.[0]?.format("YYYY-MM-DD"),
        to: range?.[1]?.format("YYYY-MM-DD"),
    };
}

interface Fetched {
    page: ApiResponse<Page<EdiDocument>>;
    stats: DocumentStats | null;
    current: number;
    pageSize: number;
}

async function fetchPage(f: DocumentFilter, current: number, pageSize: number): Promise<Fetched> {
    const [page, stats] = await Promise.all([documentsApi.search(f, current - 1, pageSize), documentsApi.stats()]);
    return { page, stats: stats.ok ? stats.data : null, current, pageSize };
}

function sum(values: Record<string, number> | undefined, keep: (k: string) => boolean = () => true): number {
    return Object.entries(values ?? {})
        .filter(([k]) => keep(k))
        .reduce((acc, [, n]) => acc + n, 0);
}

/** Repositorio de documentos (HU-14): estadisticas, busqueda con filtros, detalle y registro manual. */
export default function RepositoryPanel({ canEdit, canDelete, onOpenInViewer, pending, onPendingHandled }: Readonly<Props>) {
    const { t, i18n } = useTranslation("documents");
    const { t: tc } = useTranslation("common");
    const [form] = Form.useForm<FilterForm>();
    const searchAsYouType = useSearchAsYouType(form);
    const [filter, setFilter] = useState<DocumentFilter>({});
    const [page, setPage] = useState({ current: 1, pageSize: 20, total: 0 });
    const [rows, setRows] = useState<EdiDocument[]>([]);
    const [loading, setLoading] = useState(true);
    const [error, setError] = useState<string | null>(null);
    const [stats, setStats] = useState<DocumentStats | null>(null);
    const [selected, setSelected] = useState<EdiDocument | null>(null);
    const [uploading, setUploading] = useState(false);

    const apply = useCallback((r: Fetched) => {
        setLoading(false);
        setStats(r.stats);
        if (!r.page.ok) {
            // Sin filas viejas: la tabla muestra "no se pudo consultar" en vez de datos que ya no son ciertos.
            setRows([]);
            setError(r.page.error.message);
            return;
        }
        setError(null);
        setRows(r.page.data.content);
        setPage({ current: r.current, pageSize: r.pageSize, total: r.page.data.totalElements });
    }, []);

    const load = (f: DocumentFilter, current: number, pageSize: number) => {
        setLoading(true);
        void fetchPage(f, current, pageSize).then(apply);
    };

    useEffect(() => {
        void fetchPage({}, 1, 20).then(apply);
    }, [apply]);

    // ?doc= abre el detalle de un documento, p. ej. desde "Requiere atención" en Inicio (AS2-149, H08).
    const [params] = useSearchParams();
    const linked = params.get("doc");
    useEffect(() => {
        if (!linked) return;
        void documentsApi.get(linked).then((res) => {
            if (res.ok) setSelected(res.data);
        });
    }, [linked]);

    const reload = () => load(filter, page.current, page.pageSize);

    const clearFilters = () => {
        searchAsYouType.cancel();
        form.resetFields();
        setFilter({});
        load({}, 1, page.pageSize);
    };

    // Sin documentos: con filtros se ofrece quitarlos; sin filtros, registrar el primero (AS2-148).
    const filtered = Object.values(filter).some((v) => v !== undefined && v !== null && v !== "");
    let emptyState = <EmptyState message={t("repository.emptyNone")} />;
    if (filtered) {
        emptyState = (
            <EmptyState message={t("repository.empty")} actionLabel={t("repository.filters.clear")} onAction={clearFilters} />
        );
    } else if (canEdit) {
        emptyState = (
            <EmptyState
                message={t("repository.emptyNone")}
                actionLabel={t("repository.upload.open")}
                actionIcon={<PlusOutlined />}
                onAction={() => setUploading(true)}
            />
        );
    }
    const when = (iso: string) => formatDateTime(iso, i18n.language);

    const columns: ColumnsType<EdiDocument> = [
        { title: t("repository.columns.createdAt"), dataIndex: "createdAt", width: 190, render: (v: string) => <span className="nowrap">{when(v)}</span> },
        { title: t("repository.columns.direction"), dataIndex: "direction", render: (v: Direction) => <DirectionTag direction={v} /> },
        { title: t("repository.columns.partner"), dataIndex: "partnerAs2Name", render: (v: string) => <span className="nowrap">{v}</span> },
        { title: t("repository.columns.type"), dataIndex: "typeCode", render: (v: string) => <Tag className="mono-text">{v}</Tag> },
        { title: t("repository.columns.isa"), dataIndex: "isaControl", render: (v: string | null) => <span className="mono-text">{v ?? "—"}</span> },
        { title: t("repository.columns.status"), dataIndex: "status", render: (v: DocumentStatus) => <StatusTag status={v} /> },
        {
            title: t("repository.columns.copy"),
            dataIndex: "partnerCopyStatus",
            render: (v: EdiDocument["partnerCopyStatus"]) => {
                if (!v) return "—";
                const label = t(`repository.copy.${v}`);
                return copyNeedsAttention(v)
                    ? <StatusIndicator level="warning" label={label} />
                    : <Typography.Text type="secondary" className="nowrap">{label}</Typography.Text>;
            },
        },
        { title: t("repository.columns.size"), dataIndex: "sizeBytes", align: "right", render: (v: number) => `${v} B` },
    ];

    return (
        <Space direction="vertical" size="middle" style={{ width: "100%" }}>
            <Typography.Paragraph type="secondary" style={{ margin: 0 }}>
                {t("repository.intro")}
            </Typography.Paragraph>

            <Row gutter={[12, 12]}>
                <Col xs={12} md={6}>
                    <Card size="small">
                        <Statistic title={t("repository.stats.total")} value={stats ? stats.total : "—"} />
                    </Card>
                </Col>
                <Col xs={12} md={6}>
                    <Card size="small">
                        <Statistic
                            title={t("repository.stats.lastDays")}
                            value={stats ? stats.lastDays.reduce((acc, d) => acc + d.count, 0) : "—"}
                        />
                    </Card>
                </Col>
                <Col xs={12} md={6}>
                    <Card size="small">
                        <Statistic
                            title={t("repository.stats.failed")}
                            value={stats ? sum(stats.byStatus, (k) => FAILED_STATUSES.has(k as DocumentStatus)) : "—"}
                        />
                    </Card>
                </Col>
                <Col xs={12} md={6}>
                    <Card size="small">
                        <Statistic
                            title={t("repository.stats.inOut")}
                            value={stats ? `${stats.byDirection.INBOUND ?? 0} / ${stats.byDirection.OUTBOUND ?? 0}` : "—"}
                        />
                    </Card>
                </Col>
            </Row>

            <Form<FilterForm>
                form={form}
                layout="inline"
                style={{ rowGap: 8 }}
                onValuesChange={searchAsYouType.schedule}
                onFinish={(v) => {
                    searchAsYouType.cancel();
                    const f = toFilter(v);
                    setFilter(f);
                    load(f, 1, page.pageSize);
                }}
            >
                <Form.Item name="partner">
                    <Input allowClear aria-label={t("repository.filters.partner")} placeholder={t("repository.filters.partner")} style={{ width: 160 }} />
                </Form.Item>
                <Form.Item name="direction">
                    <Select
                        allowClear
                        aria-label={t("repository.filters.direction")}
                        prefix={<span className="select-prefix-label">{t("repository.filters.direction")}</span>}
                        placeholder={tc("filters.any")}
                        style={{ width: 200 }}
                        options={DIRECTIONS.map((d) => ({ value: d, label: t(`repository.direction.${d}`) }))}
                    />
                </Form.Item>
                <Form.Item name="type">
                    <Select
                        allowClear
                        aria-label={t("repository.filters.type")}
                        prefix={<span className="select-prefix-label">{t("repository.filters.type")}</span>}
                        placeholder={tc("filters.any")}
                        style={{ width: 160 }}
                        options={X12_TYPES.map((v) => ({ value: v, label: v }))}
                    />
                </Form.Item>
                <Form.Item name="status">
                    <Select
                        allowClear
                        aria-label={t("repository.filters.status")}
                        prefix={<span className="select-prefix-label">{t("repository.filters.status")}</span>}
                        placeholder={tc("filters.any")}
                        style={{ width: 230 }}
                        options={DOCUMENT_STATUSES.map((s) => ({ value: s, label: t(`repository.status.${s}`) }))}
                    />
                </Form.Item>
                <Form.Item name="mdn">
                    <Select allowClear aria-label={t("mdn.filter")}
                        prefix={<span className="select-prefix-label">{t("mdn.filter")}</span>}
                        placeholder={tc("filters.any")} style={{ width: 240 }}
                        options={["MISSING", "ERROR", "PRESENT"].map((value) => ({
                            value, label: t(`mdn.filters.${value}`),
                        }))} />
                </Form.Item>
                <Form.Item name="messageId">
                    <Input allowClear aria-label={t("repository.filters.messageId")} placeholder={t("repository.filters.messageId")} style={{ width: 200 }} />
                </Form.Item>
                <Form.Item name="isa">
                    <Input allowClear aria-label={t("repository.filters.isa")} placeholder={t("repository.filters.isa")} style={{ width: 130 }} />
                </Form.Item>
                <Form.Item name="range">
                    <DatePicker.RangePicker
                        allowEmpty={[true, true]}
                        placeholder={[t("repository.filters.from"), t("repository.filters.to")]}
                    />
                </Form.Item>
                <Space wrap>
                    <Button type="primary" htmlType="submit" icon={<SearchOutlined />}>
                        {t("repository.filters.search")}
                    </Button>
                    <Button onClick={clearFilters}>
                        {t("repository.filters.clear")}
                    </Button>
                    {canEdit && (
                        <Button icon={<PlusOutlined />} onClick={() => setUploading(true)}>
                            {t("repository.upload.open")}
                        </Button>
                    )}
                </Space>
            </Form>

            {error && <Alert type="error" showIcon message={error} />}
            <Table<EdiDocument>
                rowKey="id"
                columns={columns}
                dataSource={rows}
                scroll={{ x: true }}
                {...tableStates(loading, rows.length, error ? <UnavailableState detail={error} onRetry={reload} /> : emptyState)}
                onRow={(r) => ({ onClick: () => setSelected(r), style: { cursor: "pointer" } })}
                pagination={{
                    current: page.current,
                    pageSize: page.pageSize,
                    total: page.total,
                    showSizeChanger: true,
                    onChange: (current, size) => load(filter, current, size),
                }}
            />

            <DocumentDrawer
                key={selected?.id ?? "none"}
                doc={selected}
                canSend={canEdit}
                canDelete={canDelete}
                onClose={() => setSelected(null)}
                onOpenInViewer={(text) => {
                    // El detalle se cierra: si no, queda encima del visor.
                    setSelected(null);
                    onOpenInViewer(text);
                }}
                onDeleted={() => {
                    setSelected(null);
                    reload();
                }}
            />
            {canEdit && (
                <IngestModal
                    open={uploading || pending !== null}
                    initial={pending}
                    onClose={() => {
                        setUploading(false);
                        onPendingHandled();
                    }}
                    onSaved={(doc) => {
                        setUploading(false);
                        onPendingHandled();
                        reload();
                        setSelected(doc);
                    }}
                />
            )}
        </Space>
    );
}
