package edi.as2adapter.diagnostics;

import edi.as2adapter.as2.As2Exception;
import edi.as2adapter.as2.LocalIdentity;
import edi.as2adapter.outbound.OutboundService;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/as2")
class DiagnosticsController {

    private final PartnerDiagnostics diagnostics;
    private final LocalIdentity identity;
    private final String publicUrl;
    private final String tlsUrl;

    DiagnosticsController(PartnerDiagnostics diagnostics, LocalIdentity identity,
                          @Value("${AS2_PUBLIC_URL:https://localhost/as2/receive}") String publicUrl,
                          @Value("${AS2_PUBLIC_TLS_URL:}") String tlsUrl) {
        this.diagnostics = diagnostics;
        this.identity = identity;
        this.publicUrl = publicUrl;
        this.tlsUrl = tlsUrl.isBlank() ? publicUrl : tlsUrl;
    }

    @PostMapping("/partner-ping")
    PartnerDiagnostics.Ping ping(@RequestParam String partner) {
        return diagnostics.ping(partner);
    }

    @GetMapping("/partner-tls")
    List<TlsPresentation.CertificateInfo> presentedTls(@RequestParam String partner) throws IOException {
        return diagnostics.presentedTls(partner);
    }

    @PostMapping("/partner-test")
    OutboundService.Outcome test(@RequestParam String partner,
                                 @RequestParam(defaultValue = "false") boolean confirmProduction,
                                 @RequestHeader(value = "X-User-Name", required = false) String user,
                                 @RequestHeader(value = "X-User-Admin", defaultValue = "false") boolean admin) {
        return diagnostics.sendTest(partner, user, admin, confirmProduction);
    }

    @GetMapping("/certificate/info")
    Profile info() {
        return new Profile(identity.as2Id(), publicUrl, TlsPresentation.info(identity.get().certificate()));
    }

    @GetMapping(value = {"/certificate/export", "/certificate/download"}, produces = MediaType.TEXT_PLAIN_VALUE)
    ResponseEntity<String> export() {
        return download(info().certificate(), "as2-public.pem");
    }

    @GetMapping("/certificate/tls")
    TlsPresentation.CertificateInfo publicTls() throws IOException {
        return TlsPresentation.inspect(OutboundService.endpoint(tlsUrl), 5000).stream().findFirst()
                .orElseThrow(() -> new As2Exception("El endpoint público no presenta un certificado TLS"));
    }

    @GetMapping(value = "/certificate/tls/download", produces = MediaType.TEXT_PLAIN_VALUE)
    ResponseEntity<String> exportTls() throws IOException {
        return download(publicTls(), "tls-public.pem");
    }

    private static ResponseEntity<String> download(TlsPresentation.CertificateInfo cert, String name) {
        return ResponseEntity.ok().header("Content-Disposition", "attachment; filename=\"" + name + "\"").body(cert.pem());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, String>> badInput(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler({As2Exception.class, IOException.class})
    ResponseEntity<Map<String, String>> unavailable(Exception e) {
        String message = e instanceof As2Exception ? e.getMessage() : "No se pudo consultar el certificado TLS";
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of("error", message));
    }

    record Profile(String as2Id, String url, TlsPresentation.CertificateInfo certificate) {}
}
