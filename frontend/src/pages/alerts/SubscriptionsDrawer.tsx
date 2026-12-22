import { DeleteOutlined, MailOutlined } from "@ant-design/icons";
import { Alert, App, Button, Drawer, Empty, Input, List, Space, Typography } from "antd";
import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import { alertsApi, type AlertRule, type Subscription } from "../../service/alertsApi";
import { looksLikeEmail } from "./alertsView";

interface Props {
    rule: AlertRule | null;
    editable: boolean;
    onClose: () => void;
    /** Avisa cuantos suscriptores quedaron, para actualizar la tabla. */
    onChanged: (ruleId: string, count: number) => void;
}

/** Correos que reciben los avisos de una regla; ADMIN agrega y quita. Se monta de nuevo por regla (key). */
export default function SubscriptionsDrawer({ rule, editable, onClose, onChanged }: Readonly<Props>) {
    const { t } = useTranslation("alerts");
    const { message } = App.useApp();
    const [items, setItems] = useState<Subscription[] | null>(null);
    const [error, setError] = useState<string | null>(null);
    const [email, setEmail] = useState("");
    const [saving, setSaving] = useState(false);

    useEffect(() => {
        if (!rule) return;
        void alertsApi.subscriptions(rule.id).then((res) => {
            if (res.ok) setItems(res.data);
            else setError(res.error.message);
        });
    }, [rule]);

    if (!rule) return null;

    const update = (next: Subscription[]) => {
        setItems(next);
        onChanged(rule.id, next.length);
    };

    const add = async () => {
        setSaving(true);
        const res = await alertsApi.subscribe(rule.id, email.trim());
        setSaving(false);
        if (!res.ok) {
            void message.error(res.error.message);
            return;
        }
        setEmail("");
        update([...(items ?? []), res.data].sort((a, b) => a.email.localeCompare(b.email)));
    };

    const remove = async (s: Subscription) => {
        const res = await alertsApi.unsubscribe(rule.id, s.id);
        if (!res.ok) {
            void message.error(res.error.message);
            return;
        }
        update((items ?? []).filter((x) => x.id !== s.id));
    };

    const valid = looksLikeEmail(email.trim());

    return (
        <Drawer open title={t("subscriptions.title", { name: rule.name })} onClose={onClose} width={440}>
            <Space direction="vertical" size="middle" style={{ width: "100%" }}>
                <Typography.Text type="secondary">{t("subscriptions.intro")}</Typography.Text>
                {error && <Alert type="error" showIcon message={error} />}
                {editable && (
                    <Space.Compact style={{ width: "100%" }}>
                        <Input
                            aria-label={t("subscriptions.email")}
                            placeholder={t("subscriptions.email")}
                            prefix={<MailOutlined />}
                            value={email}
                            onChange={(e) => setEmail(e.target.value)}
                            onPressEnter={() => valid && void add()}
                        />
                        <Button type="primary" disabled={!valid} loading={saving} onClick={() => void add()}>
                            {t("subscriptions.add")}
                        </Button>
                    </Space.Compact>
                )}
                {items && items.length === 0 && <Empty description={t("subscriptions.empty")} />}
                {items && items.length > 0 && (
                    <List
                        dataSource={items}
                        renderItem={(s) => (
                            <List.Item
                                actions={
                                    editable
                                        ? [
                                              <Button
                                                  key="remove"
                                                  size="small"
                                                  type="text"
                                                  danger
                                                  icon={<DeleteOutlined />}
                                                  aria-label={t("subscriptions.remove", { email: s.email })}
                                                  onClick={() => void remove(s)}
                                              />,
                                          ]
                                        : []
                                }
                            >
                                {s.email}
                            </List.Item>
                        )}
                    />
                )}
            </Space>
        </Drawer>
    );
}
