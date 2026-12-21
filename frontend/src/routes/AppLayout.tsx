import { LogoutOutlined, MenuFoldOutlined, MenuOutlined, MenuUnfoldOutlined } from "@ant-design/icons";
import type { MenuProps } from "antd";
import { Avatar, Button, Drawer, Dropdown, Grid, Layout, Menu, Tooltip, Typography } from "antd";
import { createElement, useState } from "react";
import { useTranslation } from "react-i18next";
import { Outlet, useLocation, useNavigate } from "react-router-dom";
import logo from "../assets/logo.svg";
import LanguageSelector from "../components/LanguageSelector";
import FlowHealth from "../components/FlowHealth";
import ThemeToggle from "../components/ThemeToggle";
import SessionGuard from "../session/SessionGuard";
import { useAuthStore } from "../store/authStore";
import { initials } from "./initials";
import { locate, menuFor, type MenuSection } from "./menu";

const { Header, Content, Footer, Sider } = Layout;

/** Clave de localStorage donde el navegador recuerda la barra lateral plegada. */
export const SIDER_STORAGE_KEY = "as2.sider";

function initialCollapsed(): boolean {
    try {
        return globalThis.localStorage?.getItem(SIDER_STORAGE_KEY) === "collapsed";
    } catch {
        return false;
    }
}

function rememberCollapsed(collapsed: boolean): void {
    try {
        globalThis.localStorage?.setItem(SIDER_STORAGE_KEY, collapsed ? "collapsed" : "expanded");
    } catch {
        // Sin almacenamiento: la barra queda como está hasta recargar.
    }
}

/**
 * Entradas del menu: agrupadas por categoria con la barra desplegada; plegada solo quedan los iconos,
 * separados por categoria, y el nombre aparece al pasar el cursor.
 */
function menuItems(sections: MenuSection[], collapsed: boolean, t: (key: string) => string): MenuProps["items"] {
    const entries = (s: MenuSection) =>
        s.entries.map((e) => ({ key: e.path, icon: createElement(e.icon), label: t(e.label) }));
    if (!collapsed) {
        return sections.map((s) => ({ type: "group" as const, key: s.key, label: t(s.label), children: entries(s) }));
    }
    return sections.flatMap((s, i) => [
        ...(i > 0 ? [{ type: "divider" as const, key: `div-${s.key}` }] : []),
        ...entries(s),
    ]);
}

/**
 * Marco de las pantallas con sesion (HU-24): barra lateral oscura con el menu por rol, cabecera con
 * la seccion y el titulo de la pantalla, idioma y usuario, y el contenido sobre el fondo de la app.
 * La barra se pliega a iconos y, en pantallas angostas, el menu se abre desde un boton (HU-25, AS2-148).
 */
export default function AppLayout() {
    const { t } = useTranslation("common");
    const navigate = useNavigate();
    const location = useLocation();
    const screens = Grid.useBreakpoint();
    const narrow = screens.md === false;
    // Entre md y lg la barra queda plegada a iconos para dejar sitio al contenido (AS2-145, H16).
    const medium = !narrow && screens.lg === false;
    const [collapsed, setCollapsed] = useState(initialCollapsed);
    const [drawerOpen, setDrawerOpen] = useState(false);
    const user = useAuthStore((s) => s.user);
    const logout = useAuthStore((s) => s.logout);

    const sections = menuFor(user?.roles);
    const here = locate(location.pathname);
    const roles = (user?.roles ?? []).map((r) => t(`roles.${r}`)).join(", ");

    const userMenu: MenuProps["items"] = [
        {
            key: "logout",
            icon: <LogoutOutlined />,
            label: t("userMenu.logout"),
            danger: true,
            onClick: () => void logout(),
        },
    ];

    const toggleCollapsed = () => {
        rememberCollapsed(!collapsed);
        setCollapsed(!collapsed);
    };

    const menu = (folded: boolean) => (
        <Menu
            theme="dark"
            mode="inline"
            items={menuItems(sections, folded, t)}
            selectedKeys={[location.pathname]}
            onClick={({ key }) => {
                setDrawerOpen(false);
                void navigate(String(key));
            }}
        />
    );

    const brand = (folded: boolean) => (
        <div className="app-brand">
            <img src={logo} alt="" width={36} height={36} />
            {!folded && (
                <span className="app-brand-text">
                    <span className="app-brand-name">{t("app.name")}</span>
                    <span className="app-brand-sub">{t("app.console")}</span>
                </span>
            )}
        </div>
    );

    const folded = collapsed || medium;
    const menuButtonLabel = folded ? t("nav.expand") : t("nav.collapse");

    return (
        <Layout className="app-shell">
            <SessionGuard />
            {!narrow && (
                <Sider collapsed={folded} trigger={null} width={256} collapsedWidth={72} className="app-sider">
                    {brand(folded)}
                    <nav aria-label={t("nav.main")}>{menu(folded)}</nav>
                </Sider>
            )}
            {narrow && (
                <Drawer
                    open={drawerOpen}
                    onClose={() => setDrawerOpen(false)}
                    placement="left"
                    width={272}
                    closable={false}
                    className="app-drawer"
                    styles={{ body: { padding: 0 } }}
                >
                    {brand(false)}
                    <nav aria-label={t("nav.main")}>{menu(false)}</nav>
                </Drawer>
            )}
            <Layout>
                <Header className="app-header">
                    {narrow ? (
                        <Button
                            type="text"
                            icon={<MenuOutlined />}
                            aria-label={t("nav.open")}
                            aria-expanded={drawerOpen}
                            onClick={() => setDrawerOpen(true)}
                        />
                    ) : medium ? null : (
                        <Tooltip title={menuButtonLabel}>
                            <Button
                                type="text"
                                icon={folded ? <MenuUnfoldOutlined /> : <MenuFoldOutlined />}
                                aria-label={menuButtonLabel}
                                aria-expanded={!folded}
                                onClick={toggleCollapsed}
                            />
                        </Tooltip>
                    )}
                    <div className="app-header-title">
                        {here && <span className="app-header-section">{t(here.section.label)}</span>}
                        <Typography.Title level={1}>{here ? t(here.entry.label) : t("app.name")}</Typography.Title>
                    </div>
                    <FlowHealth />
                    <ThemeToggle />
                    <LanguageSelector />
                    <Dropdown menu={{ items: userMenu }} trigger={["click"]} placement="bottomRight">
                        <button type="button" className="app-user" aria-label={user?.username}>
                            <Avatar className="app-avatar">{initials(user?.username)}</Avatar>
                            <span className="app-user-text">
                                <Typography.Text strong>{user?.username}</Typography.Text>
                                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                                    {roles}
                                </Typography.Text>
                            </span>
                        </button>
                    </Dropdown>
                </Header>
                <Content className="app-main">
                    <div className="app-content">
                        {/* La clave reinicia la entrada suave (≤ 200 ms) en cada pantalla. */}
                        <div key={location.pathname} className="app-page">
                            <Outlet />
                        </div>
                    </div>
                </Content>
                <Footer className="app-footer">{t("app.footer", { year: new Date().getFullYear() })}</Footer>
            </Layout>
        </Layout>
    );
}
