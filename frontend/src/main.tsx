// Ant Design 5 implementa sus metodos estaticos sobre ReactDOM.render, que React 19 elimino: sin
// este parche no fallan, simplemente no hacen nada. Debe importarse antes que antd.
import "@ant-design/v5-patch-for-react-19";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { BrowserRouter } from "react-router-dom";
import App from "./App";
import AppProviders from "./AppProviders";
import "@fontsource/inter/400.css";
import "@fontsource/inter/500.css";
import "@fontsource/inter/600.css";
import "@fontsource/roboto-mono/400.css";
import "./i18n";
import "./index.css";

async function start() {
    // Consola de demostración (npm run build:demo): datos ficticios en el navegador, sin backend. El
    // módulo solo se descarga en esa compilación (HU-23, AS2-164).
    if (import.meta.env.VITE_DEMO === "true") {
        const { installDemo } = await import("./demo/installDemo");
        installDemo();
    }
    createRoot(document.getElementById("root")!).render(
        <StrictMode>
            <BrowserRouter>
                <AppProviders>
                    <App />
                </AppProviders>
            </BrowserRouter>
        </StrictMode>,
    );
}

void start();
