import { EllipsisOutlined, PlusOutlined } from "@ant-design/icons";
import type { MenuProps } from "antd";
import { App, Button, Dropdown, Input, Modal, Segmented, Space, Table, Tag, Typography } from "antd";
import type { ColumnsType } from "antd/es/table";
import { useEffect, useMemo, useState } from "react";
import { useTranslation } from "react-i18next";
import { hasAnyRole, useAuthStore } from "../../store/authStore";
import { usePartnersStore, type Partner } from "../../store/partnersStore";
import PartnerDrawer from "./PartnerDrawer";
import { STATE_COLOR } from "./folderStyles";
import EmptyState from "../../components/EmptyState";
import StatusIndicator from "../../components/StatusIndicator";
import { tableStates } from "../../components/tableStates";
import { folderHealthLevel } from "../../components/status";

/** Socios comerciales: todos los roles consultan; ADMIN y OPERATOR registran y editan. */
export default function PartnersPage() {
    const { t } = useTranslation("partners");
    const { message, modal } = App.useApp();
    const user = useAuthStore((s) => s.user);
    const { partners, loading, error, showInactive, folderStatuses, fetchPartners, fetchFolderStatuses, setActive, remove, purge } =
        usePartnersStore();
    const [query, setQuery] = useState("");
    const [drawer, setDrawer] = useState<{ partner: Partner | null } | null>(null);
    const [purging, setPurging] = useState<Partner | null>(null);
    const [confirmText, setConfirmText] = useState("");

    const canEdit = hasAnyRole(user, ["ADMIN", "OPERATOR"]);
    const isAdmin = hasAnyRole(user, ["ADMIN"]);

    useEffect(() => {
        void fetchPartners(false);
    }, [fetchPartners]);

    // Estado de carpetas de los activos (HU-09), cada vez que cambia la lista.
    useEffect(() => {
        if (!showInactive && partners.length > 0) void fetchFolderStatuses();
    }, [partners, showInactive, fetchFolderStatuses]);

    const visible = useMemo(() => {
        const q = query.trim().toLowerCase();
        if (!q) return partners;
        return partners.filter((p) => p.as2Name.toLowerCase().includes(q) || (p.partnerName ?? "").toLowerCase().includes(q));
    }, [partners, query]);

    const notify = (res: { ok: boolean; message?: string }, okKey: string) => {
        if (res.ok) void message.success(t(okKey));
        else void message.error(res.message);
        return res.ok;
    };

    const deactivate = (p: Partner) =>
        modal.confirm({
            title: t("list.confirmDeactivate", { name: p.as2Name }),
            okButtonProps: { danger: true },
            okText: t("list.deactivate"),
            onOk: async () => {
                notify(await remove(p.id), "list.deactivated");
            },
        });

    const reactivate = async (p: Partner) => notify(await setActive(p.id, true), "list.activated");

    const onPurge = async () => {
        if (!purging) return;
        if (notify(await purge(purging.id, confirmText), "list.purged")) setPurging(null);
    };

    const columns: ColumnsType<Partner> = [
        {
            title: t("list.columns.as2Name"),
            dataIndex: "as2Name",
            render: (v: string) => <Typography.Text strong>{v}</Typography.Text>,
        },
        { title: t("list.columns.partnerName"), dataIndex: "partnerName", render: (v?: string) => v ?? "—" },
        {
            title: t("list.columns.endpoint"),
            dataIndex: "endpointUrl",
            render: (v: string) => <span className="mono-text">{v}</span>,
        },
        {
            title: t("list.columns.type"),
            dataIndex: "partnerType",
            render: (v?: string) => (v ? t(`types.${v}`) : "—"),
        },
        {
            title: t("list.columns.folders"),
            key: "folders",
            render: (_: unknown, p: Partner) => {
                const f = folderStatuses[p.id];
                if (!p.active || !f) return "—";
                return (
                    <Space size={4} wrap>
                        <Tag color={STATE_COLOR[f.folderState]}>{t(`folders.states.${f.folderState}`)}</Tag>
                        {f.health !== "OK" && <StatusIndicator level={folderHealthLevel(f.health)} label={t(`folders.healths.${f.health}`)} />}
                    </Space>
                );
            },
        },
        {
            title: t("list.columns.status"),
            dataIndex: "active",
            render: (active: boolean) => (
                <StatusIndicator level={active ? "ok" : "neutral"} label={active ? t("list.statusActive") : t("list.statusInactive")} />
            ),
        },
        {
            title: t("list.columns.actions"),
            key: "actions",
            // Las acciones destructivas van en "Más acciones", lejos de las frecuentes (AS2-149, H12).
            render: (_: unknown, p: Partner) => {
                const more: MenuProps["items"] = [
                    ...(canEdit && p.active ? [{ key: "deactivate", danger: true, label: t("list.deactivate") }] : []),
                    ...(isAdmin && !p.active ? [{ key: "purge", danger: true, label: t("list.purge") }] : []),
                ];
                const onMore: MenuProps["onClick"] = ({ key }) => {
                    if (key === "deactivate") deactivate(p);
                    if (key === "purge") {
                        setConfirmText("");
                        setPurging(p);
                    }
                };
                return (
                    <Space wrap>
                        {p.active && (
                            <Button size="small" onClick={() => setDrawer({ partner: p })}>
                                {canEdit ? t("list.edit") : t("list.view")}
                            </Button>
                        )}
                        {canEdit && !p.active && (
                            <Button size="small" onClick={() => void reactivate(p)}>
                                {t("list.activate")}
                            </Button>
                        )}
                        {more.length > 0 && (
                            <Dropdown menu={{ items: more, onClick: onMore }} trigger={["click"]}>
                                <Button
                                    size="small"
                                    type="text"
                                    icon={<EllipsisOutlined />}
                                    aria-label={t("list.more", { name: p.as2Name })}
                                />
                            </Dropdown>
                        )}
                    </Space>
                );
            },
        },
    ];

    // Vacío con el siguiente paso: quitar la búsqueda o registrar el primer socio (AS2-148).
    let emptyState = <EmptyState message={t(showInactive ? "list.emptyInactive" : "list.empty")} />;
    if (query.trim()) {
        emptyState = (
            <EmptyState
                message={t("list.noMatch", { query: query.trim() })}
                actionLabel={t("list.clearSearch")}
                onAction={() => setQuery("")}
            />
        );
    } else if (canEdit && !showInactive) {
        emptyState = (
            <EmptyState
                message={t("list.empty")}
                actionLabel={t("list.new")}
                actionIcon={<PlusOutlined />}
                onAction={() => setDrawer({ partner: null })}
            />
        );
    }

    return (
        <>
            <div className="page-toolbar">
                <Space wrap>
                    <Segmented
                        value={showInactive ? "inactive" : "active"}
                        options={[
                            { value: "active", label: t("list.active") },
                            { value: "inactive", label: t("list.inactive") },
                        ]}
                        onChange={(v) => void fetchPartners(v === "inactive")}
                    />
                    <Input.Search
                        allowClear
                        placeholder={t("list.search")}
                        value={query}
                        onChange={(e) => setQuery(e.target.value)}
                        onSearch={setQuery}
                        style={{ width: 320 }}
                    />
                </Space>
                <div className="page-toolbar-spacer" />
                {canEdit && (
                    <Button type="primary" icon={<PlusOutlined />} onClick={() => setDrawer({ partner: null })}>
                        {t("list.new")}
                    </Button>
                )}
            </div>
            {error && <Typography.Text type="danger">{error}</Typography.Text>}
            <Table<Partner>
                rowKey="id"
                columns={columns}
                dataSource={visible}
                {...tableStates(loading, visible.length, emptyState)}
                pagination={{ pageSize: 20, hideOnSinglePage: true }}
                scroll={{ x: true }}
            />

            {drawer && (
                <PartnerDrawer
                    key={drawer.partner?.id ?? "new"}
                    partner={drawer.partner}
                    readOnly={!canEdit}
                    isAdmin={isAdmin}
                    onClose={() => setDrawer(null)}
                />
            )}

            <Modal
                open={purging !== null}
                title={t("list.purgeTitle", { name: purging?.as2Name ?? "" })}
                okText={t("list.purgeOk")}
                okButtonProps={{ danger: true, disabled: confirmText.trim() !== purging?.as2Name }}
                onOk={() => void onPurge()}
                onCancel={() => setPurging(null)}
                destroyOnHidden
            >
                <Typography.Paragraph>{t("list.purgeBody")}</Typography.Paragraph>
                <Input value={confirmText} onChange={(e) => setConfirmText(e.target.value)} placeholder={purging?.as2Name} />
            </Modal>
        </>
    );
}
