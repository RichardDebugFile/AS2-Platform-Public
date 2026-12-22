import { Segmented } from "antd";
import { useTranslation } from "react-i18next";

/**
 * Cambia el idioma de toda la consola; i18next lo recuerda en el navegador. Es el mismo control compacto
 * en el inicio de sesión y en la cabecera (AS2-145, H20).
 */
export default function LanguageSelector() {
    const { i18n, t } = useTranslation("common");
    const current = i18n.language?.startsWith("en") ? "en" : "es";

    return (
        <Segmented
            aria-label={t("language.label")}
            value={current}
            onChange={(v) => void i18n.changeLanguage(String(v))}
            options={[
                { label: <span title={t("language.es")}>ES</span>, value: "es" },
                { label: <span title={t("language.en")}>EN</span>, value: "en" },
            ]}
        />
    );
}
