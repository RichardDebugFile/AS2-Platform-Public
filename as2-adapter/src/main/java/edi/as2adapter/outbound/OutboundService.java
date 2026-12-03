package edi.as2adapter.outbound;

import edi.as2adapter.as2.As2Client;
import edi.as2adapter.as2.As2Exception;
import edi.as2adapter.as2.LocalIdentity;
import edi.as2adapter.as2.MessageBuilder;
import edi.as2adapter.as2.OutboundMessage;
import edi.as2adapter.as2.SendResult;
import edi.as2adapter.audit.AuditClient;
import edi.as2adapter.audit.AuditEvent;
import edi.as2adapter.documents.As2Documents;
import edi.as2adapter.partner.PartnerCertificates;
import edi.as2adapter.partner.PartnerDirectory;
import edi.as2adapter.partner.PartnerDirectory.Agreement;
import edi.as2adapter.partner.PartnerDirectory.Partner;
import edi.as2adapter.partner.PartnerTls;
import java.net.URI;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class OutboundService {

    public static final String X12 = "application/edi-x12";
    private static final String RECEIPT_DELIVERY_OPTION = "Receipt-Delivery-Option";
    private static final String FAILED = "SEND_FAILED";
    private static final String MDN_FAILED = "MDN_FAILED";
    private static final String MDN_PENDING = "MDN_PENDING";
    private final PartnerDirectory partners;
    private final PartnerCertificates certificates;
    private final PartnerTls tls;
    private final LocalIdentity identity;
    private final As2Documents documents;
    private final AuditClient audit;
    private final MessageBuilder builder = new MessageBuilder(Clock.systemUTC());
    @Value("${AS2_PUBLIC_URL:https://localhost/as2/receive}")
    private String publicUrl = "https://localhost/as2/receive";

    @Value("${AS2_MDN_CALLBACK_URL:}")
    private String receiptCallback = "";

    public OutboundService(PartnerDirectory partners, PartnerCertificates certificates, PartnerTls tls,
                           LocalIdentity identity, As2Documents documents, AuditClient audit) {
        this.partners = partners;
        this.certificates = certificates;
        this.tls = tls;
        this.identity = identity;
        this.documents = documents;
        this.audit = audit;
    }

    public Outcome send(String as2Name, byte[] content, String fileName, String user) {
        Agreement agreement = partners.find(as2Name);
        if (agreement == null) throw new IllegalArgumentException("Socio AS2 activo no encontrado");
        return send(agreement, content, fileName, user);
    }

    public Outcome send(Agreement agreement, byte[] content, String fileName, String user) {
        return send(agreement, content, fileName, user, false);
    }

    public Outcome sendWatched(String as2Name, byte[] content, String fileName) {
        Agreement agreement = partners.find(as2Name);
        if (agreement == null) throw new IllegalArgumentException("Socio AS2 activo no encontrado");
        return send(agreement, content, fileName, null, true);
    }

    private Outcome send(Agreement agreement, byte[] content, String fileName, String user, boolean watched) {
        var partner = agreement.partner();
        URI target = endpoint(partner.endpointUrl());
        var outgoing = agreement.outgoing();
        if (outgoing != null && outgoing.compression()) {
            throw new IllegalArgumentException("La compresión AS2 del socio requiere una configuración sin compresión");
        }
        var receipt = receiptPolicy(agreement, watched);
        var algorithms = algorithms(agreement);
        var instant = Instant.now();
        var recipients = certificates.recipients(partners.certificates(partner.id(), "ENCRYPTION"), instant);
        if (recipients.isEmpty()) throw new IllegalArgumentException("Cargue un certificado de cifrado activo del socio");
        List<X509Certificate> signers = receipt.requested()
                ? PartnerCertificates.current(partners.certificates(partner.id(), "SIGNATURE"), instant) : List.of();
        if (receipt.signed() && signers.isEmpty()) throw new IllegalArgumentException("Cargue un certificado de firma activo del socio");

        String to = first(partner.partnerAs2Name(), partner.as2Name());
        var options = new MessageBuilder.Options(algorithms.signing().replace("RSA_", ""),
                first(partner.micAlgorithm(), MessageBuilder.MIC_ALGORITHM), algorithms.encryption(), recipients,
                receipt.requested(), receipt.signed());
        var request = new MessageBuilder.Request(identity.as2Id(), to, identity.receiptAddress(),
                content, X12, fileName, identity.get(), recipients.getFirst());
        OutboundMessage message = builder.build(request, options);
        if (receipt.asynchronous()) message = withCallback(message);
        var headers = Map.of(
                "Message-ID", message.messageId(), "AS2-From", identity.as2Id(), "AS2-To", to,
                "X-MIC", message.mic(), "X-MIC-Algorithm", message.micAlgorithm(),
                "X-Signing-Algorithm", algorithms.signing(), "X-Encryption-Algorithm", algorithms.encryption());
        var stored = watched ? documents.ingestWatched(partner.as2Name(), content, headers)
                : documents.ingest(partner.as2Name(), "OUTBOUND", content, headers, user);

        if (stored.duplicate() || !"CREATED".equals(stored.document().status())) {
            return new Outcome(stored.document().id(), message.messageId(), stored.document().status(),
                    message.mic(), false, null, "El documento no superó la validación X12 del repositorio");
        }
        SendResult result;
        if (receipt.asynchronous()) documents.complete(stored.document().id(), new As2Documents.Result(MDN_PENDING, null, null));
        try {
            result = transmit(partner, target, message, options, signers, instant, watched || partner.validateMic());
        } catch (As2Exception e) {
            return complete(partner.as2Name(), stored.document().id(), message, null, e.getMessage());
        }
        if (receipt.asynchronous()) {
            return new Outcome(stored.document().id(), message.messageId(), MDN_PENDING, message.mic(), false, null, null);
        }
        return complete(partner.as2Name(), stored.document().id(), message, result, result.rejection());
    }

    private static ReceiptPolicy receiptPolicy(Agreement agreement, boolean watched) {
        if (watched) return new ReceiptPolicy(true, false, true);
        boolean requested = agreement.partner().requestMdn();
        boolean asynchronous = requested && asynchronousMdn(agreement);
        boolean signed = requested && (asynchronous || requestsSignedMdn(agreement));
        return new ReceiptPolicy(requested, asynchronous, signed);
    }

    private record ReceiptPolicy(boolean requested, boolean asynchronous, boolean signed) {}

    private static boolean asynchronousMdn(Agreement agreement) {
        var mdn = agreement.mdn();
        return "ASYNC".equals(mdn == null ? agreement.partner().mdnMode() : mdn.deliveryMode());
    }

    private static Algorithms algorithms(Agreement agreement) {
        var partner = agreement.partner();
        var outgoing = agreement.outgoing();
        String signing = outgoing == null ? partner.signingAlgorithm()
                : first(outgoing.signingAlgorithm(), partner.signingAlgorithm());
        String encryption = outgoing == null ? partner.encryptionAlgorithm()
                : first(outgoing.encryptionAlgorithm(), partner.encryptionAlgorithm());
        return new Algorithms(first(signing, "RSA_SHA256"), first(encryption, "AES256"));
    }

    private record Algorithms(String signing, String encryption) {}

    private static boolean requestsSignedMdn(Agreement agreement) {
        var mdn = agreement.mdn();
        return mdn == null ? agreement.partner().requestSignedMdn() : "SIGNED".equals(mdn.receiptType());
    }

    private OutboundMessage withCallback(OutboundMessage message) {
        URI callback = receiptCallback.isBlank() ? endpoint(publicUrl).resolve("/internal/as2/mdn-callback")
                : endpoint(receiptCallback);
        var headers = new HashMap<>(message.httpHeaders());
        headers.put(RECEIPT_DELIVERY_OPTION, callback.toASCIIString());
        return new OutboundMessage(message.messageId(), Map.copyOf(headers), message.body(), message.mic(),
                message.micAlgorithm());
    }

    private SendResult transmit(Partner partner, URI target, OutboundMessage message, MessageBuilder.Options options,
                                List<X509Certificate> signers, Instant instant, boolean validateMic) {
        List<X509Certificate> tlsCertificates = "https".equalsIgnoreCase(target.getScheme())
                ? PartnerCertificates.current(partners.certificates(partner.id(), "SSL"), instant) : List.of();
        boolean synchronousReceipt = options.requestMdn() && !message.httpHeaders().containsKey(RECEIPT_DELIVERY_OPTION);
        try (var http = tls.client(partner.id(), target, timeout(partner.connectionTimeoutSeconds(), 10), tlsCertificates)) {
            return new As2Client(http, timeout(partner.readTimeoutSeconds(), 60))
                    .send(target, message, signers, synchronousReceipt, options.signedMdn(), validateMic);
        }
    }

    private Outcome complete(String partner, UUID documentId, OutboundMessage message, SendResult result, String error) {
        var mdn = result == null ? null : result.mdn();
        String status = mdn == null ? "DELIVERED" : "MDN_RECEIVED";
        boolean badMic = result != null && result.micRejected();
        if (error != null) status = badMic ? MDN_FAILED : FAILED;
        As2Documents.Receipt receipt = null;
        if (mdn != null && mdn.disposition() != null) {
            Boolean signatureValid = mdn.signed() ? mdn.signatureValid() : null;
            receipt = new As2Documents.Receipt(mdn.disposition(), mdn.receivedContentMic(), result.micMatches(),
                    signatureValid, result.rawMdn());
        }
        documents.complete(documentId, new As2Documents.Result(status, error, receipt));
        if (badMic) audit.publish(new AuditEvent("MDN_MIC_MISMATCH", "FAILURE", partner, message.messageId(), error));
        audit.publish(new AuditEvent(error == null ? "DOCUMENT_SENT" : "DOCUMENT_SEND_FAILED",
                error == null ? "SUCCESS" : "FAILURE", partner, message.messageId(),
                error == null ? "Envío AS2 confirmado" : error));
        return new Outcome(documentId, message.messageId(), status, message.mic(), mdn != null,
                mdn == null ? null : mdn.disposition(), error);
    }

    public static URI endpoint(String value) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Falta la URL AS2 del socio");
        URI uri = URI.create(value);
        if (uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null
                || !("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))) {
            throw new IllegalArgumentException("Configure una URL AS2 http(s) válida para el socio");
        }
        return uri;
    }

    private static String first(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    public static Duration timeout(Integer value, int fallback) {
        return Duration.ofSeconds(value == null ? fallback : value);
    }

    public record Outcome(UUID documentId, String messageId, String status, String mic, boolean mdnReceived,
                          String mdnDisposition, String reason) {}
}
