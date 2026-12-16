package no.rutebanken.marduk.routes.chouette;

import no.rutebanken.marduk.domain.ExportTemplate;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ExportJsonMapperTest {

    private final ExportJsonMapper mapper = new ExportJsonMapper();

    /**
     * Templates are sent back to the backend once the export is done: the parameter must not be lost on the way.
     */
    @Test
    void generateExportDiffIsKeptWhenTemplateIsSentBack() throws Exception {
        ExportTemplate template = mapper.fromJson("{\"id\": 1, \"type\": \"NETEX\", \"exportAllLines\": false, \"generateExportDiff\": true}");

        assertThat(template.isGenerateExportDiff()).isTrue();
        assertThat(mapper.toJson(template)).contains("\"generateExportDiff\":true");
    }
}
