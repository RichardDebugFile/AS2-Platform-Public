import { ReloadOutlined } from "@ant-design/icons";
import { Alert, Badge, Button, Card, List, Typography } from "antd";
import { useTranslation } from "react-i18next";
import type { ServiceStatus } from "../../service/dashboardApi";
import { useSystemStatus } from "../../store/systemStatusStore";
import { formatDateTime } from "../../utils/dateTime";
import { healthLevel, KNOWN_HEALTH } from "../system/serviceHealth";

/** Estado del sistema (HU-20): un renglon por servicio, con su latencia. */
export default function SystemStatusCard() {
    const { t, i18n } = useTranslation("common");
    const { data, error, loading, refresh } = useSystemStatus();

    const label = (s: ServiceStatus) => (KNOWN_HEALTH.has(s.status) ? t(`home.system.status.${s.status}`) : s.status);

    return (
        <Card
            size="small"
            title={t("home.system.title")}
            extra={
                <Button size="small" icon={<ReloadOutlined />} loading={loading} onClick={() => void refresh(true)}>
                    {t("home.system.refresh")}
                </Button>
            }
        >
            {error && <Alert type="error" showIcon message={t("home.system.error", { message: error })} style={{ marginBottom: 8 }} />}
            <List<ServiceStatus>
                size="small"
                dataSource={Array.isArray(data?.services) ? data?.services : []}
                locale={{ emptyText: loading ? " " : t("home.system.empty") }}
                renderItem={(s) => (
                    <List.Item data-testid={`service-${s.service}`} className="service-row">
                        <Badge status={healthLevel(s.status)} text={<span className="mono-text">{s.service}</span>} />
                        <span className="service-state">
                            <Typography.Text type="secondary">{label(s)}</Typography.Text>
                            {/* La latencia del gateway es la de si mismo: no aporta. */}
                            {s.status === "UP" && s.latencyMs != null && s.service !== "gateway" && (
                                <Typography.Text type="secondary" className="mono-text service-latency">
                                    {t("home.system.latency", { ms: s.latencyMs })}
                                </Typography.Text>
                            )}
                        </span>
                    </List.Item>
                )}
            />
            {data?.checkedAt && (
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                    {t("home.system.checkedAt", { at: formatDateTime(data.checkedAt, i18n.language) })}
                </Typography.Text>
            )}
        </Card>
    );
}
