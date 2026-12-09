import { ReloadOutlined } from "@ant-design/icons";
import { Button, Space } from "antd";
import { useTranslation } from "react-i18next";
import StatusIndicator from "./StatusIndicator";

/**
 * Estado "no se pudo consultar", distinto del vacío: una consulta que falló no equivale a "no hay datos"
 * (HU-25, AS2-147; AS2-145, H01).
 */
export default function UnavailableState({ detail, onRetry }: Readonly<{ detail?: string; onRetry?: () => void }>) {
    const { t } = useTranslation("common");
    return (
        <Space direction="vertical" align="center" className="unavailable-state" data-testid="unavailable-state">
            <StatusIndicator level="error" label={t("unavailable.title")} hint={detail} />
            {onRetry && (
                <Button size="small" icon={<ReloadOutlined />} onClick={onRetry}>
                    {t("unavailable.retry")}
                </Button>
            )}
        </Space>
    );
}
