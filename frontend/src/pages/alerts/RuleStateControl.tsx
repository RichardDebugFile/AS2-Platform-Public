import { Button, Dropdown, Space, Switch } from "antd";
import { useTranslation } from "react-i18next";
import StatusIndicator from "../../components/StatusIndicator";
import type { AlertRule } from "../../service/alertsApi";
import { formatDateTime } from "../../utils/dateTime";
import { ruleStateLevel, SNOOZE_OPTIONS } from "./alertsView";

interface Props {
    rule: AlertRule;
    editable: boolean;
    onEnabled: (enabled: boolean) => void;
    onSnooze: (minutes: number) => void;
    onUnsnooze: () => void;
}

/** Estado de una regla (activa, pausada o silenciada hasta una hora) y, para ADMIN, sus controles. */
export default function RuleStateControl({ rule, editable, onEnabled, onSnooze, onUnsnooze }: Readonly<Props>) {
    const { t, i18n } = useTranslation("alerts");
    const label =
        rule.state === "SNOOZED" && rule.snoozedUntil
            ? t("state.snoozedUntil", { at: formatDateTime(rule.snoozedUntil, i18n.language) })
            : t(`state.${rule.state}`);
    return (
        <Space direction="vertical" size={4}>
            <StatusIndicator level={ruleStateLevel(rule.state)} label={label} />
            {editable && (
                <Space size={8} wrap>
                    <Switch
                        size="small"
                        checked={rule.enabled}
                        onChange={onEnabled}
                        aria-label={t(rule.enabled ? "state.pause" : "state.resume", { name: rule.name })}
                    />
                    {rule.state === "SNOOZED" ? (
                        <Button size="small" type="link" onClick={onUnsnooze}>
                            {t("state.unsnooze")}
                        </Button>
                    ) : (
                        <Dropdown
                            disabled={!rule.enabled}
                            menu={{
                                items: SNOOZE_OPTIONS.map((m) => ({ key: String(m), label: t("state.snoozeFor", { hours: m / 60 }) })),
                                onClick: ({ key }) => onSnooze(Number(key)),
                            }}
                        >
                            <Button size="small" type="link" disabled={!rule.enabled}>
                                {t("state.snooze")}
                            </Button>
                        </Dropdown>
                    )}
                </Space>
            )}
        </Space>
    );
}
