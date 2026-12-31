package no.rutebanken.marduk.routes.chouette;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static no.rutebanken.marduk.routes.chouette.AbstractChouetteRouteBuilder.addExportScope;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Périmètre (réseaux / lignes) d'un export global, de l'API Okina aux paramètres du job Chouette.
 */
class ExportScopeTest {

    private static final String SCOPE = "[{\"referential\":\"a\",\"networkObjectId\":\"A:Network:1\",\"lineObjectId\":null},"
            + "{\"referential\":\"b\",\"networkObjectId\":null,\"lineObjectId\":\"B:Line:1\"}]";
    private static final String TEMPLATE = "{\"id\":1,\"referentials\":[\"a\",\"b\"],\"exportScope\":" + SCOPE + "}";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ExportJsonMapper exportJsonMapper = new ExportJsonMapper();

    @ParameterizedTest
    @ValueSource(strings = {"gtfs-export", "netexprofile-export"})
    void scopeIsAddedToJobParameters(String job) throws Exception {
        String currentExport = exportJsonMapper.toJson(exportJsonMapper.fromJson(TEMPLATE));

        String result = addExportScope("{\"parameters\":{\"" + job + "\":{\"name\":\"x\"}}}", currentExport);

        assertEquals(objectMapper.readTree("{\"parameters\":{\"" + job + "\":{\"name\":\"x\",\"export_scope\":" + SCOPE + "}}}"), objectMapper.readTree(result));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "{\"id\":1}", "{\"id\":1,\"exportScope\":[]}"})
    void jobParametersAreUntouchedWithoutScope(String currentExport) throws Exception {
        String jsonPart = "{\"parameters\":{\"gtfs-export\":{}}}";

        assertEquals(jsonPart, addExportScope(jsonPart, currentExport));
    }

    @Test
    void scopeIsSentBackUnchangedToOkinaOnStatusUpdate() throws Exception {
        String update = exportJsonMapper.toJson(exportJsonMapper.fromJson(TEMPLATE));

        assertEquals(objectMapper.readTree(SCOPE), objectMapper.readTree(update).get("exportScope"));
    }

    @Test
    void unreadableTemplateFailsInsteadOfExportingEverything() {
        assertThrows(JsonProcessingException.class, () -> addExportScope("{}", "not json"));
    }
}
