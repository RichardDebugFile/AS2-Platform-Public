import { Alert, Space, Typography } from "antd";
import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import { Link } from "react-router-dom";
import { documentStatusLevel } from "../../components/status";
import { dataService } from "../../service/dataService";
import type { EdiDocument } from "../../service/documentsApi";
import type { AuditEvent } from "../../store/auditStore";
import { formatDateTime } from "../../utils/dateTime";

interface Props {
    doc: EdiDocument;
}

/**
 * Excepción de un documento con error (HU-25, AS2-149, H09): lo primero del detalle dice qué falló, por
 * qué (el último evento fallido de la bitácora con ese Message-ID) y qué hacer, con el enlace a la bitácora.
 */
export default function DocumentException({ doc }: Readonly<Props>) {
    const { t, i18n } = useTranslation("documents");
    const { t: ta } = useTranslation("audit");
    const failed = documentStatusLevel(doc.status) === "error";
    const [event, setEvent] = useState<AuditEvent | null | undefined>(undefined);

    useEffect(() => {
        if (!failed || !doc.messageId) return;
        const q = new URLSearchParams({ messageId: doc.messageId, status: "FAILURE", page: "0", size: "1" });
        void dataService.get<{ content: AuditEvent[] }>(`/audit-logs?${q.toString()}`).then((res) => {
            setEvent(res.ok ? (res.data.content[0] ?? null) : null);
        });
    }, [failed, doc.messageId]);

    if (!failed) return null;

    const cause = event?.detail || doc.validationDetail;
    return (
        <Alert
            type="error"
            showIcon
            data-testid="document-exception"
            style={{ marginBottom: 12 }}
            message={t(`repository.status.${doc.status}`) + " · " + t(`repository.statusHint.${doc.status}`)}
            description={
                <Space direction="vertical" size={4}>
                    <span>
                        <Typography.Text strong>{t("repository.exception.cause")} </Typography.Text>
                        {cause ?? (event === undefined && doc.messageId ? t("repository.exception.loading") : t("repository.exception.noCause"))}
                    </span>
                    {event && (
                        <Typography.Text type="secondary">
                            {ta(`types.${event.eventType}`, { defaultValue: event.eventType })} ·{" "}
                            {formatDateTime(event.occurredAt, i18n.language)}
                        </Typography.Text>
                    )}
                    <span>
                        <Typography.Text strong>{t("repository.exception.next")} </Typography.Text>
                        {t(`repository.exception.actions.${doc.status}`, { defaultValue: t("repository.exception.actions.default") })}
                    </span>
                    {doc.messageId && (
                        <Link to={`/audit?messageId=${encodeURIComponent(doc.messageId)}`}>{t("repository.exception.audit")}</Link>
                    )}
                </Space>
            }
        />
    );
}
