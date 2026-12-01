package edi.as2adapter.filewatcher;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import edi.as2adapter.documents.As2Documents;
import edi.as2adapter.outbound.OutboundService;
import edi.as2adapter.partner.PartnerDirectory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class FileWatcherControllerTest {
    private static final String ROOT = "/api/as2/filewatcher";
    private static final byte[] X12 = "ISA*contenido".getBytes(StandardCharsets.US_ASCII);
    @TempDir Path storagePath;
    private MockMvc mvc;

    @BeforeEach
    void init() throws Exception {
        for (var folder : FileWatcherStorage.Folder.values()) Files.createDirectories(storagePath.resolve("SOCIO").resolve(folder.directory));
        var storage = new FileWatcherStorage(storagePath.toString(), storagePath.resolve("ERP").toString(), 128);
        var documents = mock(As2Documents.class);
        when(documents.validWatched(eq(X12))).thenReturn(true);
        var watcher = new As2FileWatcherService(storage, mock(PartnerDirectory.class), mock(OutboundService.class), documents,
                Clock.systemUTC(), true, "SOCIO", 5000);
        watcher.poll();
        mvc = MockMvcBuilders.standaloneSetup(new FileWatcherController(watcher, storage)).build();
    }

    @Test
    void encolaListaCuentaYDescargaElArchivoOriginal() throws Exception {
        mvc.perform(get(ROOT + "/status")).andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("EXPLICIT")).andExpect(jsonPath("$.partners[0]").value("SOCIO"));
        mvc.perform(get(ROOT + "/folders")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(5));
        var upload = post(ROOT + "/upload/SOCIO").param("fileName", "salida.edi")
                .contentType(MediaType.APPLICATION_OCTET_STREAM).content(X12);
        mvc.perform(upload).andExpect(status().isAccepted());
        mvc.perform(upload).andExpect(status().isConflict());
        mvc.perform(get(ROOT + "/stats/SOCIO")).andExpect(status().isOk()).andExpect(jsonPath("$.Outgoing").value(1));
        mvc.perform(get(ROOT + "/folders/SOCIO/outgoing")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("salida.edi"));
        var response = mvc.perform(get(ROOT + "/folders/SOCIO/Outgoing/download").param("fileName", "salida.edi"))
                .andExpect(request().asyncStarted()).andReturn();
        mvc.perform(asyncDispatch(response)).andExpect(status().isOk()).andExpect(content().bytes(X12));
    }

    @Test
    void rechazaElNombreLaCarpetaYElArchivoFueraDelAcuerdo() throws Exception {
        mvc.perform(get(ROOT + "/folders/SOCIO/Outgoing/download").param("fileName", "../salida.edi"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(ROOT + "/folders/SOCIO/Outgoing/download").param("fileName", "ausente.edi"))
                .andExpect(status().isNotFound());
        mvc.perform(get(ROOT + "/folders/SOCIO/Certs")).andExpect(status().isBadRequest());
        mvc.perform(post(ROOT + "/upload/NO-VIGILADO").param("fileName", "salida.edi")
                .contentType(MediaType.APPLICATION_OCTET_STREAM).content(X12)).andExpect(status().isBadRequest());
        mvc.perform(get(ROOT + "/stats/AUSENTE")).andExpect(status().isNotFound());
    }
}
