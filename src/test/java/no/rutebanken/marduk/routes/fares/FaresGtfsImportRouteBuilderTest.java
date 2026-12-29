package no.rutebanken.marduk.routes.fares;

import no.rutebanken.marduk.Constants;
import no.rutebanken.marduk.MardukRouteBuilderIntegrationTestBase;
import no.rutebanken.marduk.routes.file.FileType;
import no.rutebanken.marduk.routes.status.JobEvent;
import no.rutebanken.marduk.services.FaresGtfsImportService;
import no.rutebanken.marduk.services.FaresGtfsVersion;
import no.rutebanken.marduk.services.FaresImportJob;
import no.rutebanken.marduk.utils.constants.MessageConstants;
import org.apache.camel.EndpointInject;
import org.apache.camel.Exchange;
import org.apache.camel.Produce;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.AdviceWith;
import static org.apache.camel.builder.Builder.constant;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.ResourceAccessException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static no.rutebanken.marduk.Constants.FARES_GTFS_IMPORT_MAX_LOOKUP_RETRIES;
import static no.rutebanken.marduk.Constants.FARES_GTFS_IMPORT_UNREACHABLE_COUNTER;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.FARES_GTFS_IMPORT_POLL_STATUS_QUEUE;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_FARES_GTFS_IMPORT_ANNOUNCE;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_FARES_GTFS_IMPORT_CANCEL_FULL_FLEX;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_FARES_GTFS_IMPORT_CHECK_JOB_STATUS;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_FARES_GTFS_IMPORT_LAUNCH_FULL_FLEX;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_FARES_GTFS_IMPORT_TRACK_CHOUETTE_IMPORT;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_ID_FARES_GTFS_IMPORT_ANNOUNCE;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_ID_FARES_GTFS_IMPORT_CANCEL_FULL_FLEX;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_ID_FARES_GTFS_IMPORT_CHECK_JOB_STATUS;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_ID_FARES_GTFS_IMPORT_LAUNCH_FULL_FLEX;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_ID_FARES_GTFS_IMPORT_RESCHEDULE_JOB;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_ID_FARES_GTFS_IMPORT_START_POLLING;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_UPDATE_STATUS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FaresGtfsImportRouteBuilderTest extends MardukRouteBuilderIntegrationTestBase {

    @Autowired
    FaresGtfsImportRouteBuilder faresGtfsImportRouteBuilder;

    private final FaresGtfsImportService faresGtfsImportService = mock(FaresGtfsImportService.class);

    @EndpointInject("mock:updateStatus")
    protected MockEndpoint updateStatus;

    @EndpointInject("mock:pollStatusQueue")
    protected MockEndpoint pollStatusQueue;

    @EndpointInject("mock:getBlob")
    protected MockEndpoint getBlob;

    @Produce(ROUTE_FARES_GTFS_IMPORT_TRACK_CHOUETTE_IMPORT)
    protected ProducerTemplate trackChouetteImportTemplate;

    @Produce(ROUTE_FARES_GTFS_IMPORT_CHECK_JOB_STATUS)
    protected ProducerTemplate checkJobStatusTemplate;

    @Produce(ROUTE_FARES_GTFS_IMPORT_LAUNCH_FULL_FLEX)
    protected ProducerTemplate launchFullFlexTemplate;

    @Produce(ROUTE_FARES_GTFS_IMPORT_ANNOUNCE)
    protected ProducerTemplate announceTemplate;

    @Produce(ROUTE_FARES_GTFS_IMPORT_CANCEL_FULL_FLEX)
    protected ProducerTemplate cancelFullFlexTemplate;

    @BeforeEach
    void beforeEach() throws Exception {
        when(providerRepository.getProvider(2L)).thenReturn(providers.getFirst());
        ReflectionTestUtils.setField(faresGtfsImportRouteBuilder, "faresGtfsImportService", faresGtfsImportService);

        for (String routeId : List.of(ROUTE_ID_FARES_GTFS_IMPORT_START_POLLING, ROUTE_ID_FARES_GTFS_IMPORT_RESCHEDULE_JOB)) {
            AdviceWith.adviceWith(context, routeId, a -> a.interceptSendToEndpoint(FARES_GTFS_IMPORT_POLL_STATUS_QUEUE).skipSendToOriginalEndpoint().to("mock:pollStatusQueue"));
        }
        for (String routeId : List.of(ROUTE_ID_FARES_GTFS_IMPORT_CHECK_JOB_STATUS, ROUTE_ID_FARES_GTFS_IMPORT_RESCHEDULE_JOB, ROUTE_ID_FARES_GTFS_IMPORT_LAUNCH_FULL_FLEX,
                ROUTE_ID_FARES_GTFS_IMPORT_ANNOUNCE, ROUTE_ID_FARES_GTFS_IMPORT_CANCEL_FULL_FLEX)) {
            AdviceWith.adviceWith(context, routeId, a -> a.interceptSendToEndpoint(ROUTE_UPDATE_STATUS).skipSendToOriginalEndpoint().to("mock:updateStatus"));
        }
        AdviceWith.adviceWith(context, ROUTE_ID_FARES_GTFS_IMPORT_LAUNCH_FULL_FLEX,
                a -> a.interceptSendToEndpoint("direct:getBlob").skipSendToOriginalEndpoint().to("mock:getBlob"));
        context.start();
    }

    @Test
    void chouetteGtfsImportIsFollowedWithTheChouetteJobId() throws Exception {
        pollStatusQueue.expectedMessageCount(1);

        trackChouetteImportTemplate.sendBodyAndHeaders("", chouetteImportHeaders(FileType.GTFS.name()));

        pollStatusQueue.assertIsSatisfied();
        Exchange exchange = pollStatusQueue.getExchanges().getFirst();
        assertThat(exchange.getIn().getHeader(Constants.FARES_GTFS_IMPORT_FOLDER)).isEqualTo("42");
        assertThat(exchange.getIn().getHeader(Constants.FARES_GTFS_IMPORT_PROVIDER)).isEqualTo("rut");
    }

    @Test
    void chouetteNetexImportIsNotFollowed() throws Exception {
        pollStatusQueue.expectedMessageCount(0);

        trackChouetteImportTemplate.sendBodyAndHeaders("", chouetteImportHeaders(FileType.NETEXPROFILE.name()));

        pollStatusQueue.assertIsSatisfied(100);
    }

    @Test
    void chouetteGtfsAnalysisIsNotFollowed() throws Exception {
        pollStatusQueue.expectedMessageCount(0);
        Map<String, Object> headers = chouetteImportHeaders(FileType.GTFS.name());
        headers.put(Constants.ANALYZE_ACTION, true);

        trackChouetteImportTemplate.sendBodyAndHeaders("", headers);

        pollStatusQueue.assertIsSatisfied(100);
    }

    @Test
    void finishedFaresImportSendsAnOkEventWithTheFaresJobIdAndMessage() throws Exception {
        when(faresGtfsImportService.getGtfsImportJob("rut", "42"))
                .thenReturn(Optional.of(new FaresImportJob(7L, "FINISHED", "2 produit(s) importé(s), 0 produit(s) rejeté(s), 1 avertissement(s).")));
        updateStatus.expectedMessageCount(1);
        pollStatusQueue.expectedMessageCount(0);

        checkJobStatusTemplate.sendBodyAndHeaders("", pollHeaders());

        updateStatus.assertIsSatisfied();
        pollStatusQueue.assertIsSatisfied(100);
        JobEvent event = event(0);
        assertThat(event.action).isEqualTo(JobEvent.TimetableAction.IMPORT_FARES.name());
        assertThat(event.state).isEqualTo(JobEvent.State.OK);
        assertThat(event.externalId).isEqualTo(7L);
        assertThat(event.correlationId).isEqualTo("corr_id");
        assertThat(event.description).isEqualTo("2 produit(s) importé(s), 0 produit(s) rejeté(s), 1 avertissement(s).");
    }

    @Test
    void failedFaresImportSendsAFailedEvent() throws Exception {
        when(faresGtfsImportService.getGtfsImportJob("rut", "42"))
                .thenReturn(Optional.of(new FaresImportJob(7L, "FAILED", "Error executing import job 7. NullPointerException - null")));
        updateStatus.expectedMessageCount(1);

        checkJobStatusTemplate.sendBodyAndHeaders("", pollHeaders());

        updateStatus.assertIsSatisfied();
        assertThat(event(0).state).isEqualTo(JobEvent.State.FAILED);
        assertThat(event(0).description).isEqualTo("Error executing import job 7. NullPointerException - null");
    }

    @Test
    void processingFaresImportSendsAStartedEventOnceAndIsPolledAgain() throws Exception {
        when(faresGtfsImportService.getGtfsImportJob("rut", "42")).thenReturn(Optional.of(new FaresImportJob(7L, "PROCESSING", null)));
        updateStatus.expectedMessageCount(1);
        pollStatusQueue.expectedMessageCount(1);

        checkJobStatusTemplate.sendBodyAndHeaders("", pollHeaders());

        updateStatus.assertIsSatisfied();
        pollStatusQueue.assertIsSatisfied();
        assertThat(event(0).state).isEqualTo(JobEvent.State.STARTED);
        assertThat(event(0).externalId).isEqualTo(7L);
        assertThat(event(0).description).as("not the description of the import").isNull();

        updateStatus.reset();
        pollStatusQueue.reset();
        updateStatus.expectedMessageCount(0);
        pollStatusQueue.expectedMessageCount(1);
        Map<String, Object> headers = pollHeaders();
        headers.put(Constants.FARES_GTFS_IMPORT_STARTED, true);
        headers.put("loopCounter", 1);

        checkJobStatusTemplate.sendBodyAndHeaders("", headers);

        pollStatusQueue.assertIsSatisfied();
        updateStatus.assertIsSatisfied(100);
    }

    @Test
    void noFaresImportJobSendsNothing() throws Exception {
        when(faresGtfsImportService.getGtfsImportJob("rut", "42")).thenReturn(Optional.empty());
        updateStatus.expectedMessageCount(0);
        pollStatusQueue.expectedMessageCount(0);

        checkJobStatusTemplate.sendBodyAndHeaders("", pollHeaders());

        updateStatus.assertIsSatisfied(100);
        pollStatusQueue.assertIsSatisfied(100);
    }

    @Test
    void unreachableFaresReferentialIsRetriedThenTheImportIsNotFollowed() throws Exception {
        when(faresGtfsImportService.getGtfsImportJob("rut", "42")).thenThrow(new ResourceAccessException("Connection refused"));
        pollStatusQueue.expectedMessageCount(1);

        checkJobStatusTemplate.sendBodyAndHeaders("", pollHeaders());

        pollStatusQueue.assertIsSatisfied();

        pollStatusQueue.reset();
        updateStatus.expectedMessageCount(0);
        pollStatusQueue.expectedMessageCount(0);
        Map<String, Object> headers = pollHeaders();
        headers.put(FARES_GTFS_IMPORT_UNREACHABLE_COUNTER, FARES_GTFS_IMPORT_MAX_LOOKUP_RETRIES);

        checkJobStatusTemplate.sendBodyAndHeaders("", headers);

        updateStatus.assertIsSatisfied(100);
        pollStatusQueue.assertIsSatisfied(100);
    }

    @Test
    void fullFlexImportWithFaresFilesSendsThemToTheFaresReferentialAndFollowsTheImport() throws Exception {
        getBlob.returnReplyBody(constant(zipWith("stops.txt", "fare_products.txt")));
        pollStatusQueue.expectedMessageCount(1);

        launchFullFlexTemplate.sendBodyAndHeaders("", fullFlexHeaders());

        pollStatusQueue.assertIsSatisfied();
        verify(faresGtfsImportService).startGtfsImport(any(byte[].class), eq("gtfs.zip"), eq("rut"), eq("uttu-3"), eq(FaresGtfsVersion.V2));
        Exchange exchange = pollStatusQueue.getExchanges().getFirst();
        assertThat(exchange.getIn().getHeader(Constants.FARES_GTFS_IMPORT_FOLDER)).isEqualTo("uttu-3");
        assertThat(exchange.getIn().getHeader(Constants.FARES_GTFS_IMPORT_PROVIDER)).isEqualTo("rut");
    }

    @Test
    void fullFlexImportWithoutExpectedFaresIsNotLaunched() throws Exception {
        getBlob.expectedMessageCount(0);
        updateStatus.expectedMessageCount(0);
        Map<String, Object> headers = fullFlexHeaders();
        headers.remove(Constants.FARES_GTFS_IMPORT_EXPECTED);

        launchFullFlexTemplate.sendBodyAndHeaders("", headers);

        getBlob.assertIsSatisfied(100);
        updateStatus.assertIsSatisfied(100);
        verify(faresGtfsImportService, never()).startGtfsImport(any(), any(), any(), any(), any());
    }

    @Test
    void fullFlexImportWhoseFaresFilesAreNotFoundSendsAFailedEvent() throws Exception {
        getBlob.returnReplyBody(constant(zipWith("stops.txt", "locations.geojson")));
        updateStatus.expectedMessageCount(1);
        pollStatusQueue.expectedMessageCount(0);

        launchFullFlexTemplate.sendBodyAndHeaders("", fullFlexHeaders());

        updateStatus.assertIsSatisfied();
        pollStatusQueue.assertIsSatisfied(100);
        assertThat(event(0).state).isEqualTo(JobEvent.State.FAILED);
        assertThat(event(0).description).startsWith(MessageConstants.FARES_GTFS_IMPORT_NOT_LAUNCHED);
        verify(faresGtfsImportService, never()).startGtfsImport(any(), any(), any(), any(), any());
    }

    @Test
    void expectedFaresImportIsAnnouncedAtTheStartOfTheImport() throws Exception {
        updateStatus.expectedMessageCount(1);
        Map<String, Object> headers = chouetteImportHeaders(FileType.GTFS.name());
        headers.remove(Constants.JOB_ID);
        headers.put(Constants.FARES_GTFS_IMPORT_EXPECTED, true);

        announceTemplate.sendBodyAndHeaders("", headers);

        updateStatus.assertIsSatisfied();
        JobEvent event = event(0);
        assertThat(event.action).isEqualTo(JobEvent.TimetableAction.IMPORT_FARES.name());
        assertThat(event.state).isEqualTo(JobEvent.State.PENDING);
        assertThat(event.externalId).isNull();
        assertThat(event.description).isNull();
    }

    @Test
    void notExpectedFaresImportIsNotAnnounced() throws Exception {
        updateStatus.expectedMessageCount(0);

        announceTemplate.sendBodyAndHeaders("", chouetteImportHeaders(FileType.GTFS.name()));

        updateStatus.assertIsSatisfied(100);
    }

    @Test
    void faresImportIsNotAnnouncedForAnAnalysis() throws Exception {
        updateStatus.expectedMessageCount(0);
        Map<String, Object> headers = chouetteImportHeaders(FileType.GTFS.name());
        headers.put(Constants.FARES_GTFS_IMPORT_EXPECTED, true);
        headers.put(Constants.ANALYZE_ACTION, true);

        announceTemplate.sendBodyAndHeaders("", headers);

        updateStatus.assertIsSatisfied(100);
    }

    @Test
    void expectedFaresImportNotFoundSendsAFailedEvent() throws Exception {
        when(faresGtfsImportService.getGtfsImportJob("rut", "42")).thenReturn(Optional.empty());
        updateStatus.expectedMessageCount(1);
        pollStatusQueue.expectedMessageCount(0);
        Map<String, Object> headers = pollHeaders();
        headers.put(Constants.FARES_GTFS_IMPORT_EXPECTED, true);

        checkJobStatusTemplate.sendBodyAndHeaders("", headers);

        updateStatus.assertIsSatisfied();
        pollStatusQueue.assertIsSatisfied(100);
        assertThat(event(0).state).isEqualTo(JobEvent.State.FAILED);
        assertThat(event(0).externalId).isNull();
        assertThat(event(0).description).isEqualTo(MessageConstants.FARES_GTFS_IMPORT_NOT_LAUNCHED + " : aucun import trouvé dans le référentiel tarifaire pour le job 42");
    }

    @Test
    void expectedFaresImportWithAnUnreachableFaresReferentialSendsAFailedEvent() throws Exception {
        when(faresGtfsImportService.getGtfsImportJob("rut", "42")).thenThrow(new ResourceAccessException("Connection refused"));
        updateStatus.expectedMessageCount(1);
        pollStatusQueue.expectedMessageCount(0);
        Map<String, Object> headers = pollHeaders();
        headers.put(Constants.FARES_GTFS_IMPORT_EXPECTED, true);
        headers.put(FARES_GTFS_IMPORT_UNREACHABLE_COUNTER, FARES_GTFS_IMPORT_MAX_LOOKUP_RETRIES);

        checkJobStatusTemplate.sendBodyAndHeaders("", headers);

        updateStatus.assertIsSatisfied();
        pollStatusQueue.assertIsSatisfied(100);
        assertThat(event(0).state).isEqualTo(JobEvent.State.FAILED);
        assertThat(event(0).description).isEqualTo(MessageConstants.FARES_REFERENTIAL_UNREACHABLE);
    }

    @Test
    void startedFaresImportWithAnUnreachableFaresReferentialSendsAFailedEvent() throws Exception {
        when(faresGtfsImportService.getGtfsImportJob("rut", "42")).thenThrow(new ResourceAccessException("Connection refused"));
        updateStatus.expectedMessageCount(1);
        pollStatusQueue.expectedMessageCount(0);
        Map<String, Object> headers = pollHeaders();
        headers.put(Constants.FARES_GTFS_IMPORT_STARTED, true);
        headers.put(FARES_GTFS_IMPORT_UNREACHABLE_COUNTER, FARES_GTFS_IMPORT_MAX_LOOKUP_RETRIES);

        checkJobStatusTemplate.sendBodyAndHeaders("", headers);

        updateStatus.assertIsSatisfied();
        pollStatusQueue.assertIsSatisfied(100);
        assertThat(event(0).state).isEqualTo(JobEvent.State.FAILED);
        assertThat(event(0).description).isEqualTo(MessageConstants.FARES_REFERENTIAL_UNREACHABLE);
    }

    @Test
    void reachableFaresReferentialResetsTheUnreachableCounter() throws Exception {
        when(faresGtfsImportService.getGtfsImportJob("rut", "42")).thenReturn(Optional.of(new FaresImportJob(7L, "PROCESSING", null)));
        pollStatusQueue.expectedMessageCount(1);
        Map<String, Object> headers = pollHeaders();
        headers.put(Constants.FARES_GTFS_IMPORT_STARTED, true);
        headers.put(FARES_GTFS_IMPORT_UNREACHABLE_COUNTER, FARES_GTFS_IMPORT_MAX_LOOKUP_RETRIES);

        checkJobStatusTemplate.sendBodyAndHeaders("", headers);

        pollStatusQueue.assertIsSatisfied();
        assertThat(pollStatusQueue.getExchanges().getFirst().getIn().getHeader(FARES_GTFS_IMPORT_UNREACHABLE_COUNTER)).isEqualTo(0);
    }

    @Test
    void expectedFaresImportOfAFailedFullFlexImportIsFailed() throws Exception {
        updateStatus.expectedMessageCount(1);

        cancelFullFlexTemplate.sendBodyAndHeaders("", fullFlexHeaders());

        updateStatus.assertIsSatisfied();
        assertThat(event(0).action).isEqualTo(JobEvent.TimetableAction.IMPORT_FARES.name());
        assertThat(event(0).state).isEqualTo(JobEvent.State.FAILED);
        assertThat(event(0).externalId).as("not the Uttu job id").isNull();
        assertThat(event(0).description).isEqualTo(MessageConstants.FARES_GTFS_IMPORT_NOT_LAUNCHED + " : l'import GTFS Flex est en erreur");
    }

    @Test
    void notExpectedFaresImportOfAFailedFullFlexImportSendsNothing() throws Exception {
        updateStatus.expectedMessageCount(0);
        Map<String, Object> headers = fullFlexHeaders();
        headers.remove(Constants.FARES_GTFS_IMPORT_EXPECTED);

        cancelFullFlexTemplate.sendBodyAndHeaders("", headers);

        updateStatus.assertIsSatisfied(100);
    }

    @Test
    void fullFlexImportWhenTheFaresImportCannotBeStartedSendsAFailedEvent() throws Exception {
        getBlob.returnReplyBody(constant(zipWith("stops.txt", "fare_attributes.txt", "fare_rules.txt")));
        doThrow(new ResourceAccessException("Connection refused"))
                .when(faresGtfsImportService).startGtfsImport(any(), any(), any(), any(), eq(FaresGtfsVersion.V1));
        updateStatus.expectedMessageCount(1);
        pollStatusQueue.expectedMessageCount(0);

        launchFullFlexTemplate.sendBodyAndHeaders("", fullFlexHeaders());

        updateStatus.assertIsSatisfied();
        pollStatusQueue.assertIsSatisfied(100);
        JobEvent event = event(0);
        assertThat(event.action).isEqualTo(JobEvent.TimetableAction.IMPORT_FARES.name());
        assertThat(event.state).isEqualTo(JobEvent.State.FAILED);
        assertThat(event.externalId).isNull();
        assertThat(event.description).isEqualTo("Import des fichiers tarifaires non lancé : Connection refused");
    }

    @Test
    void importWithStandardDataIsNotLaunchedAsFullFlex() throws Exception {
        getBlob.expectedMessageCount(0);
        Map<String, Object> headers = fullFlexHeaders();
        headers.remove(Constants.GTFS_FLEX_ONLY);

        launchFullFlexTemplate.sendBodyAndHeaders("", headers);

        getBlob.assertIsSatisfied(100);
    }

    private JobEvent event(int index) {
        return JobEvent.fromString(updateStatus.getExchanges().get(index).getIn().getBody(String.class));
    }

    private static Map<String, Object> commonHeaders() {
        Map<String, Object> headers = new HashMap<>();
        headers.put(Constants.DESCRIPTION, "description of the import");
        headers.put(Constants.PROVIDER_ID, "2");
        headers.put(Constants.FILE_NAME, "gtfs.zip");
        headers.put(Constants.CORRELATION_ID, "corr_id");
        return headers;
    }

    private static Map<String, Object> chouetteImportHeaders(String fileType) {
        Map<String, Object> headers = commonHeaders();
        headers.put(Constants.FILE_TYPE, fileType);
        headers.put(Constants.JOB_ID, "42");
        headers.put(Constants.CHOUETTE_REFERENTIAL, "rut");
        return headers;
    }

    private static Map<String, Object> pollHeaders() {
        Map<String, Object> headers = chouetteImportHeaders(FileType.GTFS.name());
        headers.put(Constants.FARES_GTFS_IMPORT_FOLDER, "42");
        headers.put(Constants.FARES_GTFS_IMPORT_PROVIDER, "rut");
        return headers;
    }

    private static Map<String, Object> fullFlexHeaders() {
        Map<String, Object> headers = commonHeaders();
        headers.put(Constants.FILE_TYPE, FileType.GTFS.name());
        headers.put(Constants.GTFS_FLEX_ONLY, true);
        headers.put(Constants.FARES_GTFS_IMPORT_EXPECTED, true);
        headers.put(Constants.FILE_HANDLE, "rut/inbound/gtfs.zip");
        headers.put(Constants.JOB_ID, "3");
        return headers;
    }

    private static byte[] zipWith(String... fileNames) {
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream(); ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (String fileName : fileNames) {
                zip.putNextEntry(new ZipEntry(fileName));
                zip.write("header\n".getBytes());
                zip.closeEntry();
            }
            zip.finish();
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
