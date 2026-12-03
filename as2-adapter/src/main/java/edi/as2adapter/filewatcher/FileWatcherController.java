package edi.as2adapter.filewatcher;

import edi.as2adapter.as2.As2Exception;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.NoSuchFileException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@RestController
@RequestMapping("/api/as2/filewatcher")
public class FileWatcherController {
    private final As2FileWatcherService watcher;
    private final FileWatcherStorage storage;

    FileWatcherController(As2FileWatcherService watcher, FileWatcherStorage storage) {
        this.watcher = watcher;
        this.storage = storage;
    }

    @GetMapping("/status")
    As2FileWatcherService.Status status() {
        return watcher.status();
    }

    @GetMapping("/folders")
    Set<String> folders() {
        return watcher.folders();
    }

    @GetMapping("/stats/{partner}")
    Map<String, Integer> stats(@PathVariable String partner) {
        var counts = new LinkedHashMap<String, Integer>();
        for (var folder : FileWatcherStorage.Folder.values()) {
            counts.put(folder.directory, files(partner, folder.directory).size());
        }
        return counts;
    }

    @GetMapping("/folders/{partner}/{type}")
    List<FileWatcherStorage.Entry> files(@PathVariable String partner, @PathVariable String type) {
        try {
            return storage.list(partner, folder(type));
        } catch (IllegalArgumentException | IOException e) {
            throw failure(e);
        }
    }

    @GetMapping("/folders/{partner}/{type}/download")
    ResponseEntity<StreamingResponseBody> download(@PathVariable String partner, @PathVariable String type,
            @RequestParam String fileName) {
        try {
            InputStream input = storage.download(partner, folder(type), fileName);
            StreamingResponseBody stream = output -> {
                try (input) { input.transferTo(output); }
            };
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .headers(headers -> headers.setContentDisposition(ContentDisposition.attachment()
                            .filename(fileName, StandardCharsets.UTF_8).build()))
                    .body(stream);
        } catch (IllegalArgumentException | IOException e) {
            throw failure(e);
        }
    }

    @PostMapping(value = "/upload/{partner}", consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    void upload(@PathVariable String partner, @RequestParam String fileName, HttpServletRequest request) {
        try (var input = request.getInputStream()) {
            watcher.upload(partner, fileName, input);
        } catch (As2Exception | IllegalArgumentException | IOException e) {
            throw failure(e);
        }
    }

    private static FileWatcherStorage.Folder folder(String name) {
        return Arrays.stream(FileWatcherStorage.Folder.values()).filter(value -> value.directory.equalsIgnoreCase(name))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("Carpeta no admitida"));
    }

    private static ResponseStatusException failure(Exception error) {
        if (error instanceof IllegalArgumentException) {
            return new ResponseStatusException(HttpStatus.BAD_REQUEST, error.getMessage());
        }
        if (error instanceof NoSuchFileException) {
            return new ResponseStatusException(HttpStatus.NOT_FOUND, "No se encontró el archivo o la carpeta");
        }
        if (error instanceof FileAlreadyExistsException) {
            return new ResponseStatusException(HttpStatus.CONFLICT, "Ya existe un archivo con ese nombre en Outgoing");
        }
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "La operación de carpetas no está disponible", error);
    }
}
