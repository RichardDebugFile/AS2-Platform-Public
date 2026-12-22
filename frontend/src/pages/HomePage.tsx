import { CheckCircleOutlined, CloseCircleOutlined, FileTextOutlined, ReloadOutlined, RiseOutlined } from "@ant-design/icons";
import { Alert, Button, Card, Col, DatePicker, Empty, List, Row, Select, Space, Statistic, Table, Typography } from "antd";
import type { ColumnsType } from "antd/es/table";
import dayjs, { type Dayjs } from "dayjs";
import { lazy, Suspense, useCallback, useEffect, useMemo, useState } from "react";
import { useTranslation } from "react-i18next";
import { useLocation } from "react-router-dom";
import type { DeniedState } from "../routes/RequireRole";
import { dashboardApi, type DashboardFilter, type DashboardOverview, type PartnerTraffic } from "../service/dashboardApi";
import { DIRECTIONS, type Direction } from "../service/documentsApi";
import { useAuthStore } from "../store/authStore";
import UnavailableState from "../components/UnavailableState";
import { kpiValue, previousPeriod, sourcesUnavailable, variation, x12TypeLabel } from "./home/homeView";
import AttentionStrip from "./home/AttentionStrip";
import { useColors } from "../hooks/useColors";
import OutcomeBar from "./home/OutcomeBar";
import SystemStatusCard from "./home/SystemStatusCard";

/** La biblioteca de graficos va en su propio archivo: solo se descarga al abrir Inicio. */
const TrafficByDayChart = lazy(() => import("./home/TrafficByDayChart"));

/** Dias que muestra el tablero al abrirse (el de hoy incluido). */
export const DEFAULT_DAYS = 30;

type Range = [Dayjs, Dayjs];

interface Filters {
    range: Range;
    direction?: Direction;
    partner?: string;
}

const defaultRange = (): Range => [dayjs().subtract(DEFAULT_DAYS - 1, "day").startOf("day"), dayjs().startOf("day")];

function toApi(f: Filters): DashboardFilter {
    return {
        from: f.range[0].format("YYYY-MM-DD"),
        to: f.range[1].format("YYYY-MM-DD"),
        direction: f.direction,
        partner: f.partner,
    };
}

/** Inicio (HU-20, AS2-99): cifras del rango, resultado, trafico por dia y por socio, y salud del sistema. */
export default function HomePage() {
    const { t, i18n } = useTranslation("common");
    const color = useColors();
    const { t: td } = useTranslation("documents");
    const user = useAuthStore((s) => s.user);
    const roles = (user?.roles ?? []).map((r) => t(`roles.${r}`)).join(", ");
    const denied = (useLocation().state as DeniedState | null)?.denied;
    const [filters, setFilters] = useState<Filters>(() => ({ range: defaultRange() }));
    const [overview, setOverview] = useState<DashboardOverview | null>(null);
    const [previous, setPrevious] = useState<DashboardOverview["documents"]>(null);
    const [error, setError] = useState<string | null>(null);
    const [loading, setLoading] = useState(true);
    const [revision, setRevision] = useState(0);
    const data = overview?.documents;

    const load = useCallback((f: Filters) => {
        setFilters(f);
        setLoading(true);
        setRevision(value => value + 1);
    }, []);

    useEffect(() => {
        let active = true;
        const current = toApi(filters);
        // Mismo filtro en el periodo anterior de igual duración: referencia para cada cifra (H19).
        const before = { ...current, ...previousPeriod(current.from!, current.to!) };
        void Promise.all([dashboardApi.overview(current), dashboardApi.overview(before)]).then(([result, prev]) => {
            if (!active) return;
            setLoading(false);
            setOverview(result.ok ? result.data : null);
            setPrevious(prev.ok ? prev.data.documents : null);
            setError(result.ok ? null : result.error.message);
        });
        return () => { active = false; };
    }, [filters, revision]);

    const nf = useMemo(() => new Intl.NumberFormat(i18n.language), [i18n.language]);
    const unavailable = overview?.unavailable ?? [];
    const partnerOptions = (overview?.directory?.partners ?? []).map(name => ({ value: name, label: name }));

    const columns: ColumnsType<PartnerTraffic> = [
        { title: t("home.byPartner.partner"), dataIndex: "partner", render: (v: string) => <span className="nowrap">{v}</span> },
        { title: t("home.byPartner.inbound"), dataIndex: "inbound", align: "right", render: (v: number) => nf.format(v) },
        { title: t("home.byPartner.outbound"), dataIndex: "outbound", align: "right", render: (v: number) => nf.format(v) },
        { title: t("home.byPartner.ok"), dataIndex: "ok", align: "right", render: (v: number) => nf.format(v) },
        { title: t("home.byPartner.failed"), dataIndex: "failed", align: "right", render: (v: number) => nf.format(v) },
        { title: t("home.byPartner.total"), dataIndex: "total", align: "right", render: (v: number) => <strong>{nf.format(v)}</strong> },
    ];

    const { docs: docsUnavailable, partners: partnersUnavailable } = sourcesUnavailable(loading, error, unavailable);
    const retry = () => load(filters);
    const kpi = (value: number | undefined) => kpiValue(docsUnavailable, value);
    const empty = !loading && !docsUnavailable && !data?.total;
    /** "+3 frente al periodo anterior"; en la tasa, en puntos. Sin dato anterior no se muestra. */
    const change = (current: number | null | undefined, before: number | null | undefined, points = false) => {
        const d = docsUnavailable ? null : variation(current, before);
        if (d === null) return null;
        const sign = d > 0 ? "+" : "";
        const key = d === 0 ? "home.kpi.same" : points ? "home.kpi.changePoints" : "home.kpi.change";
        return (
            <Typography.Text type="secondary" style={{ fontSize: 12, display: "block" }} data-testid="kpi-change">
                {t(key, { value: `${sign}${nf.format(d)}` })}
            </Typography.Text>
        );
    };
    const typeName = (code: string) => x12TypeLabel(code, t(`x12Types.${code}`, { defaultValue: "" }));

    return (
        <Space direction="vertical" size="middle" style={{ width: "100%" }}>
            {denied && <Alert type="warning" showIcon closable message={t("home.denied", { path: denied })} />}
            <div>
                <Typography.Title level={3} style={{ marginTop: 0, marginBottom: 4 }}>
                    {t("home.welcome", { name: user?.username ?? "" })}
                </Typography.Title>
                <Typography.Text type="secondary">
                    {t("home.intro")} {t("home.role", { roles })}
                </Typography.Text>
            </div>

            <AttentionStrip
                overview={overview}
                loading={loading}
                docsUnavailable={docsUnavailable}
                partnersUnavailable={partnersUnavailable}
            />

            <Card size="small">
                <Space wrap size="middle" align="end">
                    <div>
                        <label className="filter-label" htmlFor="home-range">
                            {t("home.filters.range")}
                        </label>
                        <DatePicker.RangePicker
                            id="home-range"
                            value={filters.range}
                            allowClear={false}
                            disabledDate={(d) => d.isAfter(dayjs(), "day")}
                            onChange={(v) => {
                                if (v?.[0] && v[1]) load({ ...filters, range: [v[0], v[1]] });
                            }}
                        />
                    </div>
                    <div>
                        <label className="filter-label" htmlFor="home-direction">
                            {t("home.filters.direction")}
                        </label>
                        <Select<Direction>
                            id="home-direction"
                            allowClear
                            placeholder={t("home.filters.all")}
                            style={{ width: 150 }}
                            value={filters.direction}
                            options={DIRECTIONS.map((d) => ({ value: d, label: td(`repository.direction.${d}`) }))}
                            onChange={(v) => load({ ...filters, direction: v })}
                        />
                    </div>
                    <div>
                        <label className="filter-label" htmlFor="home-partner">
                            {t("home.filters.partner")}
                        </label>
                        <Select<string>
                            id="home-partner"
                            allowClear
                            showSearch
                            placeholder={t("home.filters.all")}
                            style={{ width: 200 }}
                            value={filters.partner}
                            options={partnerOptions}
                            onChange={(v) => load({ ...filters, partner: v })}
                        />
                    </div>
                    <Space>
                        <Button icon={<ReloadOutlined />} onClick={() => load(filters)} loading={loading}>
                            {t("home.filters.refresh")}
                        </Button>
                        <Button onClick={() => load({ range: defaultRange() })}>{t("home.filters.clear")}</Button>
                        <Button href={dashboardApi.report(toApi(filters))} download>{t("home.report.download")}</Button>
                    </Space>
                </Space>
            </Card>

            {error && <Alert type="error" showIcon message={t("home.error", { message: error })} />}
            {unavailable.length > 0 && <Alert type="warning" showIcon
                message={t("home.partial", { sources: unavailable.map(source => t(`home.sources.${source}`)).join(", ") })} />}

            <Row gutter={[12, 12]}>
                <Col xs={12} lg={6}>
                    <Card size="small" className="kpi-card">
                        <Statistic
                            title={t("home.kpi.total")}
                            value={kpi(data?.total)}
                            loading={loading && !data}
                            formatter={(v) => typeof v === "number" ? nf.format(v) : v}
                            prefix={<FileTextOutlined style={{ color: color.primary }} />}
                        />
                        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                            {docsUnavailable ? "" : t("home.kpi.detail", { inProgress: data?.inProgress ?? 0, duplicates: data?.duplicates ?? 0 })}
                        </Typography.Text>
                        {change(data?.total, previous?.total)}
                    </Card>
                </Col>
                <Col xs={12} lg={6}>
                    <Card size="small" className="kpi-card">
                        <Statistic
                            title={t("home.kpi.ok")}
                            value={kpi(data?.ok)}
                            loading={loading && !data}
                            formatter={(v) => typeof v === "number" ? nf.format(v) : v}
                            prefix={<CheckCircleOutlined style={{ color: color.success }} />}
                        />
                        {change(data?.ok, previous?.ok)}
                    </Card>
                </Col>
                <Col xs={12} lg={6}>
                    <Card size="small" className="kpi-card">
                        <Statistic
                            title={t("home.kpi.failed")}
                            value={kpi(data?.failed)}
                            loading={loading && !data}
                            formatter={(v) => typeof v === "number" ? nf.format(v) : v}
                            prefix={<CloseCircleOutlined style={{ color: color.error }} />}
                        />
                        {change(data?.failed, previous?.failed)}
                    </Card>
                </Col>
                <Col xs={12} lg={6}>
                    <Card size="small" className="kpi-card">
                        <Statistic
                            title={t("home.kpi.successRate")}
                            value={data?.successRate ?? "—"}
                            loading={loading && !data}
                            formatter={(v) => (typeof v === "number" ? nf.format(v) : v)}
                            suffix={data?.successRate == null ? undefined : "%"}
                            prefix={<RiseOutlined style={{ color: color.textSecondary }} />}
                        />
                        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                            {data?.successRate == null ? t("home.kpi.noRate") : t("home.kpi.rateHint")}
                        </Typography.Text>
                        {change(data?.successRate, previous?.successRate, true)}
                    </Card>
                </Col>
            </Row>

            <Row gutter={[12, 12]}>
                <Col xs={24} xl={16}>
                    <Card size="small" title={t("home.byDay.title")}>
                        {docsUnavailable && <UnavailableState detail={error ?? undefined} onRetry={retry} />}
                        {!docsUnavailable && empty && <Empty description={t("home.empty")} />}
                        {!docsUnavailable && !empty && (
                            <Suspense fallback={<div className="chart-box" />}>
                                <TrafficByDayChart days={data?.byDay ?? []} />
                            </Suspense>
                        )}
                    </Card>
                </Col>
                <Col xs={24} xl={8}>
                    <Card size="small" title={t("home.outcome.title")}>
                        {docsUnavailable && <UnavailableState onRetry={retry} />}
                        {!docsUnavailable && (data && !empty ? <OutcomeBar data={data} /> : <Empty description={t("home.empty")} />)}
                    </Card>
                </Col>
            </Row>

            <Row gutter={[12, 12]}>
                <Col xs={24}>
                    <Card size="small" title={t("home.report.title")}>
                        {!docsUnavailable && (
                            <Typography.Text>{t("home.report.results", {
                                inbound: data ? (data.byDirection.INBOUND ?? 0) : "-",
                                outbound: data ? (data.byDirection.OUTBOUND ?? 0) : "-",
                                rate: data?.mdnRate == null ? t("home.report.noRate") : `${nf.format(data.mdnRate)} %`,
                            })}</Typography.Text>
                        )}
                        <List size="small" dataSource={Object.entries(data?.byType ?? {})}
                            locale={{ emptyText: docsUnavailable ? <UnavailableState /> : t("home.empty") }}
                            renderItem={([type, count]) => <List.Item>{typeName(type)} · {nf.format(count)}</List.Item>} />
                    </Card>
                </Col>
            </Row>

            <Row gutter={[12, 12]}>
                <Col xs={24} xl={16}>
                    <Card size="small" title={t("home.byPartner.title")}>
                        <Table<PartnerTraffic>
                            size="small"
                            rowKey="partner"
                            columns={columns}
                            dataSource={data?.byPartner ?? []}
                            loading={loading}
                            pagination={{ pageSize: 8, hideOnSinglePage: true }}
                            locale={{ emptyText: docsUnavailable ? <UnavailableState /> : <Empty description={t("home.empty")} /> }}
                            scroll={{ x: true }}
                        />
                    </Card>
                </Col>
                <Col xs={24} xl={8}>
                    <SystemStatusCard />
                </Col>
            </Row>
        </Space>
    );
}
