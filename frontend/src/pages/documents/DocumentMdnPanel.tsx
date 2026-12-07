import { Alert, Button, Descriptions, Space, Spin } from "antd";
import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import StatusIndicator from "../../components/StatusIndicator";
import { documentsApi, type DocumentMdn } from "../../service/documentsApi";

export default function DocumentMdnPanel({ id }: Readonly<{ id: string }>) {
    const { t } = useTranslation("documents", { keyPrefix: "mdn" });
    const [mdn, setMdn] = useState<DocumentMdn>();
    const [error, setError] = useState<{ status: number; message: string }>();
    useEffect(() => {
        let active = true;
        void documentsApi.mdn(id).then((res) => {
            if (!active) return;
            if (res.ok) setMdn(res.data);
            else setError(res.error);
        });
        return () => { active = false; };
    }, [id]);
    if (error) return <Alert showIcon type={error.status === 404 ? "info" : "error"}
        message={error.status === 404 ? t("missing") : error.message} />;
    if (!mdn) return <Spin />;

    const yesNo = (value: boolean | null) => {
        if (value === null) return t("unknown");
        return t(value ? "yes" : "no");
    };
    const title = mdn.direction === "INBOUND" ? t("emitted") : t("received");
    const processed = /(?:^|;\s*)processed(?:$|\/warning:)/i.test(mdn.disposition);
    return <Space direction="vertical" style={{ width: "100%" }}>
        <Descriptions title={title} bordered column={1} size="small" items={[
            { key: "disposition", label: t("disposition"), children: <StatusIndicator level={processed ? "ok" : "error"} label={t(processed ? "dispositionOk" : "dispositionError")} code={mdn.disposition} /> },
            { key: "mode", label: t("mode"), children: mdn.deliveryMode ?? t("unknown") },
            { key: "expected", label: t("expected"), children: <span className="mono-wrap">{mdn.expectedMic ?? t("unknown")}</span> },
            { key: "actual", label: t("actual"), children: <span className="mono-wrap">{mdn.receivedMic ?? t("unknown")}</span> },
            { key: "match", label: t("match"), children: yesNo(mdn.micMatches) },
            { key: "signature", label: t("signature"), children: yesNo(mdn.signatureValid) },
            ...(mdn.direction === "INBOUND" && mdn.deliveryMode === "ASYNC"
                ? [{ key: "delivery", label: t("delivery"), children: yesNo(mdn.deliverySucceeded) }] : []),
        ]} />
        <Button href={documentsApi.mdnDownload(id)}>{t("download")}</Button>
    </Space>;
}
