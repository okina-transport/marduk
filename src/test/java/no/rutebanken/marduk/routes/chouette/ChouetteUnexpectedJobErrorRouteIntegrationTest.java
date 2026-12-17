package no.rutebanken.marduk.routes.chouette;

import no.rutebanken.marduk.Constants;
import no.rutebanken.marduk.MardukRouteBuilderIntegrationTestBase;
import no.rutebanken.marduk.domain.ExportTemplate;
import no.rutebanken.marduk.repository.ExportTemplateDAO;
import no.rutebanken.marduk.routes.status.JobEvent;
import org.apache.camel.EndpointInject;
import org.apache.camel.Produce;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.AdviceWith;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static no.rutebanken.marduk.Constants.EXPORT_CONFIGURATION_ID;
import static no.rutebanken.marduk.Constants.EXPORT_NAME;
import static no.rutebanken.marduk.Constants.GTFS_EXPORT_GLOBAL;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_ID_CHOUETTE_POLL_UNEXPECTED_ERROR;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_ID_NOTIFY_UNEXPECTED_JOB_ERROR;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_PROCESS_EXPORT_RESULT;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_UPDATE_STATUS;
import static org.apache.camel.builder.Builder.constant;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * An unexpected exception while following a Chouette job must end with a FAILED job event,
 * otherwise the job stays "in progress" forever in the exports screen.
 */
class ChouetteUnexpectedJobErrorRouteIntegrationTest extends MardukRouteBuilderIntegrationTestBase {

    private static final String TEMPLATE_ID = "42";

    @EndpointInject("mock:updateStatus")
    protected MockEndpoint updateStatus;

    @EndpointInject("mock:rescheduleJob")
    protected MockEndpoint rescheduleJob;

    @Produce("jms:queue:ChouettePollStatusQueue")
    protected ProducerTemplate pollStartTemplate;

    @Produce("jms:queue:ChouetteExportGtfsQueue")
    protected ProducerTemplate gtfsExportTemplate;

    @Produce(ROUTE_PROCESS_EXPORT_RESULT)
    protected ProducerTemplate processExportResultTemplate;

    @MockitoBean
    protected ExportTemplateDAO exportTemplateDAO;

    @Value("${chouette.url}")
    private String chouetteUrl;

    @BeforeEach
    void beforeEach() {
        when(providerRepository.getProviders()).thenReturn(providers);
        when(providerRepository.getProvider(2L)).thenReturn(providers.get(0));
        when(providerRepository.getProvider(3L)).thenReturn(providers.get(1));
        when(exportTemplateDAO.getById("rut", TEMPLATE_ID)).thenReturn(new ExportTemplate());
    }

    @Test
    void unexpectedErrorWhileProcessingJobSendsFailedEvent() throws Exception {
        AdviceWith.adviceWith(context, "chouette-validate-job-status-parameters", a ->
                a.weaveByToUri("direct:checkJobStatus").replace().throwException(new IllegalArgumentException("No URL found for action report.")));
        mockUpdateStatusIn(ROUTE_ID_NOTIFY_UNEXPECTED_JOB_ERROR);
        context.start();

        updateStatus.expectedMessageCount(1);

        Map<String, Object> headers = pollHeaders();
        headers.put(EXPORT_CONFIGURATION_ID, TEMPLATE_ID);
        pollStartTemplate.sendBodyAndHeaders(null, headers);

        updateStatus.assertIsSatisfied();
        assertTemplateSavedWithStatus("FAILED");
        JobEvent event = JobEvent.fromString(updateStatus.getReceivedExchanges().getFirst().getIn().getBody(String.class));
        assertThat(event.state).isEqualTo(JobEvent.State.FAILED);
        assertThat(event.action).isEqualTo(JobEvent.TimetableAction.EXPORT.name());
        assertThat(event.type).isEqualTo("gtfs");
        assertThat(event.description).contains("No URL found for action report.");
    }

    @Test
    void errorWhileGettingJobStatusReschedulesPoll() throws Exception {
        AdviceWith.adviceWith(context, "chouette-validate-job-status-parameters", a ->
                a.weaveByToUri("direct:checkJobStatus").replace()
                        // same state as when the HTTP call to Chouette for the job status fails
                        .setProperty("pollingJobStatus", constant(true))
                        .setHeader("loopCounter", constant(1))
                        .throwException(new java.net.ConnectException("Connection refused")));
        AdviceWith.adviceWith(context, ROUTE_ID_CHOUETTE_POLL_UNEXPECTED_ERROR, a ->
                a.interceptSendToEndpoint("direct:rescheduleJob").skipSendToOriginalEndpoint().to("mock:rescheduleJob"));
        mockUpdateStatusIn(ROUTE_ID_NOTIFY_UNEXPECTED_JOB_ERROR);
        context.start();

        rescheduleJob.expectedMessageCount(1);
        updateStatus.expectedMessageCount(0);

        pollStartTemplate.sendBodyAndHeaders(null, pollHeaders());

        rescheduleJob.assertIsSatisfied();
        updateStatus.assertIsSatisfied();
        verifyNoInteractions(exportTemplateDAO);
    }

    @Test
    void failedGtfsExportFromTemplateMarksTemplateFailed() throws Exception {
        AdviceWith.adviceWith(context, "handle-gtfs-export-error", a ->
                a.interceptSendToEndpoint(ROUTE_UPDATE_STATUS).skipSendToOriginalEndpoint().to("mock:updateStatus"));
        context.start();

        updateStatus.expectedMessageCount(1);

        // Chouette job terminated with a NOK action report (e.g. "The field stop_id must be unique")
        Map<String, Object> headers = pollHeaders();
        headers.put(GTFS_EXPORT_GLOBAL, false);
        headers.put("action_report_result", "NOK");
        headers.put(EXPORT_CONFIGURATION_ID, TEMPLATE_ID);
        processExportResultTemplate.sendBodyAndHeaders(null, headers);

        updateStatus.assertIsSatisfied();
        assertThat(JobEvent.fromString(updateStatus.getReceivedExchanges().getFirst().getIn().getBody(String.class)).state)
                .isEqualTo(JobEvent.State.FAILED);
        assertTemplateSavedWithStatus("FAILED");
    }

    @Test
    void failedExportNotLaunchedFromTemplateDoesNotTouchTemplates() throws Exception {
        AdviceWith.adviceWith(context, "handle-gtfs-export-error", a ->
                a.interceptSendToEndpoint(ROUTE_UPDATE_STATUS).skipSendToOriginalEndpoint().to("mock:updateStatus"));
        context.start();

        updateStatus.expectedMessageCount(1);

        Map<String, Object> headers = pollHeaders();
        headers.put(GTFS_EXPORT_GLOBAL, false);
        headers.put("action_report_result", "NOK");
        processExportResultTemplate.sendBodyAndHeaders(null, headers);

        updateStatus.assertIsSatisfied();
        verifyNoInteractions(exportTemplateDAO);
    }

    private void assertTemplateSavedWithStatus(String status) {
        ArgumentCaptor<ExportTemplate> saved = ArgumentCaptor.forClass(ExportTemplate.class);
        verify(exportTemplateDAO, timeout(5000)).saveExportTemplate(eq("rut"), saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo(status);
    }

    @Test
    void unexpectedErrorWhileLaunchingGtfsExportSendsFailedEvent() throws Exception {
        AdviceWith.adviceWith(context, "chouette-send-export-job", a -> {
            a.weaveByToUri(chouetteUrl + "/chouette_iev/referentials/${header." + Constants.CHOUETTE_REFERENTIAL + "}/exporter/gtfs")
                    .replace().throwException(new IllegalStateException("Chouette unavailable"));
            a.interceptSendToEndpoint(ROUTE_UPDATE_STATUS).skipSendToOriginalEndpoint().to("mock:updateStatus");
        });
        mockUpdateStatusIn(ROUTE_ID_NOTIFY_UNEXPECTED_JOB_ERROR);
        context.start();

        // PENDING when the export is launched, then FAILED
        updateStatus.expectedMessageCount(2);

        Map<String, Object> headers = new HashMap<>();
        headers.put(Constants.PROVIDER_ID, "2");
        headers.put(GTFS_EXPORT_GLOBAL, false);
        headers.put(EXPORT_NAME, "testExport");
        gtfsExportTemplate.sendBodyAndHeaders(null, headers);

        updateStatus.assertIsSatisfied();
        List<JobEvent> events = updateStatus.getReceivedExchanges().stream()
                .map(e -> JobEvent.fromString(e.getIn().getBody(String.class)))
                .toList();
        assertThat(events).extracting(e -> e.state).containsExactly(JobEvent.State.PENDING, JobEvent.State.FAILED);
        assertThat(events.getLast().action).isEqualTo(JobEvent.TimetableAction.EXPORT.name());
        assertThat(events.getLast().correlationId).isEqualTo(events.getFirst().correlationId);
        assertThat(events.getLast().description).contains("Chouette unavailable");
    }

    private void mockUpdateStatusIn(String routeId) throws Exception {
        AdviceWith.adviceWith(context, routeId, a ->
                a.interceptSendToEndpoint(ROUTE_UPDATE_STATUS).skipSendToOriginalEndpoint().to("mock:updateStatus"));
    }

    private Map<String, Object> pollHeaders() {
        Map<String, Object> headers = new HashMap<>();
        headers.put(Constants.PROVIDER_ID, "2");
        headers.put(Constants.FILE_NAME, "GTFS");
        headers.put(Constants.FILE_TYPE, "gtfs");
        headers.put(Constants.CORRELATION_ID, "corr_id");
        headers.put(Constants.JOB_ID, "1");
        headers.put(Constants.JOB_STATUS_ROUTING_DESTINATION, "mock:destination");
        headers.put(Constants.JOB_STATUS_URL, chouetteUrl + "/chouette_iev/referentials/rut/scheduled_jobs/1");
        headers.put(Constants.JOB_STATUS_JOB_TYPE, JobEvent.TimetableAction.EXPORT.name());
        return headers;
    }
}
