import { Card, List, Space, Typography } from "antd";
import { useTranslation } from "react-i18next";
import { Link } from "react-router-dom";
import StatusIndicator from "../../components/StatusIndicator";
import UnavailableState from "../../components/UnavailableState";
import type { DashboardOverview } from "../../service/dashboardApi";
import { formatDateTime } from "../../utils/dateTime";

/** Cuántos errores se listan; el resto se ve en Documentos. */
export const MAX_ERRORS = 5;

interface Props {
    overview: DashboardOverview | null;
    loading: boolean;
    docsUnavailable: boolean;
    partnersUnavailable: boolean;
}

/**
 * Franja "Requiere atención" (HU-25, AS2-149, H08): lo primero que se lee en Inicio son los documentos con
 * error, cada uno enlazado a su detalle, y los certificados por caducar. Sin nada pendiente lo dice.
 */
export default function AttentionStrip({ overview, loading, docsUnavailable, partnersUnavailable }: Readonly<Props>) {
    const { t, i18n } = useTranslation("common");
    const { t: td } = useTranslation("documents");
    const { t: tp } = useTranslation("partners");
    const errors = overview?.documents?.recentErrors ?? [];
    const expiring = overview?.directory?.expiring ?? [];
    const failed = overview?.documents?.failed ?? 0;
    const count = errors.length + expiring.length;

    let body;
    if (loading && !overview) {
        body = null;
    } else if (count === 0 && !docsUnavailable && !partnersUnavailable) {
        body = <StatusIndicator level="ok" label={t("home.attention.none")} />;
    } else {
        body = (
            <Space direction="vertical" style={{ width: "100%" }}>
                {docsUnavailable && <UnavailableState detail={t("home.attention.docsUnavailable")} />}
                {partnersUnavailable && <UnavailableState detail={t("home.expiring.unavailable")} />}
                {errors.length > 0 && (
                    <List
                        size="small"
                        rowKey="id"
                        dataSource={errors.slice(0, MAX_ERRORS)}
                        renderItem={(e) => (
                            <List.Item>
                                <Link to={`/documents?doc=${encodeURIComponent(e.id)}`} className="attention-link">
                                    <StatusIndicator level="error" label={td(`repository.status.${e.status}`)} />
                                    <span>
                                        {e.partner} · {e.type} · {formatDateTime(e.createdAt, i18n.language)}
                                    </span>
                                </Link>
                            </List.Item>
                        )}
                    />
                )}
                {failed > Math.min(errors.length, MAX_ERRORS) && (
                    <Link to="/documents">{t("home.attention.moreErrors", { count: failed })}</Link>
                )}
                {expiring.length > 0 && (
                    <List
                        size="small"
                        dataSource={expiring}
                        renderItem={(c) => (
                            <List.Item>
                                <Link to="/partners" className="attention-link">
                                    <StatusIndicator level="warning" label={t("home.attention.expiringLabel")} />
                                    <span>
                                        {t("home.expiring.item", {
                                            ...c,
                                            usage: tp(`certificates.usages.${c.usage}`, { defaultValue: c.usage }),
                                        })}
                                    </span>
                                </Link>
                            </List.Item>
                        )}
                    />
                )}
            </Space>
        );
    }

    return (
        <Card
            size="small"
            className={count > 0 ? "attention-strip attention-strip-active" : "attention-strip"}
            loading={loading && !overview}
            title={
                <Typography.Text strong>
                    {count > 0 ? t("home.attention.title", { count }) : t("home.attention.titleNone")}
                </Typography.Text>
            }
        >
            {body}
        </Card>
    );
}
