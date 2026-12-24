package edi.as2adapter.filewatcher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import edi.as2adapter.documents.As2Documents;
import edi.as2adapter.outbound.OutboundService;
import edi.as2adapter.partner.PartnerDirectory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class As2FileWatcherServiceTest {
    private static final Instant START = Instant.parse("2026-11-29T09:00:00Z");
    private static final String PARTNER = "SOCIO-A";
    private static final String ACCEPTED = "automatic-action/MDN-sent-automatically; processed";
    private final Clock clock = mock(Clock.class);
    private final PartnerDirectory directory = mock(PartnerDirectory.class);
    private final OutboundService outbound = mock(OutboundService.class);
    private final As2Documents documents = mock(As2Documents.class);
    @TempDir Path root;
    private As2FileWatcherService watcher;

    @BeforeEach
    void init() throws Exception {
        for (var folder : FileWatcherStorage.Folder.values()) Files.createDirectories(root.resolve(PARTNER).resolve(folder.directory));
        var storage = new FileWatcherStorage(root.toString(), root.resolveSibling("erp").toString(), 128);
        watcher = new As2FileWatcherService(storage, directory, outbound, documents, clock, true, "", 5000);
        when(directory.watchedPartners()).thenReturn(List.of("SOCIO-SIN-CARPETA", PARTNER));
    }

    @Test
    void esperaCincoSegundosDesdeElUltimoCambioYArchivaTrasProcesado() throws Exception {
        Path source = put("856.edi", "ISA*parcial");
        when(outbound.sendWatched(eq(PARTNER), any(), eq("856.edi"))).thenReturn(outcome("MDN_RECEIVED", ACCEPTED, null));
        poll(0);
        Files.writeString(source, "ISA*intercambio-completo");
        poll(4);
        poll(8);
        verifyNoInteractions(outbound);
        poll(9);
        poll(10);
        verify(outbound, times(1)).sendWatched(eq(PARTNER), any(), eq("856.edi"));
        assertThat(source).doesNotExist();
        assertThat(files("Archive")).singleElement().satisfies(path -> {
            assertThat(path.getFileName().toString()).endsWith("-856.edi");
            assertThat(path).hasContent("ISA*intercambio-completo");
        });
    }

    @Test
    void registraElMotivoDelMdnRechazadoYNoEnviaElPdf() throws Exception {
        put("guia.edi", "ISA*documento-completo");
        put("factura.pdf", "%PDF-1.4");
        put(".en-copia.tmp", "ISA*no listo");
        when(outbound.sendWatched(eq(PARTNER), any(), eq("guia.edi")))
                .thenReturn(outcome("SEND_FAILED", "processed/Error: decryption-failed", "decryption-failed"));
        poll(0);
        poll(10);
        verify(outbound, times(1)).sendWatched(anyString(), any(), anyString());
        assertThat(files("Archive")).isEmpty();
        assertThat(files("Outgoing")).hasSize(1);
        assertThat(files("Error")).hasSize(4);
        assertThat(files("Error").stream().filter(path -> path.toString().endsWith("guia.edi.error.txt")).findFirst().orElseThrow())
                .content().contains("MDN rejected: decryption-failed", "2026-11-29T09:00:10Z");
        assertThat(files("Error").stream().filter(path -> path.toString().endsWith("factura.pdf.error.txt")).findFirst().orElseThrow())
                .content().contains("no es un documento X12");
    }

    @Test
    void dejaDeVigilarAlSocioTrasRefrescarLaConfiguracion() throws Exception {
        poll(0);
        Path source = put("856.edi", "ISA*documento-completo");
        poll(59);
        when(directory.watchedPartners()).thenReturn(List.of());
        poll(60);
        poll(70);
        assertThat(watcher.status().partners()).isEmpty();
        assertThat(source).exists();
        verifyNoInteractions(outbound);
    }

    @Test
    void respetaElFiltroDeNombreDelAcuerdo() throws Exception {
        var outgoing = new PartnerDirectory.Outgoing(null, null, null, false, "FILENAME_FILTER", "aviso-*.edi");
        when(directory.find(PARTNER)).thenReturn(new PartnerDirectory.Agreement(null, outgoing, null));
        var skipped = put("invoice.edi", "ISA*documento-completo");
        put("aviso-1.edi", "ISA*documento-completo");
        when(outbound.sendWatched(eq(PARTNER), any(), eq("aviso-1.edi"))).thenReturn(outcome("MDN_RECEIVED", ACCEPTED, null));
        poll(0);
        poll(10);
        verify(outbound, times(1)).sendWatched(anyString(), any(), anyString());
        assertThat(skipped).exists();
        assertThat(files("Archive")).hasSize(1);
    }

    @Test
    void dejaParaLaProximaRevisionLosArchivosDeUnSocioCaido() throws Exception {
        put("a.edi", "ISA*documento-completo");
        put("b.edi", "ISA*documento-completo");
        when(outbound.sendWatched(eq(PARTNER), any(), anyString())).thenReturn(new OutboundService.Outcome(
                UUID.randomUUID(), "<856@example.com>", "SEND_FAILED", "QUJD", false, null, "Sin conexión (3 intentos)", 3));
        poll(0);
        poll(10);
        verify(outbound, times(1)).sendWatched(anyString(), any(), anyString());
        assertThat(files("Outgoing")).hasSize(1);
        poll(20);
        verify(outbound, times(2)).sendWatched(anyString(), any(), anyString());
        assertThat(files("Outgoing")).isEmpty();
        assertThat(files("Error")).hasSize(4);
    }

    @Test
    void validaLaSubidaAntesDePublicarlaEnLaCarpetaDelSocio() throws Exception {
        poll(0);
        when(documents.validWatched(any())).thenReturn(true);
        watcher.upload(PARTNER, "subido.edi", input("ISA*documento"));
        assertThat(files("Outgoing")).singleElement().satisfies(path -> assertThat(path).hasContent("ISA*documento"));
        assertThatThrownBy(() -> watcher.upload(PARTNER, "subido.edi", input("ISA*duplicado")))
                .isInstanceOf(java.nio.file.FileAlreadyExistsException.class);
        assertThatThrownBy(() -> watcher.upload(PARTNER, "../fuera.edi", input("ISA*documento")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Nombre");
        assertThatThrownBy(() -> watcher.upload(PARTNER, "grande.edi", input("ISA*" + "X".repeat(128))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("tamaño");
        assertThatThrownBy(() -> watcher.upload(PARTNER, "no-x12.pdf", input("%PDF")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("no es un documento X12");
    }

    private void poll(int seconds) {
        when(clock.instant()).thenReturn(START.plusSeconds(seconds));
        watcher.poll();
    }

    private Path put(String file, String content) throws Exception {
        return Files.writeString(root.resolve(PARTNER).resolve("Outgoing").resolve(file), content);
    }

    private List<Path> files(String folder) throws Exception {
        try (var paths = Files.list(root.resolve(PARTNER).resolve(folder))) {
            return paths.sorted().toList();
        }
    }

    private static ByteArrayInputStream input(String value) {
        return new ByteArrayInputStream(value.getBytes(StandardCharsets.US_ASCII));
    }

    private static OutboundService.Outcome outcome(String status, String mdn, String reason) {
        return new OutboundService.Outcome(UUID.randomUUID(), "<856@example.com>", status, "QUJD", true, mdn, reason, 1);
    }
}
