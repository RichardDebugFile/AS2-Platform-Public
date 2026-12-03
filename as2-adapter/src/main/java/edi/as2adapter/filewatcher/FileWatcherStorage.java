package edi.as2adapter.filewatcher;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class FileWatcherStorage {
    private static final LinkOption NO_LINK = LinkOption.NOFOLLOW_LINKS;
    private static final String PROCESSING_PREFIX = ".processing-";
    private final Path root;
    private final Path shared;
    private final int maximumBytes;

    FileWatcherStorage(@Value("${AS2_STORAGE_ROOT:/opt/as2_data/partners}") String root,
                       @Value("${AS2_SHARED_ROOT:/mnt/erp}") String shared,
                       @Value("${AS2_FILEWATCHER_MAX_BYTES:10485760}") int maximumBytes) {
        this.root = Path.of(root).toAbsolutePath().normalize();
        this.shared = Path.of(shared).toAbsolutePath().normalize();
        this.maximumBytes = maximumBytes;
    }

    Path folder(String partner, Folder folder) throws IOException {
        if (partner == null || partner.isBlank() || partner.length() > 128 || partner.endsWith(".")
                || partner.indexOf('/') >= 0 || partner.indexOf('\\') >= 0 || partner.indexOf(':') >= 0
                || partner.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Nombre de socio inválido");
        }
        Path path = root.resolve(partner).resolve(folder.directory).toRealPath();
        Path local = root.toRealPath().resolve(partner);
        Path erp = Files.isDirectory(shared) ? shared.toRealPath() : shared;
        if (!Files.isDirectory(path) || (!path.startsWith(local) && !path.startsWith(erp))) {
            throw new IOException("La carpeta del socio está fuera de los montajes autorizados");
        }
        return path;
    }

    List<Path> outgoing(String partner) throws IOException {
        return files(folder(partner, Folder.OUTGOING)).stream()
                .filter(path -> isCandidate(path.getFileName().toString())).toList();
    }

    List<Entry> list(String partner, Folder folder) throws IOException {
        var path = folder(partner, folder);
        try (var entries = Files.list(path)) {
            var files = entries.filter(file -> Files.isRegularFile(file, NO_LINK))
                    .filter(file -> usableName(file.getFileName().toString())
                            || file.getFileName().toString().startsWith(PROCESSING_PREFIX))
                    .sorted(Comparator.comparing(Path::getFileName)).toList();
            var result = new java.util.ArrayList<Entry>();
            for (Path file : files) {
                var attributes = attributes(file);
                result.add(new Entry(file.getFileName().toString(), attributes.size(),
                        attributes.lastModifiedTime().toInstant()));
            }
            return result;
        }
    }

    private static List<Path> files(Path folder) throws IOException {
        try (var paths = Files.list(folder)) {
            return paths.filter(path -> Files.isRegularFile(path, NO_LINK)).sorted().toList();
        }
    }

    static BasicFileAttributes attributes(Path file) throws IOException {
        return Files.readAttributes(file, BasicFileAttributes.class, NO_LINK);
    }

    Path claim(Path source) throws IOException {
        return Files.move(source, source.resolveSibling(PROCESSING_PREFIX + UUID.randomUUID() + "-" + source.getFileName()),
                StandardCopyOption.ATOMIC_MOVE);
    }

    byte[] read(Path file) throws IOException {
        try (var input = Files.newInputStream(file, NO_LINK)) {
            return read(input);
        }
    }

    byte[] read(InputStream input) throws IOException {
        byte[] bytes = input.readNBytes(maximumBytes + 1);
        if (bytes.length > maximumBytes) throw new IllegalArgumentException("El archivo supera el tamaño máximo permitido");
        return bytes;
    }

    void store(String partner, String name, byte[] content) throws IOException {
        if (!isCandidate(name)) throw new IllegalArgumentException("Nombre de archivo inválido");
        Path directory = folder(partner, Folder.OUTGOING);
        Path target = fileIn(directory, name);
        Path temporary = Files.createTempFile(directory, ".upload-", ".tmp");
        try {
            Files.write(temporary, content);
            Files.move(temporary, target);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    InputStream download(String partner, Folder folder, String name) throws IOException {
        if (!usableName(name)) throw new IllegalArgumentException("Nombre de archivo inválido");
        Path target = fileIn(folder(partner, folder), name);
        return Files.newInputStream(target, NO_LINK);
    }

    private static Path fileIn(Path directory, String name) {
        Path target = directory.resolve(name).normalize();
        if (!target.startsWith(directory)) {
            throw new IllegalArgumentException("Nombre de archivo inválido");
        }
        return target;
    }

    void finish(String partner, Path source, String originalName, Instant time, String error) throws IOException {
        Path folder = folder(partner, error == null ? Folder.ARCHIVE : Folder.ERROR);
        String timestamp = time.toString().replace(":", "").replace(".", "");
        String claimId = source.getFileName().toString().substring(PROCESSING_PREFIX.length(), 48);
        Path destination = folder.resolve(timestamp + "-" + claimId + "-" + originalName);
        if (error != null) {
            Path note = destination.resolveSibling(destination.getFileName() + ".error.txt");
            Path temporary = Files.createTempFile(folder, ".error-", ".tmp");
            try {
                Files.writeString(temporary, time + System.lineSeparator() + error + System.lineSeparator());
                Files.move(temporary, note, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temporary);
            }
        }
        Files.move(source, destination);
    }

    private static boolean isCandidate(String name) {
        if (!usableName(name) || name.getBytes(StandardCharsets.UTF_8).length > 170) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        return !lower.endsWith(".tmp") && !lower.endsWith(".part") && !lower.endsWith(".crdownload");
    }

    private static boolean usableName(String name) {
        return name != null && name.matches("[\\p{L}\\p{N}][\\p{L}\\p{N}._ -]{0,254}")
                && !name.endsWith(".") && !name.endsWith(" ");
    }

    enum Folder {
        OUTGOING("Outgoing"), ARCHIVE("Archive"), ERROR("Error"), INCOMING("Incoming"), MDN("MDN");

        final String directory;

        Folder(String directory) {
            this.directory = directory;
        }
    }

    record Entry(String name, long bytes, Instant modifiedAt) {}
}
