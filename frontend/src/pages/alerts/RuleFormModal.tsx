import { EyeOutlined } from "@ant-design/icons";
import { Alert, App, Button, Col, Form, Input, InputNumber, Modal, Row, Select, Space, Table, Typography } from "antd";
import { useState } from "react";
import { useTranslation } from "react-i18next";
import {
    alertsApi,
    type AlertKind,
    type AlertRule,
    type QueryResult,
    type RuleRequest,
    type Severity,
} from "../../service/alertsApi";
import { parseThresholds, SEVERITIES } from "./alertsView";

const METHODS = ["GET", "POST", "PUT", "PATCH", "DELETE"];

interface Values {
    name: string;
    severity: Severity;
    pathPattern?: string;
    method?: string;
    statusMin?: number;
    statusMax?: number;
    minLatencyMs?: number | null;
    sql?: string;
    cron?: string;
    maxRows?: number;
    cooldownMinutes?: number;
    thresholds?: string;
}

interface Props {
    kind: AlertKind;
    rule?: AlertRule;
    onClose: () => void;
    onSaved: (rule: AlertRule) => void;
}

function initial(kind: AlertKind, rule?: AlertRule): Values {
    if (rule?.api) {
        return { name: rule.name, severity: rule.severity, ...rule.api, method: rule.api.method ?? undefined };
    }
    if (rule?.data) {
        const { sql, cron, maxRows, cooldownMinutes } = rule.data;
        return { name: rule.name, severity: rule.severity, sql, cron, maxRows, cooldownMinutes };
    }
    if (rule?.cert) {
        return { name: rule.name, severity: rule.severity, thresholds: rule.cert.thresholds.join(", ") };
    }
    return kind === "API"
        ? { name: "", severity: "HIGH", pathPattern: "/api/**", statusMin: 500, statusMax: 599 }
        : { name: "", severity: "MEDIUM", cron: "*/15 * * * *", maxRows: 50, cooldownMinutes: 60 };
}

function toRequest(kind: AlertKind, v: Values): RuleRequest {
    const base = { name: v.name.trim(), severity: v.severity };
    if (kind === "API") {
        return {
            ...base,
            api: {
                pathPattern: (v.pathPattern ?? "").trim(),
                method: v.method || null,
                statusMin: v.statusMin ?? 500,
                statusMax: v.statusMax ?? 599,
                minLatencyMs: v.minLatencyMs ?? null,
            },
        };
    }
    if (kind === "DATA") {
        return {
            ...base,
            data: { sql: (v.sql ?? "").trim(), cron: (v.cron ?? "").trim(), maxRows: v.maxRows, cooldownMinutes: v.cooldownMinutes },
        };
    }
    return { ...base, thresholds: parseThresholds(v.thresholds ?? "") ?? [] };
}

/** Alta o cambio de una regla API, DATA o de la vigilancia de certificados. */
export default function RuleFormModal({ kind, rule, onClose, onSaved }: Readonly<Props>) {
    const { t } = useTranslation("alerts");
    const { message } = App.useApp();
    const [form] = Form.useForm<Values>();
    const [saving, setSaving] = useState(false);
    const [preview, setPreview] = useState<{ result?: QueryResult; error?: string } | null>(null);
    const [previewing, setPreviewing] = useState(false);

    const save = async (v: Values) => {
        setSaving(true);
        const req = toRequest(kind, v);
        let res;
        if (rule) res = await alertsApi.updateRule(rule.id, req);
        else if (kind === "API") res = await alertsApi.createApiRule(req);
        else res = await alertsApi.createDataRule(req);
        setSaving(false);
        if (!res.ok) {
            void message.error(res.error.message);
            return;
        }
        void message.success(t("rules.saved"));
        onSaved(res.data);
    };

    const runPreview = async () => {
        const sql = (form.getFieldValue("sql") as string | undefined)?.trim() ?? "";
        if (!sql) return;
        setPreviewing(true);
        const res = await alertsApi.previewSql(sql, 20);
        setPreviewing(false);
        setPreview(res.ok ? { result: res.data } : { error: res.error.message });
    };

    const required = { required: true, message: t("rules.required") };

    return (
        <Modal
            open
            width={kind === "DATA" ? 760 : 560}
            title={t(rule ? "rules.editTitle" : `rules.newTitle.${kind}`)}
            okText={t("rules.save")}
            cancelText={t("rules.cancel")}
            confirmLoading={saving}
            onOk={() => form.submit()}
            onCancel={onClose}
            destroyOnHidden
        >
            <Form<Values> form={form} layout="vertical" initialValues={initial(kind, rule)} onFinish={(v) => void save(v)}>
                <Row gutter={12}>
                    <Col xs={24} md={16}>
                        <Form.Item name="name" label={t("rules.name")} rules={[{ ...required, whitespace: true }]}>
                            <Input maxLength={120} disabled={kind === "CERT"} />
                        </Form.Item>
                    </Col>
                    <Col xs={24} md={8}>
                        <Form.Item name="severity" label={t("rules.severity")} rules={[required]}>
                            <Select options={SEVERITIES.map((s) => ({ value: s, label: t(`severity.${s}`) }))} />
                        </Form.Item>
                    </Col>
                </Row>
                {kind === "API" && (
                    <Row gutter={12}>
                        <Col xs={24} md={16}>
                            <Form.Item name="pathPattern" label={t("rules.pathPattern")} extra={t("rules.pathHelp")} rules={[required]}>
                                <Input />
                            </Form.Item>
                        </Col>
                        <Col xs={24} md={8}>
                            <Form.Item name="method" label={t("rules.method")}>
                                <Select allowClear placeholder={t("rules.anyMethod")} options={METHODS.map((m) => ({ value: m, label: m }))} />
                            </Form.Item>
                        </Col>
                        <Col xs={8}>
                            <Form.Item name="statusMin" label={t("rules.statusMin")} rules={[required]}>
                                <InputNumber min={100} max={599} style={{ width: "100%" }} />
                            </Form.Item>
                        </Col>
                        <Col xs={8}>
                            <Form.Item name="statusMax" label={t("rules.statusMax")} rules={[required]}>
                                <InputNumber min={100} max={599} style={{ width: "100%" }} />
                            </Form.Item>
                        </Col>
                        <Col xs={8}>
                            <Form.Item name="minLatencyMs" label={t("rules.minLatencyMs")}>
                                <InputNumber min={0} style={{ width: "100%" }} />
                            </Form.Item>
                        </Col>
                        <Col span={24}>
                            <Typography.Text type="secondary">{t("rules.apiHelp")}</Typography.Text>
                        </Col>
                    </Row>
                )}
                {kind === "DATA" && (
                    <>
                        <Form.Item name="sql" label={t("rules.sql")} extra={t("rules.sqlHelp")} rules={[{ ...required, whitespace: true }]}>
                            <Input.TextArea rows={5} spellCheck={false} style={{ fontFamily: "monospace" }} />
                        </Form.Item>
                        <Row gutter={12}>
                            <Col xs={24} md={10}>
                                <Form.Item name="cron" label={t("rules.cron")} extra={t("rules.cronHelp")} rules={[required]}>
                                    <Input />
                                </Form.Item>
                            </Col>
                            <Col xs={12} md={7}>
                                <Form.Item name="maxRows" label={t("rules.maxRows")}>
                                    <InputNumber min={1} max={500} style={{ width: "100%" }} />
                                </Form.Item>
                            </Col>
                            <Col xs={12} md={7}>
                                <Form.Item name="cooldownMinutes" label={t("rules.cooldown")}>
                                    <InputNumber min={1} max={10080} style={{ width: "100%" }} />
                                </Form.Item>
                            </Col>
                        </Row>
                        <Space direction="vertical" style={{ width: "100%" }}>
                            <Button icon={<EyeOutlined />} loading={previewing} onClick={() => void runPreview()}>
                                {t("rules.preview")}
                            </Button>
                            {preview?.error && <Alert type="error" showIcon message={preview.error} />}
                            {preview?.result && (
                                <>
                                    <Typography.Text type="secondary">
                                        {t(preview.result.truncated ? "rules.previewMore" : "rules.previewRows", {
                                            count: preview.result.rows.length,
                                        })}
                                    </Typography.Text>
                                    <Table
                                        size="small"
                                        pagination={false}
                                        scroll={{ x: true }}
                                        rowKey={(_, i) => String(i)}
                                        dataSource={preview.result.rows}
                                        columns={preview.result.columns.map((c) => ({ title: c, dataIndex: c, key: c }))}
                                    />
                                </>
                            )}
                        </Space>
                    </>
                )}
                {kind === "CERT" && (
                    <Form.Item
                        name="thresholds"
                        label={t("rules.thresholds")}
                        extra={t("rules.thresholdsHelp")}
                        rules={[
                            required,
                            {
                                validator: (_, value: string) =>
                                    parseThresholds(value ?? "") ? Promise.resolve() : Promise.reject(new Error(t("rules.thresholdsInvalid"))),
                            },
                        ]}
                    >
                        <Input />
                    </Form.Item>
                )}
            </Form>
        </Modal>
    );
}
