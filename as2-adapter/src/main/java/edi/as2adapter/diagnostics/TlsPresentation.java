package edi.as2adapter.diagnostics;

import edi.as2adapter.as2.As2Exception;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.Socket;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

final class TlsPresentation {

    private TlsPresentation() {}

    /** Lee lo presentado por el servidor y aborta el saludo sin intercambiar datos AS2 ni HTTP. */
    static List<CertificateInfo> inspect(URI target, int timeoutMillis) throws IOException {
        if (!"https".equalsIgnoreCase(target.getScheme())) return List.of();
        int port = target.getPort() == -1 ? 443 : target.getPort();
        PresentedChain chain = new PresentedChain();
        try {
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, new TrustManager[] {chain}, null);
            handshake(context, target.getHost(), port, timeoutMillis);
        } catch (GeneralSecurityException e) {
            throw new As2Exception("No se pudo inspeccionar el certificado TLS", e);
        } catch (SSLException e) {
            if (chain.certificates.isEmpty()) throw e;
        }
        return chain.certificates.stream().map(TlsPresentation::info).toList();
    }

    private static void handshake(SSLContext context, String host, int port, int timeoutMillis) throws IOException {
        try (Socket tcp = new Socket()) {
            tcp.connect(new InetSocketAddress(host, port), timeoutMillis);
            inspectPeer(context, tcp, host, port, timeoutMillis);
        }
    }

    private static void inspectPeer(SSLContext context, Socket tcp, String host, int port, int timeoutMillis)
            throws IOException {
        try (SSLSocket tls = (SSLSocket) context.getSocketFactory().createSocket(tcp, host, port, false)) {
            tls.setSoTimeout(timeoutMillis);
            tls.startHandshake();
        }
    }

    static CertificateInfo info(X509Certificate cert) {
        try {
            byte[] der = cert.getEncoded();
            String pem = "-----BEGIN CERTIFICATE-----\n"
                    + Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(der)
                    + "\n-----END CERTIFICATE-----\n";
            String fingerprint = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(der));
            return new CertificateInfo(cert.getSubjectX500Principal().getName(), cert.getIssuerX500Principal().getName(),
                    cert.getNotBefore().toInstant(), cert.getNotAfter().toInstant(), fingerprint, pem);
        } catch (GeneralSecurityException e) {
            throw new As2Exception("No se pudo exportar el certificado público", e);
        }
    }

    record CertificateInfo(String subject, String issuer, Instant validFrom, Instant validTo,
                           String fingerprintSha256, String pem) {}

    private static final class PresentedChain implements X509TrustManager {
        private List<X509Certificate> certificates = List.of();

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            certificates = List.of(chain);
            throw new CertificateException("Cadena TLS capturada para inspección");
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            throw new CertificateException("La inspección no autentica clientes");
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    }
}
