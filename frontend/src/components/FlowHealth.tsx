import { Badge } from "antd";
import { useTranslation } from "react-i18next";
import { useSystemStatus } from "../store/systemStatusStore";

export default function FlowHealth() {
    const { t } = useTranslation("common", { keyPrefix: "home.flow" });
    const { data } = useSystemStatus();
    const flow = (Array.isArray(data?.services) ? data.services : [])
        .filter(service => ["as2-adapter", "documents-service", "partners-service"].includes(service.service));
    if (flow.some(service => service.status !== "UP")) return <Badge status="warning" text={t("down")} />;
    if (flow.length < 3) return <Badge status="default" text={t("unknown")} />;
    return <Badge status="success" text={t("up")} />;
}
