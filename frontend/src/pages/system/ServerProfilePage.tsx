import { Alert, Card, Descriptions, Skeleton, Space, Typography } from "antd";
import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import { as2Api, type PresentedCertificate, type ServerProfile } from "../../service/as2Api";
import { downloadCertificate, groupFingerprint } from "./certificateFormats";

export default function ServerProfilePage() {
    const { t } = useTranslation("common", { keyPrefix: "diagnostics" });
    const [profile, setProfile] = useState<ServerProfile>();
    const [tls, setTls] = useState<PresentedCertificate>();
    const [errors, setErrors] = useState<string[]>([]);
    const [loading, setLoading] = useState(true);

    useEffect(() => {
        let active = true;
        void Promise.all([as2Api.serverProfile(), as2Api.publicTls()]).then(([as2, publicTls]) => {
            if (!active) return;
            if (as2.ok) setProfile(as2.data);
            if (publicTls.ok) setTls(publicTls.data);
            setErrors([...(as2.ok ? [] : [as2.error.message]), ...(publicTls.ok ? [] : [publicTls.error.message])]);
            setLoading(false);
        });
        return () => { active = false; };
    }, []);

    function certificate(cert: PresentedCertificate, name: string) {
        const formats: Array<{ ext: string; label: string }> = [
            { ext: "cer", label: t("downloadCer") },
            { ext: "crt", label: t("downloadCrt") },
            { ext: "pem", label: t("downloadPem") },
        ];
        return <Descriptions bordered size="small" column={1} items={[
            { key: "subject", label: t("subject"), children: cert.subject },
            { key: "issuer", label: t("issuer"), children: cert.issuer },
            { key: "validFrom", label: t("validFrom"), children: new Date(cert.validFrom).toLocaleDateString() },
            { key: "expiry", label: t("expiry"), children: new Date(cert.validTo).toLocaleDateString() },
            { key: "fingerprint", label: t("fingerprint"), children: <Typography.Text copyable code>{groupFingerprint(cert.fingerprintSha256)}</Typography.Text> },
            { key: "download", label: t("download"), children: <Space wrap>
                {formats.map(f => <Typography.Link key={f.ext} onClick={() => downloadCertificate(cert.pem, `${name}.${f.ext}`)}>{f.label}</Typography.Link>)}
            </Space> },
        ]} />;
    }

    // Mientras carga, el esqueleto de las dos tarjetas en lugar de la pantalla en blanco (AS2-148).
    if (loading) {
        return <div data-testid="profile-skeleton" aria-busy="true">
            <Skeleton active paragraph={{ rows: 6 }} />
            <Skeleton active paragraph={{ rows: 4 }} />
        </div>;
    }

    return <Space direction="vertical" size="middle" style={{ width: "100%" }}>
            {errors.length > 0 && <Alert type="warning" showIcon message={errors.join(". ")} />}
            {profile && <Card title={t("as2Certificate")}>
                <Space direction="vertical" style={{ width: "100%" }}>
                    <Typography.Text copyable>{profile.as2Id}</Typography.Text>
                    <Typography.Text copyable>{profile.url}</Typography.Text>
                    {certificate(profile.certificate, "as2-public")}
                </Space>
            </Card>}
            {tls && <Card title={t("publicTls")}>{certificate(tls, "tls-public")}</Card>}
        </Space>;
}
