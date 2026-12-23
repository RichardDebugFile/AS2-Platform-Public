/**
 * Formatos en que se entrega el certificado público de la plataforma al socio (AS2-167).
 * .cer va en DER (binario), el formato que esperan la mayoría de los servidores AS2;
 * .crt y .pem van en PEM (texto Base64).
 */
const TYPES: Record<string, string> = {
    cer: "application/pkix-cert",
    crt: "application/x-x509-ca-cert",
    pem: "application/x-pem-file",
};

/** Bytes DER del primer certificado de un texto PEM. */
export function pemToDer(pem: string): Uint8Array<ArrayBuffer> {
    const match = /-----BEGIN CERTIFICATE-----([\s\S]*?)-----END CERTIFICATE-----/.exec(pem);
    if (!match) throw new Error("El texto no contiene un certificado PEM");
    const binary = atob(match[1].replaceAll(/\s/g, ""));
    const der = new Uint8Array(binary.length);
    for (let i = 0; i < binary.length; i++) der[i] = binary.codePointAt(i) ?? 0;
    return der;
}

export function certificateBlob(pem: string, fileName: string): Blob {
    const ext = fileName.slice(fileName.lastIndexOf(".") + 1).toLowerCase();
    const type = TYPES[ext] ?? TYPES.pem;
    return ext === "cer" ? new Blob([pemToDer(pem)], { type }) : new Blob([pem], { type });
}

export function downloadCertificate(pem: string, fileName: string): void {
    const url = URL.createObjectURL(certificateBlob(pem, fileName));
    const link = document.createElement("a");
    link.href = url;
    link.download = fileName;
    link.click();
    URL.revokeObjectURL(url);
}

/** Huella en pares hexadecimales separados por dos puntos, como la muestran openssl y los socios. */
export function groupFingerprint(hex: string): string {
    return (hex.toUpperCase().match(/.{1,2}/g) ?? []).join(":");
}
