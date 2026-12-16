package no.rutebanken.marduk.services;

import no.rutebanken.marduk.domain.ImportConfiguration;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.ProducerTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.function.BiConsumer;
import java.util.stream.Stream;

import static no.rutebanken.marduk.Constants.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class UserActionsLoggingServiceTest {

    private static final String QUEUE = "jms:queue:logging.service";
    private static final String USER_VALUE = "alice";
    private static final String ORG_VALUE = "org-test";

    @Mock
    private ProducerTemplate producer;

    @Mock
    private Exchange exchange;

    @Mock
    private Message message;

    private UserActionsLoggingService serviceEnabled;
    private UserActionsLoggingService serviceDisabled;

    @BeforeEach
    void setUp() {
        serviceEnabled = new UserActionsLoggingService(true, producer);
        serviceDisabled = new UserActionsLoggingService(false, producer);

        when(exchange.getIn()).thenReturn(message);
    }

    @Test
    void recordUserAction_logEntry_whenDisabled_doesNotCallProducer() {
        no.rutebanken.marduk.domain.LogEntryDto entry = new no.rutebanken.marduk.domain.LogEntryDto();
        entry.setActionType("VALIDATION");

        serviceDisabled.recordUserAction(entry);

        verifyNoInteractions(producer);
    }

    @Test
    void recordUserAction_logEntry_whenNull_doesNotCallProducer() {
        serviceEnabled.recordUserAction((no.rutebanken.marduk.domain.LogEntryDto) null);

        verifyNoInteractions(producer);
    }

    @Test
    void recordUserAction_logEntry_whenEnabled_sendsToQueue() {
        no.rutebanken.marduk.domain.LogEntryDto entry = new no.rutebanken.marduk.domain.LogEntryDto();
        entry.setActionType("VALIDATION");
        entry.setUser(USER_VALUE);
        entry.setOrganization(ORG_VALUE);

        serviceEnabled.recordUserAction(entry);

        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        verify(producer).sendBody(eq(QUEUE), bodyCaptor.capture());
        assertThat(bodyCaptor.getValue())
                .contains("VALIDATION")
                .contains(USER_VALUE)
                .contains(ORG_VALUE);
    }

    @Test
    void recordValidation_sendsValidationEntry() {
        when(message.getHeader(USER, String.class)).thenReturn(USER_VALUE);
        when(message.getHeader(OKINA_REFERENTIAL, String.class)).thenReturn(ORG_VALUE);

        serviceEnabled.recordValidation(exchange);

        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        verify(producer).sendBody(eq(QUEUE), bodyCaptor.capture());
        assertThat(bodyCaptor.getValue())
                .contains("VALIDATION")
                .contains(USER_VALUE)
                .contains(ORG_VALUE);
    }

    @Test
    void recordValidation_whenDisabled_doesNotCallProducer() {
        serviceDisabled.recordValidation(exchange);
        verifyNoInteractions(producer);
    }

    static Stream<Arguments> simpleExports() {
        return Stream.of(
                Arguments.of("PARKING_EXPORT", (BiConsumer<UserActionsLoggingService, Exchange>) UserActionsLoggingService::recordParkingExport),
                Arguments.of("POI_EXPORT", (BiConsumer<UserActionsLoggingService, Exchange>) UserActionsLoggingService::recordPoiExport),
                Arguments.of("FARES_EXPORT", (BiConsumer<UserActionsLoggingService, Exchange>) UserActionsLoggingService::recordFaresExport)
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("simpleExports")
    void recordSimpleExport_sendsExpectedActionType(String expectedActionType, BiConsumer<UserActionsLoggingService, Exchange> recordMethod) {
        when(message.getHeader(USER, String.class)).thenReturn(USER_VALUE);
        when(message.getHeader(CHOUETTE_REFERENTIAL, String.class)).thenReturn(ORG_VALUE);

        recordMethod.accept(serviceEnabled, exchange);

        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        verify(producer).sendBody(eq(QUEUE), bodyCaptor.capture());
        assertThat(bodyCaptor.getValue()).contains(expectedActionType);
    }

    @Test
    void recordStopExport_sendsStopExportWithMetadata() {
        when(message.getHeader(USER, String.class)).thenReturn(USER_VALUE);
        when(message.getHeader(CHOUETTE_REFERENTIAL, String.class)).thenReturn(ORG_VALUE);
        when(message.getHeader(EXPORT_EXTERNAL_IDS, String.class)).thenReturn("true");
        when(message.getHeader(EXPORT_GENERATED_MISSING_QUAYS, String.class)).thenReturn("false");
        when(message.getHeader(GENERATE_EXPORT_DIFF, String.class)).thenReturn("true");

        serviceEnabled.recordStopExport(exchange);

        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        verify(producer).sendBody(eq(QUEUE), bodyCaptor.capture());
        String body = bodyCaptor.getValue();
        assertThat(body)
                .contains("STOP_EXPORT")
                .contains("exportExternalIds")
                .contains("exportGeneratedMissingQuays")
                .contains("generateExportDiff");
    }

    @Test
    void recordUserAction_exchange_whenAnalyzeIsTrue_doesNotCallProducer() {
        when(message.getHeader(ANALYZE_ACTION, Boolean.class)).thenReturn(true);

        serviceEnabled.recordUserAction(exchange);

        verifyNoInteractions(producer);
    }

    @Test
    void recordUserAction_exchange_whenJsonPartIsNull_doesNotCallProducer() {
        when(message.getHeader(ANALYZE_ACTION, Boolean.class)).thenReturn(null);
        when(message.getHeader(JSON_PART, String.class)).thenReturn(null);

        serviceEnabled.recordUserAction(exchange);

        verifyNoInteractions(producer);
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
            "gtfs-import,         GTFS_IMPORT",
            "netexprofile-import, NETEX_IMPORT",
            "neptune-import,      NEPTUNE_IMPORT",
            "gtfs-export,         GTFS_EXPORT",
            "netexprofile-export, NETEX_EXPORT",
            "neptune-export,      NEPTUNE_EXPORT"
    })
    void recordUserAction_exchange_dispatchesByJsonPartType(String nodeKey, String expectedActionType) {
        stubExchangeForImport(buildJsonPart(nodeKey));

        serviceEnabled.recordUserAction(exchange);

        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        verify(producer).sendBody(eq(QUEUE), bodyCaptor.capture());
        assertThat(bodyCaptor.getValue()).contains(expectedActionType);
    }

    @Test
    void recordUserAction_exchange_unknownType_doesNotCallProducer() {
        when(message.getHeader(ANALYZE_ACTION, Boolean.class)).thenReturn(null);
        when(message.getHeader(JSON_PART, String.class)).thenReturn("{\"parameters\":{\"unknown-type\":{}}}");

        serviceEnabled.recordUserAction(exchange);

        verifyNoInteractions(producer);
    }

    @ParameterizedTest(name = "forceImport={0}")
    @ValueSource(booleans = {false, true})
    void recordPredefinedImport_serializesConfigAndForceImport(boolean forceImport) {
        when(message.getHeader(USER, String.class)).thenReturn(USER_VALUE);
        when(message.getHeader(CHOUETTE_REFERENTIAL, String.class)).thenReturn(ORG_VALUE);

        ImportConfiguration config = new ImportConfiguration();
        config.setName("my-import");
        config.setActivated(true);

        serviceEnabled.recordPredefinedImport(exchange, config, forceImport);

        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        verify(producer).sendBody(eq(QUEUE), bodyCaptor.capture());
        assertThat(bodyCaptor.getValue())
                .contains("PREDEFINED_IMPORT")
                .contains("my-import")
                .contains("\\\"forceImport\\\":" + forceImport);
    }

    @Test
    void recordPredefinedImport_whenDisabled_doesNotCallProducer() {
        ImportConfiguration config = new ImportConfiguration();
        config.setName("my-import");

        serviceDisabled.recordPredefinedImport(exchange, config, false);

        verifyNoInteractions(producer);
    }

    private void stubExchangeForImport(String jsonPart) {
        when(message.getHeader(ANALYZE_ACTION, Boolean.class)).thenReturn(null);
        when(message.getHeader(JSON_PART, String.class)).thenReturn(jsonPart);
        when(message.getHeader(USER, String.class)).thenReturn(USER_VALUE);
        when(message.getHeader(CHOUETTE_REFERENTIAL, String.class)).thenReturn(ORG_VALUE);
    }

    private String buildJsonPart(String nodeKey) {
        return String.format("{\"parameters\":{\"%s\":{\"param\":\"value\"}}}", nodeKey);
    }
}