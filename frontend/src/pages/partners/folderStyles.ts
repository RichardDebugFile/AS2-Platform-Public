import type { FolderState } from "../../store/partnersStore";

/** Color de la etiqueta de cada etapa de carpetas (lista y panel del socio); la salud usa el indicador de estado. */
export const STATE_COLOR: Record<FolderState, string> = { LOCAL: "default", SAMBA_LINKED: "blue", PRODUCTION: "green" };
