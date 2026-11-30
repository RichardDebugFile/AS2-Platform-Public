package edi.as2adapter.diagnostics;

import edi.as2adapter.as2.LocalIdentity;
import edi.as2adapter.documents.As2Documents;
import edi.as2adapter.outbound.OutboundService;
import edi.as2adapter.partner.PartnerCertificates;
import edi.as2adapter.partner.PartnerDirectory;
import edi.as2adapter.partner.PartnerDirectory.Agreement;
import edi.as2adapter.partner.PartnerTls;
import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
class PartnerDiagnostics {

    private static final int INSPECTION_TIMEOUT_MS = 5000;
    private final PartnerDirectory partners;
    private final PartnerTls tls;
    private final OutboundService outbound;
    private final As2Documents documents;
    private final LocalIdentity identity;

    PartnerDiagnostics(PartnerDirectory partners, PartnerTls tls, OutboundService outbound, As2Documents documents,
                       LocalIdentity identity) {
        this.partners = partners;
        this.tls = tls;
        this.outbound = outbound;
        this.documents = documents;
        this.identity = identity;
    }

    Ping ping(String name) {
        var partner = agreement(name).partner();
        URI target = OutboundService.endpoint(partner.endpointUrl());
        List<X509Certificate> trust = "https".equalsIgnoreCase(target.getScheme())
                ? PartnerCertificates.current(partners.certificates(partner.id(), "SSL"), Instant.now()) : List.of();
        Duration connect = OutboundService.timeout(partner.connectionTimeoutSeconds(), 10);
        var request = HttpRequest.newBuilder(target).timeout(OutboundService.timeout(partner.readTimeoutSeconds(), 60))
                .GET().build();
        long start = System.nanoTime();
        try (var http = tls.client(partner.id(), target, connect, trust)) {
            int code = http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            return new Ping(true, code, elapsed(start), null);
        } catch (IOException e) {
            return new Ping(false, null, elapsed(start), connectionProblem(e));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Ping(false, null, elapsed(start), "INTERRUPTED");
        }
    }

    List<TlsPresentation.CertificateInfo> presentedTls(String name) throws IOException {
        return TlsPresentation.inspect(OutboundService.endpoint(agreement(name).partner().endpointUrl()),
                INSPECTION_TIMEOUT_MS);
    }

    OutboundService.Outcome sendTest(String name, String user, boolean admin, boolean confirmProduction) {
        Agreement agreement = agreement(name);
        var partner = agreement.partner();
        if ((partner.folderState() == null || "PRODUCTION".equals(partner.folderState()))
                && !(admin && confirmProduction)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "La prueba a un socio en producción requiere confirmación de un administrador");
        }
        if (!partner.requestMdn()) throw new IllegalArgumentException("Active el MDN en el acuerdo para comprobarlo");
        String receiver = partner.partnerAs2Name();
        if (receiver == null || receiver.isBlank()) receiver = partner.as2Name();
        byte[] test = documents.connectivityAck(identity.as2Id(), receiver);
        return outbound.send(agreement, test, "conectividad-997.edi", user);
    }

    private Agreement agreement(String name) {
        Agreement agreement = partners.find(name);
        if (agreement == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Socio AS2 activo no encontrado");
        return agreement;
    }

    private static long elapsed(long start) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    static String connectionProblem(IOException error) {
        return switch (error) {
            case SSLException _ -> "TLS";
            case HttpTimeoutException _ -> "TIMEOUT";
            case UnknownHostException _ -> "DNS";
            case ConnectException e -> dnsCause(e) ? "DNS" : "CONNECTION";
            default -> "IO";
        };
    }

    private static boolean dnsCause(Throwable cause) {
        for (Throwable current = cause; current != null; current = current.getCause()) {
            if (current instanceof UnknownHostException || current instanceof UnresolvedAddressException) return true;
        }
        return false;
    }

    record Ping(boolean reachable, Integer httpStatus, long elapsedMs, String problem) {}
}
