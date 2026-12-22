import { MoonOutlined, SunOutlined } from "@ant-design/icons";
import { Button, Tooltip } from "antd";
import { useTranslation } from "react-i18next";
import { useThemeStore } from "../store/themeStore";

/** Cambia entre modo claro y oscuro; el navegador lo recuerda. */
export default function ThemeToggle() {
    const { t } = useTranslation("common");
    const mode = useThemeStore((s) => s.mode);
    const toggle = useThemeStore((s) => s.toggle);
    const dark = mode === "dark";
    const label = t(dark ? "theme.toLight" : "theme.toDark");
    return (
        <Tooltip title={label}>
            <Button
                type="text"
                shape="circle"
                aria-label={label}
                aria-pressed={dark}
                icon={dark ? <SunOutlined /> : <MoonOutlined />}
                onClick={toggle}
            />
        </Tooltip>
    );
}
