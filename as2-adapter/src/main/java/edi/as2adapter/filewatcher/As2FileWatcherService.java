package edi.as2adapter.filewatcher;

import edi.as2adapter.as2.As2Exception;
import edi.as2adapter.documents.As2Documents;
import edi.as2adapter.outbound.OutboundService;
import edi.as2adapter.partner.PartnerDirectory;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
class As2FileWatcherService {
    private static final Logger log = LoggerFactory.getLogger(As2FileWatcherService.class);
    private static final Duration REFRESH = Duration.ofSeconds(60);
    private static final String INVALID_X12 = "El archivo no es un documento X12";
    private final FileWatcherStorage storage;
    private final PartnerDirectory directory;
    private final OutboundService outbound;
    private final As2Documents documents;
    private final Clock clock;
    private final boolean enabled;
    private final List<String> configured;
    private final Duration stability;
    private final Map<Path, Observation> observed = new HashMap<>();
    private final Map<Path, Completed> awaitingMove = new HashMap<>();
    private final AtomicReference<List<String>> partners = new AtomicReference<>(List.of());
    private final AtomicReference<Status> status;
    private Instant refreshedAt = Instant.MIN;

    As2FileWatcherService(FileWatcherStorage storage, PartnerDirectory directory, OutboundService outbound,
            As2Documents documents, Clock clock, @Value("${AS2_FILEWATCHER_ENABLED:true}") boolean enabled,
            @Value("${AS2_FILEWATCHER_PARTNERS:}") String explicit,
            @Value("${AS2_FILEWATCHER_STABLE_MS:5000}") long stableMillis) {
        this.storage = storage;
        this.directory = directory;
        this.outbound = outbound;
        this.documents = documents;
        this.clock = clock;
        this.enabled = enabled;
        this.configured = Arrays.stream(explicit.split(",")).map(String::strip).filter(s -> !s.isEmpty()).distinct().toList();
        this.stability = Duration.ofMillis(stableMillis);
        this.status = new AtomicReference<>(new Status(enabled, mode(), List.of(), null, 0));
    }

    @Scheduled(fixedDelayString = "${AS2_FILEWATCHER_POLL_MS:10000}")
    void poll() {
        if (!enabled) return;
        Instant now = clock.instant();
        refresh(now);
        retryMoves();
        var activeFiles = new java.util.HashSet<Path>();
        List<String> watchedPartners = partners.get();
        for (String partner : watchedPartners) {
            try {
                var files = storage.outgoing(partner);
                if (files.isEmpty()) continue;
                PathMatcher matches = filter(partner);
                boolean reachable = true;
                for (Path file : files) {
                    if (!matches.matches(file.getFileName())) continue;
                    activeFiles.add(file);
                    // Si el socio sigue caido tras los reintentos, sus demas archivos esperan a la proxima
                    // revision para no retrasar los envios de los otros socios.
                    if (reachable) reachable = processCandidate(partner, file, now);
                }
            } catch (IOException | RuntimeException e) {
                log.warn("No se pudo revisar la carpeta Outgoing de {}: {}", partner, e.getMessage());
            }
        }
        observed.keySet().retainAll(activeFiles);
        status.set(new Status(true, mode(), watchedPartners, now, observed.size() + awaitingMove.size()));
    }

    private String mode() {
        return configured.isEmpty() ? "DYNAMIC" : "EXPLICIT";
    }

    private void refresh(Instant now) {
        if (!configured.isEmpty()) {
            partners.set(configured);
        } else if (Duration.between(refreshedAt, now).compareTo(REFRESH) >= 0) {
            try {
                partners.set(List.copyOf(directory.watchedPartners()));
                refreshedAt = now;
            } catch (As2Exception _) {
                partners.set(List.of());
                log.warn("Se pausó el envío automático mientras no se puede consultar a los socios");
            }
        }
    }

    /** @return {@code false} si se agotaron los reintentos de un envio sin respuesta del socio */
    private boolean processCandidate(String partner, Path file, Instant now) {
        try {
            var attributes = FileWatcherStorage.attributes(file);
            var stamp = new Stamp(attributes.size(), attributes.lastModifiedTime().toInstant());
            var previous = observed.get(file);
            if (previous == null || !previous.stamp.equals(stamp)) {
                observed.put(file, new Observation(stamp, now));
                return true;
            }
            if (!attributes.isRegularFile() || now.isBefore(previous.since.plus(stability))) return true;
            Path claimed = storage.claim(file);
            observed.remove(file);
            String name = file.getFileName().toString();
            Sent sent = send(partner, claimed, name);
            var completed = new Completed(partner, name, now, sent.error);
            awaitingMove.put(claimed, completed);
            move(claimed, completed);
            return !sent.exhausted;
        } catch (IOException e) {
            log.warn("No se pudo procesar un archivo de {}: {}", partner, e.getMessage());
            return true;
        }
    }

    private Sent send(String partner, Path claimed, String name) {
        try {
            byte[] content = storage.read(claimed);
            if (!hasIsa(content)) return new Sent(INVALID_X12, false);
            var result = outbound.sendWatched(partner, content, name);
            if ("MDN_RECEIVED".equals(result.status()) && accepted(result.mdnDisposition())) return new Sent(null, false);
            String reason = result.reason() == null ? result.status() : result.reason();
            return result.mdnReceived() ? new Sent("MDN rejected: " + reason, false)
                    : new Sent(reason, result.attempts() > 1);
        } catch (IOException | RuntimeException e) {
            return new Sent(e.getMessage() == null ? "No se pudo procesar el envío" : e.getMessage(), false);
        }
    }

    private static boolean accepted(String disposition) {
        if (disposition == null) return false;
        int separator = disposition.indexOf(';');
        return separator >= 0 && "processed".equals(disposition.substring(separator + 1).strip().toLowerCase(Locale.ROOT));
    }

    private static boolean hasIsa(byte[] content) {
        return content.length >= 4 && content[0] == 'I' && content[1] == 'S' && content[2] == 'A';
    }

    private void retryMoves() {
        Map.copyOf(awaitingMove).forEach(this::move);
    }

    private void move(Path file, Completed result) {
        try {
            storage.finish(result.partner, file, result.name, result.when, result.error);
            awaitingMove.remove(file);
        } catch (IOException e) {
            log.warn("Pendiente mover el resultado del envío de {}: {}", result.partner, e.getMessage());
        }
    }

    Status status() {
        return status.get();
    }

    private PathMatcher filter(String partner) {
        var agreement = directory.find(partner);
        var outgoing = agreement == null ? null : agreement.outgoing();
        if (outgoing != null && "FILENAME_FILTER".equals(outgoing.sendingMode())) {
            if (outgoing.filenameFilter() == null || outgoing.filenameFilter().isBlank()) {
                throw new IllegalArgumentException("El socio requiere un filtro de nombre de archivo");
            }
            return FileSystems.getDefault().getPathMatcher("glob:" + outgoing.filenameFilter());
        }
        return candidate -> true;
    }

    Set<String> folders() {
        return Arrays.stream(FileWatcherStorage.Folder.values()).map(f -> f.directory)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    void upload(String partner, String name, InputStream input) throws IOException {
        if (!enabled || !partners.get().contains(partner)) {
            throw new IllegalArgumentException("El envío automático no está activo para este socio");
        }
        if (!filter(partner).matches(Path.of(name))) {
            throw new IllegalArgumentException("El nombre del archivo no coincide con el filtro del socio");
        }
        byte[] content = storage.read(input);
        if (!hasIsa(content) || !documents.validWatched(content)) throw new IllegalArgumentException(INVALID_X12);
        storage.store(partner, name, content);
    }

    record Status(boolean enabled, String mode, List<String> partners, Instant lastPoll, int pending) {}

    private record Sent(String error, boolean exhausted) {}
    private record Stamp(long bytes, Instant modified) {}
    private record Observation(Stamp stamp, Instant since) {}
    private record Completed(String partner, String name, Instant when, String error) {}
}
