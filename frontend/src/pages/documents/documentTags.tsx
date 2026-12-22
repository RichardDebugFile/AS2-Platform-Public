import { Tag } from "antd";
import { useTranslation } from "react-i18next";
import StatusIndicator from "../../components/StatusIndicator";
import { documentStatusLevel } from "../../components/status";
import type { Direction, DocumentStatus } from "../../service/documentsApi";

/** Estado de un documento con el indicador único: texto del operador y el código técnico en el tooltip. */
export function StatusTag({ status }: Readonly<{ status: DocumentStatus }>) {
    const { t } = useTranslation("documents");
    return (
        <StatusIndicator
            level={documentStatusLevel(status)}
            label={t(`repository.status.${status}`, { defaultValue: status })}
            hint={t(`repository.statusHint.${status}`, { defaultValue: "" }) || undefined}
            code={status}
        />
    );
}

export function DirectionTag({ direction }: Readonly<{ direction: Direction }>) {
    const { t } = useTranslation("documents");
    return <Tag color={direction === "INBOUND" ? "geekblue" : "purple"}>{t(`repository.direction.${direction}`)}</Tag>;
}
