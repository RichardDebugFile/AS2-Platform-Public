import { SAMPLE_850 } from "../pages/documents/sample850";
import type { AuditEvent } from "../store/auditStore";
import type { Partner, PartnerConfigs } from "../store/partnersStore";
import type { User } from "../store/usersStore";
import type { Dashboard, DashboardOverview } from "../service/dashboardApi";
import { FAILED_STATUSES, type DocumentStatus, type EdiDocument } from "../service/documentsApi";
import {
    auditFor,
    certificates,
    DEMO_USER,
    documentTypes,
    folderStatus,
    initialConfigs,
    initialDocuments,
    initialPartners,
    initialUsers,
    payloadOf,
    smtpConfig,
} from "./demoData";

/** Respuesta del backend imitado: estado HTTP y cuerpo (objeto, texto o nada). */
export interface DemoResponse {
    status: number;
    body?: unknown;
}

const DAY = 86_400_000;
const OK_STATUSES: ReadonlySet<DocumentStatus> = new Set(["MDN_RECEIVED", "VALIDATED", "DELIVERED"]);

const ok = (body?: unknown): DemoResponse => ({ status: body === undefined ? 204 : 200, body });
const notFound = (message = "No existe en la demostración"): DemoResponse => ({ status: 404, body: { status: 404, code: "NOT_FOUND", message } });

/** Estado en memoria de la demostración: los cambios duran hasta recargar la página. */
export function createDemoState(now = Date.now()) {
    const partners = initialPartners();
    const docs = initialDocuments(now);
    return {
        now,
        partners,
        configs: new Map<string, PartnerConfigs>(partners.map((p) => [p.id, initialConfigs(p)])),
        docs,
        audit: auditFor(docs),
        users: initialUsers(),
        smtp: smtpConfig(now),
        types: documentTypes(),
        rules: [] as Record<string, unknown>[],
    };
}
export type DemoState = ReturnType<typeof createDemoState>;

function page<T>(items: T[], q: URLSearchParams): { content: T[]; number: number; size: number; totalElements: number; totalPages: number } {
    const number = Number(q.get("page") ?? 0);
    const size = Number(q.get("size") ?? 20);
    return {
        content: items.slice(number * size, number * size + size),
        number,
        size,
        totalElements: items.length,
        totalPages: Math.max(1, Math.ceil(items.length / size)),
    };
}

function inRange(iso: string, from?: string | null, to?: string | null): boolean {
    const day = iso.slice(0, 10);
    return (!from || day >= from) && (!to || day <= to);
}

/** Tablero calculado sobre los documentos ficticios, con las mismas reglas del backend. */
export function dashboardOf(s: DemoState, q: URLSearchParams): Dashboard {
    const from = q.get("from") ?? new Date(s.now - 29 * DAY).toISOString().slice(0, 10);
    const to = q.get("to") ?? new Date(s.now).toISOString().slice(0, 10);
    const docs = s.docs.filter(
        (d) =>
            inRange(d.createdAt, from, to) &&
            (!q.get("direction") || d.direction === q.get("direction")) &&
            (!q.get("partner") || d.partnerAs2Name === q.get("partner")),
    );
    const count = (pred: (d: EdiDocument) => boolean) => docs.filter(pred).length;
    const okCount = count((d) => OK_STATUSES.has(d.status));
    const failed = count((d) => FAILED_STATUSES.has(d.status));
    const duplicates = count((d) => d.status === "DUPLICATE");
    const tally = (key: (d: EdiDocument) => string) =>
        docs.reduce<Record<string, number>>((acc, d) => ({ ...acc, [key(d)]: (acc[key(d)] ?? 0) + 1 }), {});
    const days: Dashboard["byDay"] = [];
    for (let t = Date.parse(`${from}T00:00:00Z`); t <= Date.parse(`${to}T00:00:00Z`); t += DAY) {
        const day = new Date(t).toISOString().slice(0, 10);
        const of = docs.filter((d) => d.createdAt.startsWith(day));
        const dayOk = of.filter((d) => OK_STATUSES.has(d.status)).length;
        const dayFailed = of.filter((d) => FAILED_STATUSES.has(d.status)).length;
        days.push({ day, ok: dayOk, failed: dayFailed, other: of.length - dayOk - dayFailed, total: of.length });
    }
    const outbound = docs.filter((d) => d.direction === "OUTBOUND");
    const withMdn = outbound.filter((d) => d.status === "MDN_RECEIVED" || d.status === "MDN_FAILED");
    return {
        from,
        to,
        total: docs.length,
        ok: okCount,
        failed,
        inProgress: docs.length - okCount - failed - duplicates,
        duplicates,
        successRate: okCount + failed === 0 ? null : Math.round((okCount * 1000) / (okCount + failed)) / 10,
        byStatus: tally((d) => d.status),
        byDirection: tally((d) => d.direction),
        byType: tally((d) => d.typeCode),
        byPartner: [...new Set(docs.map((d) => d.partnerAs2Name))].map((partner) => {
            const of = docs.filter((d) => d.partnerAs2Name === partner);
            return {
                partner,
                inbound: of.filter((d) => d.direction === "INBOUND").length,
                outbound: of.filter((d) => d.direction === "OUTBOUND").length,
                ok: of.filter((d) => OK_STATUSES.has(d.status)).length,
                failed: of.filter((d) => FAILED_STATUSES.has(d.status)).length,
                total: of.length,
            };
        }),
        byDay: days,
        mdnRate: withMdn.length === 0 ? null : Math.round((withMdn.filter((d) => d.status === "MDN_RECEIVED").length * 1000) / withMdn.length) / 10,
        recentErrors: docs
            .filter((d) => FAILED_STATUSES.has(d.status))
            .slice(0, 10)
            .map((d) => ({ id: d.id, partner: d.partnerAs2Name, type: d.typeCode, status: d.status, createdAt: d.createdAt })),
    };
}

function overview(s: DemoState, q: URLSearchParams): DashboardOverview {
    const active = s.partners.filter((p) => p.active);
    return {
        documents: dashboardOf(s, q),
        directory: {
            partners: active.map((p) => p.as2Name),
            expiring: active
                .flatMap((p) => certificates(p, s.now).map((c) => ({ c, p })))
                .filter(({ c }) => c.daysToExpire <= 30)
                .map(({ c, p }) => ({ partner: p.as2Name, usage: c.keyUsage, validTo: c.validTo.slice(0, 10), daysRemaining: c.daysToExpire })),
        },
        unavailable: [],
    };
}

function searchDocs(s: DemoState, q: URLSearchParams): EdiDocument[] {
    const like = (v: string | null, field: string | null) => !v || (field ?? "").toLowerCase().includes(v.toLowerCase());
    return s.docs.filter(
        (d) =>
            like(q.get("partner"), d.partnerAs2Name) &&
            (!q.get("direction") || d.direction === q.get("direction")) &&
            (!q.get("type") || d.typeCode === q.get("type")) &&
            (!q.get("status") || d.status === q.get("status")) &&
            like(q.get("messageId"), d.messageId) &&
            like(q.get("isa"), d.isaControl) &&
            inRange(d.createdAt, q.get("from"), q.get("to")),
    );
}

function searchAudit(s: DemoState, q: URLSearchParams): AuditEvent[] {
    const like = (v: string | null, field: string | null | undefined) => !v || (field ?? "").toLowerCase().includes(v.toLowerCase());
    return s.audit.filter(
        (e) =>
            like(q.get("partnerAs2Name"), e.partnerAs2Name) &&
            (!q.get("eventType") || e.eventType === q.get("eventType")) &&
            (!q.get("status") || e.status === q.get("status")) &&
            like(q.get("actor"), e.actor) &&
            like(q.get("messageId"), e.messageId),
    );
}

function audit(s: DemoState, eventType: string, detail: string, partnerAs2Name?: string) {
    s.audit.unshift({
        id: `e-${s.audit.length + 1}`,
        occurredAt: new Date().toISOString(),
        eventType,
        status: "SUCCESS",
        actor: DEMO_USER.username,
        source: "consola-demo",
        partnerAs2Name: partnerAs2Name ?? null,
        detail,
        changes: {},
    });
}

type Handler = (s: DemoState, m: RegExpExecArray, q: URLSearchParams, body: unknown) => DemoResponse;

function partnerById(s: DemoState, id: string): Partner | undefined {
    return s.partners.find((p) => p.id === id);
}

function sessionBody() {
    const now = Date.now();
    return { ...DEMO_USER, expiresIn: 3600, sessionExpiresAt: now + 8 * 3_600_000, refreshExpiresAt: now + 8 * 3_600_000, idleTimeoutSeconds: 8 * 3600, sessionMaxSeconds: 8 * 3600 };
}

const routes: [string, RegExp, Handler][] = [
    // Sesión: cualquier usuario y contraseña entran como administrador de la demostración.
    ["GET", /^\/\.well-known\/jwks\.json$/, () => ok({ keys: [] })],
    ["POST", /^\/auth\/(login|refresh|mfa\/verify)$/, () => ok(sessionBody())],
    ["POST", /^\/auth\/logout$/, () => ok()],
    ["GET", /^\/users\/me$/, () => ok(DEMO_USER)],
    ["GET", /^\/users$/, (s, _m, q) => ok(page(s.users.filter((u) => !q.get("q") || u.username.includes(q.get("q")!)), q))],
    ["POST", /^\/users$/, (s, _m, _q, b) => {
        const u = b as Omit<User, "id" | "active" | "mfaEnabled">;
        const user: User = { id: `u-${s.users.length + 1}`, username: u.username, email: u.email, roles: u.roles, active: true, mfaEnabled: false };
        s.users.push(user);
        return ok(user);
    }],
    ["PATCH", /^\/users\/([^/]+)\/(roles|active)$/, (s, m, _q, b) => {
        const user = s.users.find((u) => u.id === decodeURIComponent(m[1]));
        if (!user) return notFound();
        Object.assign(user, b);
        return ok(user);
    }],

    // Tablero, estado y documentos.
    ["GET", /^\/dashboard$/, (s, _m, q) => ok(overview(s, q))],
    ["GET", /^\/documents\/dashboard$/, (s, _m, q) => ok(dashboardOf(s, q))],
    ["GET", /^\/system\/status$/, () => ok({
        checkedAt: new Date().toISOString(),
        services: ["gateway", "auth-service", "partners-service", "documents-service", "alerts-service", "as2-adapter"].map((service, i) => ({
            service, status: "UP", latencyMs: i === 0 ? 0 : 6 + i * 3, components: { db: "UP", diskSpace: "UP" },
        })),
    })],
    ["GET", /^\/documents\/search$/, (s, _m, q) => ok(page(searchDocs(s, q), q))],
    ["GET", /^\/documents\/recent$/, (s, _m, q) => ok(s.docs.slice(0, Number(q.get("limit") ?? 10)))],
    ["GET", /^\/documents\/stats$/, (s) => {
        const d = dashboardOf(s, new URLSearchParams({ from: "2000-01-01" }));
        return ok({ total: s.docs.length, byStatus: d.byStatus, byType: d.byType ?? {}, byDirection: d.byDirection, lastDays: d.byDay.slice(-7).map((x) => ({ day: x.day, count: x.total })) });
    }],
    ["GET", /^\/documents\/x12\/schemas$/, () => ok([
        { typeCode: "850", description: "Orden de compra", requiredSegments: ["ISA", "GS", "ST", "BEG", "PO1", "SE", "GE", "IEA"] },
        { typeCode: "997", description: "Acuse funcional", requiredSegments: ["ISA", "GS", "ST", "AK1", "AK9", "SE", "GE", "IEA"] },
    ])],
    ["POST", /^\/documents\/x12\/parse$/, () => ok({
        typeCode: "850", version: "004010", functionalCode: "PO", sender: { qualifier: "12", id: "ID-SOCIO" }, receiver: { qualifier: "08", id: "ID-EMPRESA" },
        groupSender: "ID-SOCIO", groupReceiver: "ID-EMPRESA", interchangeDate: "261101", interchangeTime: "0930", usageIndicator: "T",
        controls: { ISA13: "000000123", GS06: "456", ST02: "0789" }, complete: true, segmentCount: 15, elementSeparator: "*", componentSeparator: ">", segmentTerminator: "~",
    })],
    ["POST", /^\/documents\/x12\/validate$/, () => ok({ status: "VALIDATED", typeCode: "850", version: "004010", missingSegments: [], problems: [] })],
    ["POST", /^\/documents\/x12\/generate$/, () => ({ status: 200, body: SAMPLE_850 })],
    ["POST", /^\/documents\/ingest/, (s, _m, q) => {
        const base = s.docs[0];
        const doc: EdiDocument = { ...base, id: `d-new-${s.docs.length}`, partnerAs2Name: q.get("partner") ?? base.partnerAs2Name, direction: (q.get("direction") as EdiDocument["direction"]) ?? "OUTBOUND", status: "CREATED", createdBy: DEMO_USER.username, createdAt: new Date().toISOString(), updatedAt: new Date().toISOString() };
        s.docs.unshift(doc);
        return { status: 201, body: { outcome: "CREATED", document: doc } };
    }],
    ["GET", /^\/documents\/([^/]+)$/, (s, m) => {
        const d = s.docs.find((x) => x.id === decodeURIComponent(m[1]));
        return d ? ok(d) : notFound();
    }],
    ["DELETE", /^\/documents\/([^/]+)$/, (s, m) => {
        s.docs = s.docs.filter((x) => x.id !== decodeURIComponent(m[1]));
        return ok();
    }],
    ["GET", /^\/documents\/([^/]+)\/payload$/, (s, m) => {
        const d = s.docs.find((x) => x.id === decodeURIComponent(m[1]));
        return d ? { status: 200, body: payloadOf(d) } : notFound();
    }],
    ["GET", /^\/documents\/([^/]+)\/storage-status$/, (s, m) => {
        const d = s.docs.find((x) => x.id === decodeURIComponent(m[1]));
        return d ? ok({ database: true, repositoryFile: true, fileName: d.fileName, partnerCopy: d.partnerCopyStatus === "COPIED", partnerCopyStatus: d.partnerCopyStatus }) : notFound();
    }],
    ["GET", /^\/documents\/([^/]+)\/mdn$/, (s, m) => {
        const d = s.docs.find((x) => x.id === decodeURIComponent(m[1]));
        if (!d || !(d.status === "MDN_RECEIVED" || d.status === "MDN_FAILED")) return notFound("El documento no tiene MDN");
        const good = d.status === "MDN_RECEIVED";
        return ok({ direction: d.direction, disposition: good ? "automatic-action/MDN-sent-automatically; processed" : "processed/error: decryption-failed", receivedMic: d.mic, expectedMic: d.mic, micMatches: good, signatureValid: good, receivedAt: d.updatedAt, deliveryMode: "SYNC", deliverySucceeded: true });
    }],

    // Bitácora.
    ["GET", /^\/audit-logs\/event-types$/, (s) => ok([...new Set(s.audit.map((e) => e.eventType))].sort((a, b) => a.localeCompare(b)))],
    ["GET", /^\/audit-logs\/export$/, () => ({ status: 200, body: "\uFEFFfecha_utc;evento;usuario\r\n" })],
    ["GET", /^\/audit-logs$/, (s, _m, q) => ok(page(searchAudit(s, q), q))],

    // Socios.
    ["GET", /^\/catalogs\/algorithms$/, () => ok({
        signing: [{ key: "RSA_SHA256", label: "SHA-256", status: "recommended" }, { key: "RSA_SHA1", label: "SHA-1", status: "legacy" }],
        encryption: [{ key: "AES256", label: "AES-256", status: "recommended" }, { key: "TRIPLE_DES", label: "3DES", status: "legacy" }],
        mic: [{ key: "SHA256", label: "SHA-256", status: "recommended" }, { key: "SHA1", label: "SHA-1", status: "legacy" }],
    })],
    ["GET", /^\/partners$/, (s) => ok(s.partners.filter((p) => p.active))],
    ["GET", /^\/partners\/inactive$/, (s) => ok(s.partners.filter((p) => !p.active))],
    ["GET", /^\/partners\/folder-statuses$/, (s) => ok(s.partners.filter((p) => p.active).map(folderStatus))],
    ["POST", /^\/partners\/complete$/, (s, _m, _q, b) => {
        const input = (b as { partner: Partner }).partner;
        const p: Partner = { ...initialPartners()[0], ...input, id: `p-${s.partners.length + 1}`, endpointUrl: `https://${input.serverAddress}/as2`, active: true };
        s.partners.push(p);
        s.configs.set(p.id, initialConfigs(p));
        audit(s, "PARTNER_CREATED", `Socio ${p.as2Name} registrado`, p.as2Name);
        return { status: 201, body: { partner: p } };
    }],
    ["GET", /^\/partners\/([^/]+)\/(outgoing|incoming|mdn)-config$/, (s, m) => {
        const cfg = s.configs.get(decodeURIComponent(m[1]));
        return cfg ? ok(cfg[m[2] as keyof PartnerConfigs]) : notFound();
    }],
    ["PUT", /^\/partners\/([^/]+)\/(outgoing|incoming|mdn)-config$/, (s, m, _q, b) => {
        const id = decodeURIComponent(m[1]);
        const cfg = s.configs.get(id);
        if (!cfg) return notFound();
        s.configs.set(id, { ...cfg, [m[2]]: b });
        return ok(b);
    }],
    ["GET", /^\/partners\/([^/]+)\/folders$/, (s, m) => {
        const p = partnerById(s, decodeURIComponent(m[1]));
        return p ? ok(folderStatus(p)) : notFound();
    }],
    ["GET", /^\/partners\/([^/]+)\/certificates$/, (s, m) => {
        const p = partnerById(s, decodeURIComponent(m[1]));
        return p ? ok(certificates(p, s.now)) : notFound();
    }],
    ["GET", /^\/partners\/([^/]+)\/certificates\/([^/]+)\/pem$/, () => ({ status: 200, body: "-----BEGIN CERTIFICATE-----\nREVNTw==\n-----END CERTIFICATE-----\n" })],
    ["GET", /^\/partners\/([^/]+)\/document-types$/, (s) => ok(s.types.slice(0, 2).map((t, i) => ({ id: `pdt-${i}`, documentType: t, direction: i === 0 ? "INBOUND" : "OUTBOUND", notes: null, extraFields: {}, expectedResponses: t.responses })))],
    ["PATCH", /^\/partners\/([^/]+)\/status$/, (s, m, _q, b) => {
        const p = partnerById(s, decodeURIComponent(m[1]));
        if (!p) return notFound();
        p.active = Boolean((b as { active?: boolean } | undefined)?.active);
        return ok(p);
    }],
    ["DELETE", /^\/partners\/([^/]+)\/purge$/, (s, m) => {
        s.partners = s.partners.filter((p) => p.id !== decodeURIComponent(m[1]));
        s.configs.delete(decodeURIComponent(m[1]));
        return ok();
    }],
    ["DELETE", /^\/partners\/([^/]+)$/, (s, m) => {
        const p = partnerById(s, decodeURIComponent(m[1]));
        if (!p) return notFound();
        p.active = false;
        return ok();
    }],
    ["PUT", /^\/partners\/([^/]+)$/, (s, m, _q, b) => {
        const p = partnerById(s, decodeURIComponent(m[1]));
        if (!p) return notFound();
        Object.assign(p, b);
        audit(s, "PARTNER_UPDATED", `Socio ${p.as2Name} modificado`, p.as2Name);
        return ok(p);
    }],
    ["GET", /^\/partners\/([^/]+)$/, (s, m) => {
        const p = partnerById(s, decodeURIComponent(m[1]));
        return p ? ok(p) : notFound();
    }],

    // Catálogo EDI.
    ["GET", /^\/catalogs\/document-types$/, (s) => ok(s.types)],

    // Motor AS2 (diagnóstico y envíos simulados).
    ["GET", /^\/as2\/certificate\/info$/, (s) => ok({ as2Id: "PLATAFORMA-DEMO", url: "https://as2.plataforma.example.com/as2/receive", certificate: { subject: "CN=plataforma.example.com", issuer: "CN=CA de demostración", validFrom: new Date(s.now - 90 * DAY).toISOString(), validTo: new Date(s.now + 640 * DAY).toISOString(), fingerprintSha256: "ab".repeat(32), pem: "-----BEGIN CERTIFICATE-----\nREVNTw==\n-----END CERTIFICATE-----\n" } })],
    ["GET", /^\/as2\/certificate\/tls$/, (s) => ok({ subject: "CN=as2.plataforma.example.com", issuer: "CN=CA de demostración", validFrom: new Date(s.now - 30 * DAY).toISOString(), validTo: new Date(s.now + 60 * DAY).toISOString(), fingerprintSha256: "cd".repeat(32), pem: "-----BEGIN CERTIFICATE-----\nREVNTw==\n-----END CERTIFICATE-----\n" })],
    ["POST", /^\/as2\/partner-ping$/, () => ok({ reachable: true, httpStatus: 200, elapsedMs: 84, problem: null })],
    ["GET", /^\/as2\/partner-tls$/, () => ok([])],
    ["POST", /^\/as2\/(partner-test|send)$/, () => ok({ documentId: "d-0001", messageId: "<demo-envio@plataforma.example.com>", status: "MDN_RECEIVED", mic: "q1w2e3r4t5y6u7i8o9p0==", mdnReceived: true, mdnDisposition: "processed", reason: null })],
    ["POST", /^\/as2\/test-send$/, () => ok({ delivered: true, messageId: "<demo-prueba@plataforma.example.com>", httpStatus: 200, elapsedMs: 412, disposition: "automatic-action/MDN-sent-automatically; processed", mdnSigned: true, mdnSignatureValid: true, micSent: "q1w2e3r4t5y6u7i8o9p0==", micReceived: "q1w2e3r4t5y6u7i8o9p0==", micAlgorithm: "sha-256", micMatches: true, originalMessageId: "<demo-prueba@plataforma.example.com>", text: null })],
    ["GET", /^\/as2\/filewatcher\/status$/, (s) => ok({ enabled: true, partners: s.partners.filter((p) => p.active).map((p) => p.as2Name), pending: 0, lastPoll: new Date().toISOString() })],
    ["GET", /^\/as2\/filewatcher\/stats\/([^/]+)$/, () => ok({ Outgoing: 0, Archive: 12, Error: 1, Incoming: 0, MDN: 12 })],
    ["GET", /^\/as2\/filewatcher\/folders\/([^/]+)\/([^/]+)$/, () => ok([])],

    // Alertas: correo y reglas.
    ["GET", /^\/smtp-config$/, (s) => ok(s.smtp)],
    ["PUT", /^\/smtp-config$/, (s, _m, _q, b) => {
        // La contraseña no se guarda ni se devuelve, como en el servicio real.
        const rest = Object.fromEntries(Object.entries(b as Record<string, unknown>).filter(([k]) => k !== "password" && k !== "clearPassword"));
        s.smtp = { ...s.smtp, ...rest, passwordSet: true, updatedAt: new Date().toISOString(), updatedBy: DEMO_USER.username };
        return ok(s.smtp);
    }],
    ["POST", /^\/smtp-config\/test$/, (s, _m, _q, b) => ok({ sent: true, to: (b as { to: string }).to, server: `${s.smtp.host}:${s.smtp.port}`, elapsedMs: 120 })],
    ["GET", /^\/alerts\/rules$/, (s) => ok(s.rules)],
    ["GET", /^\/alerts\/notifications$/, (_s, _m, q) => ok({ items: [], total: 0, page: Number(q.get("page") ?? 0), size: Number(q.get("size") ?? 20) })],
];

/** Responde una petición de la consola con los datos ficticios. Sin ruta conocida, 404. */
export function handle(s: DemoState, method: string, url: string, body: unknown): DemoResponse {
    const parsed = new URL(url, "https://demo.example.com");
    const path = parsed.pathname.replace(/^\/api(?=\/)/, "");
    for (const [m, re, handler] of routes) {
        const match = m === method ? re.exec(path) : null;
        if (match) return handler(s, match, parsed.searchParams, body);
    }
    return { status: 404, body: { status: 404, code: "NOT_IN_DEMO", message: "Esta acción no está disponible en la demostración" } };
}
