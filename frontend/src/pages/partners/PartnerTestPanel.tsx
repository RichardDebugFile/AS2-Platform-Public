import { Alert, App, Button, Descriptions, Popconfirm, Space } from "antd";
import { useState } from "react";
import { useTranslation } from "react-i18next";
import { as2Api, type PartnerPing, type PresentedCertificate, type SendResult } from "../../service/as2Api";
import { useCertificatesStore } from "../../store/certificatesStore";
import type { Partner } from "../../store/partnersStore";

interface Props {
    partner: Partner;
    canEdit: boolean;
    isAdmin: boolean;
}

export default function PartnerTestPanel({ partner, canEdit, isAdmin }: Readonly<Props>) {
    const { t } = useTranslation("common", { keyPrefix: "diagnostics" });
    const { message } = App.useApp();
    const upload = useCertificatesStore((state) => state.upload);
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState<string>();
    const [ping, setPing] = useState<PartnerPing>();
    const [certs, setCerts] = useState<PresentedCertificate[]>();
    const [result, setResult] = useState<SendResult>();
    const production = partner.folderState === "PRODUCTION";

    async function run(action: () => Promise<void>) {
        setBusy(true);
        setError(undefined);
        try { await action(); } finally { setBusy(false); }
    }

    function probe() {
        return run(async () => {
            setPing(undefined);
            const response = await as2Api.ping(partner.as2Name);
            if (response.ok) setPing(response.data);
            else setError(response.error.message);
        });
    }

    function inspect() {
        return run(async () => {
            setCerts(undefined);
            const response = await as2Api.partnerTls(partner.as2Name);
            if (response.ok) setCerts(response.data);
            else setError(response.error.message);
        });
    }

    function send(confirm: boolean) {
        return run(async () => {
            setResult(undefined);
            const response = await as2Api.testPartner(partner.as2Name, confirm);
            if (response.ok) setResult(response.data);
            else setError(response.error.message);
        });
    }

    function trust(cert: PresentedCertificate) {
        return run(async () => {
            const file = new File([cert.pem], "socio-tls.pem", { type: "application/x-pem-file" });
            const response = await upload(partner.id, file, "SSL");
            if (response.ok) void message.success(t("uploaded"));
            else setError(response.message);
        });
    }

    return <Space direction="vertical" size="middle" style={{ width: "100%" }}>
        <Space wrap>
            <Button disabled={!canEdit || busy} onClick={() => void probe()}>{t("ping")}</Button>
            <Button disabled={busy} onClick={() => void inspect()}>{t("inspect")}</Button>
            {production ? <Popconfirm title={t("confirmProduction")} onConfirm={() => send(true)} disabled={!canEdit || !isAdmin || busy}>
                <Button disabled={!canEdit || !isAdmin || busy}>{t("testSend")}</Button>
            </Popconfirm> : <Button disabled={!canEdit || busy} onClick={() => void send(false)}>{t("testSend")}</Button>}
        </Space>
        {error && <Alert showIcon type="error" message={error} />}
        {ping && <Alert showIcon type={ping.reachable ? "success" : "error"}
            message={ping.reachable ? t("reachable", { code: ping.httpStatus, ms: ping.elapsedMs }) : t(`problems.${ping.problem}`)} />}
        {certs?.length === 0 && <Alert type="info" message={t("noTls")} />}
        {certs?.map((cert) => <Descriptions key={cert.fingerprintSha256} bordered size="small" column={1} items={[
            { key: "subject", label: t("subject"), children: cert.subject },
            { key: "issuer", label: t("issuer"), children: cert.issuer },
            { key: "expiry", label: t("expiry"), children: new Date(cert.validTo).toLocaleDateString() },
            { key: "fingerprint", label: t("fingerprint"), children: <span className="mono-wrap">{cert.fingerprintSha256}</span> },
            ...(canEdit ? [{ key: "upload", label: t("trust"), children: <Popconfirm title={t("confirmTrust")} onConfirm={() => trust(cert)}>
                <Button disabled={busy}>{t("trust")}</Button>
            </Popconfirm> }] : []),
        ]} />)}
        {result && <Alert type={result.status === "MDN_RECEIVED" ? "success" : "warning"} showIcon message={t("testResult")}
            description={<Space direction="vertical"><span className="mono-wrap">{result.messageId}</span>
                <span>{result.mdnDisposition ?? result.status}</span>{result.reason && <span>{result.reason}</span>}</Space>} />}
    </Space>;
}
