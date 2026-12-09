import type { DocumentStatus } from "../service/documentsApi";
import type { IndicatorLevel } from "./StatusIndicator";

/**
 * Tabla única de niveles de estado de la consola (HU-25, AS2-147). Los documentos siguen la misma
 * clasificación que el tablero del backend (`Dashboard.outcome`): correcto, con error, repetido y el
 * resto en curso. Antes "Recibido" se pintaba de verde en Documentos y contaba como "en curso" en
 * Inicio (AS2-145, H11).
 */
const DOCUMENT_LEVEL: Record<DocumentStatus, IndicatorLevel> = {
    CREATED: "progress",
    RECEIVED: "progress",
    SENT: "progress",
    MDN_PENDING: "progress",
    MDN_RECEIVED: "ok",
    VALIDATED: "ok",
    DELIVERED: "ok",
    SEND_FAILED: "error",
    MDN_FAILED: "error",
    VALIDATION_FAILED: "error",
    DELIVERY_FAILED: "error",
    PROCESSING_FAILED: "error",
    DUPLICATE: "neutral",
};

export function documentStatusLevel(status: DocumentStatus): IndicatorLevel {
    return DOCUMENT_LEVEL[status] ?? "neutral";
}

/** La copia en la carpeta del socio es lo normal: solo se destaca cuando quedó pendiente (H11). */
export function copyNeedsAttention(status: "COPIED" | "PENDING" | "WATCHER_MANAGED"): boolean {
    return status === "PENDING";
}

export function folderHealthLevel(health: "OK" | "MISSING" | "NO_ACCESS" | "ERROR"): IndicatorLevel {
    if (health === "OK") return "ok";
    return health === "ERROR" ? "error" : "warning";
}

export function validityLevel(validity: "VALID" | "EXPIRING" | "EXPIRED" | "NOT_YET_VALID"): IndicatorLevel {
    switch (validity) {
        case "VALID":
            return "ok";
        case "EXPIRING":
            return "warning";
        case "EXPIRED":
            return "error";
        default:
            return "neutral";
    }
}
