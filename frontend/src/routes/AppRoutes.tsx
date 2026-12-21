import { Navigate, Route, Routes } from "react-router-dom";
import HomePage from "../pages/HomePage";
import UsersPage from "../pages/UsersPage";
import PartnersPage from "../pages/partners/PartnersPage";
import AuditPage from "../pages/audit/AuditPage";
import DocumentsPage from "../pages/documents/DocumentsPage";
import SystemPage from "../pages/system/SystemPage";
import ServerProfilePage from "../pages/system/ServerProfilePage";
import AlertRulesPage from "../pages/alerts/AlertRulesPage";
import NotificationsPage from "../pages/alerts/NotificationsPage";
import SmtpSettingsPage from "../pages/alerts/SmtpSettingsPage";
import Login from "../pages/auth/Login";
import AppLayout from "./AppLayout";
import PublicRoutes from "./PublicRoutes";
import RequireAuth from "./RequireAuth";
import RequireRole from "./RequireRole";
import { ADMIN_ONLY } from "./menu";

export default function AppRoutes() {
    return (
        <Routes>
            <Route path="/" element={<PublicRoutes />}>
                <Route index element={<Login />} />
            </Route>

            <Route element={<RequireAuth />}>
                <Route element={<AppLayout />}>
                    <Route path="/dashboard" element={<HomePage />} />
                    <Route path="/partners" element={<PartnersPage />} />
                    <Route path="/documents" element={<DocumentsPage />} />
                    <Route path="/audit" element={<AuditPage />} />
                    <Route path="/system-status" element={<SystemPage />} />
                    <Route path="/server-profile" element={<ServerProfilePage />} />
                    <Route path="/alerts/notifications" element={<NotificationsPage />} />
                    <Route path="/alerts/rules" element={<AlertRulesPage />} />
                    <Route path="/alerts" element={<Navigate to="/alerts/notifications" replace />} />
                    <Route element={<RequireRole allowedRoles={ADMIN_ONLY} />}>
                        <Route path="/admin/users" element={<UsersPage />} />
                        <Route path="/alerts/smtp" element={<SmtpSettingsPage />} />
                    </Route>
                </Route>
            </Route>

            {/* Ruta desconocida: al login (o al inicio si ya hay sesion). */}
            <Route path="*" element={<Navigate to="/" replace />} />
        </Routes>
    );
}
