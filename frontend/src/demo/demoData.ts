import type { AuditEvent } from "../store/auditStore";
import type { Certificate } from "../store/certificatesStore";
import type { FolderStatus, Partner, PartnerConfigs } from "../store/partnersStore";
import type { User } from "../store/usersStore";
import type { DocumentType } from "../service/documentTypesApi";
import type { DocumentStatus, EdiDocument } from "../service/documentsApi";
import type { SmtpConfig } from "../service/smtpApi";

/**
 * Datos ficticios de la consola de demostración (HU-23, AS2-164). Nombres inventados, dominios
 * example.com e IP de documentación (192.0.2.x): nada corresponde a una empresa ni a un socio real.
 */

const DAY = 86_400_000;

/** Generador pseudoaleatorio con semilla: la demo muestra siempre los mismos datos. */
export function seeded(seed: number): () => number {
    let s = seed >>> 0;
    return () => {
        s = (s * 1664525 + 1013904223) >>> 0;
        return s / 2 ** 32;
    };
}

export const DEMO_USER = { username: "demo", email: "demo@example.com", roles: ["ADMIN" as const] };

const partner = (id: string, as2Name: string, name: string, type: Partner["partnerType"], host: string): Partner => ({
    id,
    as2Name,
    partnerName: name,
    partnerAs2Name: `${as2Name}-AS2`,
    partnerType: type,
    serverAddress: host,
    port: 443,
    transportType: "HTTPS",
    path: "/as2",
    endpointUrl: `https://${host}/as2`,
    hasBasicAuthPassword: false,
    signingAlgorithm: "RSA_SHA256",
    encryptionAlgorithm: "AES256",
    micAlgorithm: "SHA256",
    compressionEnabled: false,
    requestMdn: true,
    requestSignedMdn: true,
    mdnMode: "SYNC",
    validateCertificate: true,
    validateSignature: true,
    validateMic: true,
    sharedFolderName: as2Name.replaceAll("-", ""),
    contactName: "Contacto de ejemplo",
    contactEmail: `edi@${host.endsWith("example.com") ? host.split(".").slice(-3).join(".") : "example.com"}`,
    alertOnFailure: true,
    folderState: "LOCAL",
    active: true,
    createdBy: "demo",
    createdAt: "2026-09-01T15:00:00Z",
});

export function initialPartners(): Partner[] {
    return [
        partner("p-andes", "FLORES-ANDES", "Flores de los Andes (ficticio)", "CUSTOMER", "as2.andes.example.com"),
        partner("p-norte", "DISTRIB-NORTE", "Distribuidora Norte (ficticio)", "DISTRIBUTOR", "edi.norte.example.com"),
        partner("p-sur", "MAYORISTA-SUR", "Mayorista del Sur (ficticio)", "SUPPLIER", "192.0.2.44"),
        { ...partner("p-viejo", "SOCIO-ANTERIOR", "Socio dado de baja (ficticio)", "CUSTOMER", "192.0.2.10"), active: false },
    ];
}

export function initialConfigs(p: Partner): PartnerConfigs {
    const root = `/data/partners/${p.as2Name}`;
    return {
        outgoing: { localFolder: `${root}/Outgoing`, sendingMode: "REGULAR", archiveMode: "MOVE", archiveFolder: `${root}/Archive`, mimeType: "APPLICATION_EDI_X12" },
        incoming: { incomingFolder: `${root}/Incoming` },
        mdn: { localFolder: `${root}/MDN`, receiptType: "SIGNED", deliveryMode: "SYNC" },
    };
}

export function folderStatus(p: Partner): FolderStatus {
    const names = ["Outgoing", "Archive", "Error", "Incoming", "MDN", "Certs"];
    return {
        partnerId: p.id,
        as2Name: p.as2Name,
        folderState: p.folderState ?? "LOCAL",
        sharedFolderName: p.sharedFolderName ?? null,
        health: "OK",
        folders: names.map((n) => ({ name: n, path: `/data/partners/${p.as2Name}/${n}`, exists: true, readable: true, writable: true, linked: false })),
        problems: [],
    };
}

export function certificates(p: Partner, now: number): Certificate[] {
    const days = p.id === "p-norte" ? 12 : 300;
    const cert = (usage: Certificate["keyUsage"], i: number): Certificate => ({
        id: `${p.id}-c${i}`,
        partnerId: p.id,
        keyUsage: usage,
        issuedTo: `${p.as2Name.toLowerCase()}.example.com`,
        issuedBy: "CA de demostración (ficticia)",
        subjectDn: `CN=${p.as2Name.toLowerCase()}.example.com, O=${p.partnerName}`,
        issuerDn: "CN=CA de demostración, O=Ejemplo",
        serialNumber: `0${i}A1B2C3`,
        fingerprintSha256: `${p.id}${i}`.padEnd(64, "0").replace(/[^0-9a-f]/g, "a"),
        validFrom: new Date(now - 60 * DAY).toISOString(),
        validTo: new Date(now + days * DAY).toISOString(),
        validity: days <= 30 ? "EXPIRING" : "VALID",
        daysToExpire: days,
        active: true,
        preferred: true,
        createdBy: "demo",
        createdAt: new Date(now - 60 * DAY).toISOString(),
    });
    return [cert("ENCRYPTION", 1), cert("SIGNATURE", 2)];
}

const INBOUND: DocumentStatus[] = ["DELIVERED", "DELIVERED", "VALIDATED", "RECEIVED", "VALIDATION_FAILED", "DUPLICATE"];
const OUTBOUND: DocumentStatus[] = ["MDN_RECEIVED", "MDN_RECEIVED", "MDN_RECEIVED", "SENT", "MDN_PENDING", "SEND_FAILED", "MDN_FAILED"];
const TYPES = ["850", "856", "810", "997"];

/** Documentos de los últimos 60 días, con más tráfico en los días laborables. */
export function initialDocuments(now: number): EdiDocument[] {
    const rnd = seeded(2026);
    const partners = initialPartners().filter((p) => p.active);
    const docs: EdiDocument[] = [];
    for (let d = 59; d >= 0; d--) {
        const count = 1 + Math.floor(rnd() * 4);
        for (let k = 0; k < count; k++) {
            const p = partners[Math.floor(rnd() * partners.length)];
            const outbound = rnd() < 0.5;
            const pool = outbound ? OUTBOUND : INBOUND;
            const status = pool[Math.floor(rnd() * pool.length)];
            const created = now - d * DAY - Math.floor(rnd() * 8 * 3_600_000);
            const n = docs.length + 1;
            const control = String(100000 + n).padStart(9, "0");
            docs.push({
                id: `d-${String(n).padStart(4, "0")}`,
                partnerAs2Name: p.as2Name,
                direction: outbound ? "OUTBOUND" : "INBOUND",
                typeCode: TYPES[Math.floor(rnd() * TYPES.length)],
                version: "4010",
                as2From: outbound ? "PLATAFORMA-DEMO" : `${p.as2Name}-AS2`,
                as2To: outbound ? `${p.as2Name}-AS2` : "PLATAFORMA-DEMO",
                messageId: `<demo-${n}@plataforma.example.com>`,
                isaControl: control,
                gsControl: String(n),
                stControl: String(n).padStart(4, "0"),
                mic: status === "MDN_RECEIVED" ? "q1w2e3r4t5y6u7i8o9p0==" : null,
                micAlgorithm: status === "MDN_RECEIVED" ? "sha-256" : null,
                signingAlgorithm: "RSA_SHA256",
                encryptionAlgorithm: "AES256",
                sizeBytes: 380 + Math.floor(rnd() * 900),
                sha256: control.padEnd(64, "f"),
                status,
                validationDetail: status === "VALIDATION_FAILED" ? "Falta el segmento obligatorio BEG" : null,
                attributes: null,
                fileName: `EDI_${control}.edi`,
                partnerCopyStatus: outbound ? null : "COPIED",
                createdBy: outbound ? "operador" : "as2-adapter",
                createdAt: new Date(created).toISOString(),
                updatedAt: new Date(created + 60_000).toISOString(),
            });
        }
    }
    return docs.reverse();
}

export function auditFor(docs: EdiDocument[]): AuditEvent[] {
    const detail: Partial<Record<DocumentStatus, string>> = {
        SEND_FAILED: "El socio respondió HTTP 503 en https://edi.norte.example.com/as2",
        MDN_FAILED: "El MDN informa: processed/error: decryption-failed",
        VALIDATION_FAILED: "Falta el segmento obligatorio BEG",
    };
    const events: AuditEvent[] = [];
    for (const d of docs) {
        const failed = d.status in detail;
        events.push({
            id: `e-${d.id}`,
            occurredAt: d.updatedAt,
            eventType: failed ? (d.direction === "INBOUND" ? "DOCUMENT_RECEIVE_FAILED" : "DOCUMENT_SEND_FAILED") : d.direction === "INBOUND" ? "DOCUMENT_RECEIVED" : "DOCUMENT_SENT",
            status: failed ? "FAILURE" : "SUCCESS",
            actor: d.createdBy ?? "sistema",
            source: d.direction === "OUTBOUND" ? "as2-adapter" : "documents-service",
            partnerAs2Name: d.partnerAs2Name,
            messageId: d.messageId,
            detail: failed ? (detail[d.status] ?? null) : `Documento ${d.typeCode} registrado`,
            changes: {},
        });
    }
    return events;
}

export function initialUsers(): User[] {
    return [
        { id: "u-1", username: "demo", email: "demo@example.com", roles: ["ADMIN"], active: true, mfaEnabled: false },
        { id: "u-2", username: "operador", email: "operador@example.com", roles: ["OPERATOR"], active: true, mfaEnabled: true },
        { id: "u-3", username: "auditor", email: "auditor@example.com", roles: ["AUDITOR"], active: true, mfaEnabled: false },
    ];
}

export function documentTypes(): DocumentType[] {
    const ref = (code: string, name: string) => ({ id: `t-${code}`, standard: "X12" as const, code, version: "4010", name });
    const ack = ref("997", "Acuse funcional");
    return [
        { ...ref("850", "Orden de compra"), description: "Pedido del cliente", responses: [ack], partnerCount: 3 },
        { ...ref("856", "Aviso de despacho"), description: null, responses: [ack], partnerCount: 2 },
        { ...ref("810", "Factura"), description: null, responses: [ack], partnerCount: 2 },
        { ...ack, description: null, responses: [], partnerCount: 3 },
    ];
}

export function smtpConfig(now: number): SmtpConfig {
    return {
        configured: true,
        host: "smtp.example.com",
        port: 587,
        security: "STARTTLS",
        username: "alertas",
        passwordSet: true,
        fromAddress: "alertas@example.com",
        fromName: "Plataforma AS2/EDI (demo)",
        updatedAt: new Date(now - 5 * DAY).toISOString(),
        updatedBy: "demo",
    };
}

/** Contenido X12 de un documento ficticio, coherente con sus números de control. */
export function payloadOf(d: EdiDocument): string {
    const date = d.createdAt.slice(2, 10).replaceAll("-", "");
    return [
        `ISA*00*          *00*          *12*${(d.as2From ?? "").padEnd(15)}*12*${(d.as2To ?? "").padEnd(15)}*${date}*0930*U*00401*${d.isaControl}*0*T*>~`,
        `GS*PO*${d.as2From}*${d.as2To}*20${date}*0930*${d.gsControl}*X*004010~`,
        `ST*${d.typeCode}*${d.stControl}~`,
        "BEG*00*SA*OC-DEMO-001**20261101~",
        "N1*BY*Comprador de ejemplo*92*COMP-01~",
        "PO1*1*120*EA*0.85**VP*ROSA-ROJA-60~",
        "CTT*1~",
        `SE*6*${d.stControl}~`,
        `GE*1*${d.gsControl}~`,
        `IEA*1*${d.isaControl}~`,
        "",
    ].join("\n");
}
