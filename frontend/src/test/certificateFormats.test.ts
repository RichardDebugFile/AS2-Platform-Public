import { certificateBlob, groupFingerprint, pemToDer } from "../pages/system/certificateFormats";

const pem = "-----BEGIN CERTIFICATE-----\nAAEC\n/w==\n-----END CERTIFICATE-----\n";

it("convierte el PEM en los bytes DER del certificado", () => {
    expect(Array.from(pemToDer(pem))).toEqual([0, 1, 2, 255]);
});

it("toma solo el primer certificado y rechaza un texto sin certificado", () => {
    expect(Array.from(pemToDer(pem + "-----BEGIN CERTIFICATE-----\nBQ==\n-----END CERTIFICATE-----\n"))).toEqual([0, 1, 2, 255]);
    expect(() => pemToDer("no es un certificado")).toThrow("certificado PEM");
});

it("entrega .cer en DER y .crt o .pem en texto", async () => {
    const cer = certificateBlob(pem, "as2-public.cer");
    expect(cer.type).toBe("application/pkix-cert");
    expect(Array.from(new Uint8Array(await cer.arrayBuffer()))).toEqual([0, 1, 2, 255]);
    const crt = certificateBlob(pem, "as2-public.CRT");
    expect(crt.type).toBe("application/x-x509-ca-cert");
    expect(await crt.text()).toBe(pem);
    expect(certificateBlob(pem, "as2-public.pem").type).toBe("application/x-pem-file");
    expect(certificateBlob(pem, "sin-extension").type).toBe("application/x-pem-file");
});

it("agrupa la huella en pares hexadecimales", () => {
    expect(groupFingerprint("0a1b2c")).toBe("0A:1B:2C");
    expect(groupFingerprint("")).toBe("");
});
