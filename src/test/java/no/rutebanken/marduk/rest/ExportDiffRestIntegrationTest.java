package no.rutebanken.marduk.rest;

import no.rutebanken.marduk.MardukRouteBuilderIntegrationTestBase;
import no.rutebanken.marduk.services.FileSystemService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

class ExportDiffRestIntegrationTest extends MardukRouteBuilderIntegrationTestBase {

    @TempDir
    Path exportDiffStorage;

    @Value("${server.port}")
    private int serverPort;

    @Autowired
    private FileSystemService fileSystemService;

    @BeforeEach
    void setUpDiffs() throws IOException {
        ReflectionTestUtils.setField(fileSystemService, "exportDiffStoragePath", exportDiffStorage.toString());
        // Diffs may be in the provider referential or in its superspace referential
        when(providerRepository.getProvider(2L)).thenReturn(providers.get(0));
        when(providerRepository.getMobiitiProvider(2L)).thenReturn(providers.get(1));
        write(providers.get(0).chouetteInfo.referential, "template-2", "arrets-diff.csv", "stops Écart");
        write(providers.get(1).chouetteInfo.referential, "template-1", "offre-diff.csv", "offer Écart");
        write(providers.get(1).chouetteInfo.referential, "template-1", "previous.zip", "zip");
        write(providers.get(1).chouetteInfo.referential, "template-3", "previous.zip", "zip");
        // Same template id in another referential
        write("other", "template-1", "other-diff.csv", "other provider");
        context.start();
    }

    @Test
    void listDiffs() throws Exception {
        HttpResponse<String> response = get("/export-diffs");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("[{\"templateId\":1,\"fileName\":\"offre-diff.csv\"},{\"templateId\":2,\"fileName\":\"arrets-diff.csv\"}]");
    }

    @Test
    void downloadDiff() throws Exception {
        assertThat(get("/export-diffs/1").body()).isEqualTo("offer Écart");
        assertThat(get("/export-diffs/2").body()).isEqualTo("stops Écart");
    }

    @Test
    void unknownDiffsAreNotFound() throws Exception {
        assertThat(get("/export-diffs/3").statusCode()).isEqualTo(404);
        assertThat(get("/export-diffs/4").statusCode()).isEqualTo(404);
    }

    private void write(String referential, String templateDirectory, String fileName, String content) throws IOException {
        Path directory = Files.createDirectories(exportDiffStorage.resolve(referential).resolve(templateDirectory));
        Files.writeString(directory.resolve(fileName), content);
    }

    private HttpResponse<String> get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + serverPort + "/services/timetable_admin/2" + path)).build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }
}
