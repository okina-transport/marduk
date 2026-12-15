package no.rutebanken.marduk.routes.chouette;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import no.rutebanken.marduk.Constants;
import no.rutebanken.marduk.MardukRouteBuilderIntegrationTestBase;
import no.rutebanken.marduk.routes.status.JobEvent;
import org.apache.camel.EndpointInject;
import org.apache.camel.Exchange;
import org.apache.camel.Produce;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.AdviceWith;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.ConnectException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_CHOUETTE_TH_SM_GENERATE;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_CHOUETTE_TH_SM_GENERATION_CRON;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_ID_CHOUETTE_TH_SM_GENERATION_CRON;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_ID_CHOUETTE_TH_SM_POLL_GENERATION;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_ID_CHOUETTE_TH_SM_START_GENERATION;
import static org.apache.camel.builder.Builder.constant;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.Mockito.when;

class ChouetteThSmGenerationRouteIntegrationTest extends MardukRouteBuilderIntegrationTestBase {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @EndpointInject("mock:updateStatus")
    protected MockEndpoint updateStatus;

    @EndpointInject("mock:chouettePostGeneration")
    protected MockEndpoint chouettePostGeneration;

    @EndpointInject("mock:chouetteGetGeneration")
    protected MockEndpoint chouetteGetGeneration;

    @EndpointInject("mock:chouetteGetDatasets")
    protected MockEndpoint chouetteGetDatasets;

    @EndpointInject("mock:checkScheduledJobs")
    protected MockEndpoint checkScheduledJobs;

    @Produce(ROUTE_CHOUETTE_TH_SM_GENERATE)
    protected ProducerTemplate generateTemplate;

    @Produce(ROUTE_CHOUETTE_TH_SM_GENERATION_CRON)
    protected ProducerTemplate cronTemplate;

    @Produce("direct:processTransferExportResult")
    protected ProducerTemplate processTransferExportResultTemplate;

    @Produce("http:localhost:{{server.port}}/services/timetable_admin/th-sm/datasets/rut/generations")
    protected ProducerTemplate restGenerateTemplate;

    @Value("${chouette.url}")
    private String chouetteUrl;

    @Autowired
    private ChouetteThSmGenerationRouteBuilder thSmGenerationRouteBuilder;

    @BeforeEach
    void beforeEach() {
        when(providerRepository.getProviders()).thenReturn(providers);
        when(providerRepository.getProvider(2L)).thenReturn(providers.getFirst());
        when(providerRepository.getByReferential("rut")).thenReturn(Optional.of(providers.getFirst()));
    }

    @Test
    void generationRunningThenOk() throws Exception {
        adviseChouetteAndStatus();
        context.start();

        replyToPost(202, "{\"id\":42}");
        replyToPolls(generation("RUNNING", "null", "null", null), generation("RUNNING", "null", "null", null), generation("OK", "159944", "4200", null));
        chouettePostGeneration.expectedMessageCount(1);
        chouetteGetGeneration.expectedMessageCount(3);
        updateStatus.expectedMessageCount(3);

        generateTemplate.sendBodyAndHeaders(null, ishtarHeaders());

        chouettePostGeneration.assertIsSatisfied();
        chouetteGetGeneration.assertIsSatisfied();
        updateStatus.assertIsSatisfied();

        JsonNode request = MAPPER.readTree(chouettePostGeneration.getReceivedExchanges().getFirst().getIn().getBody(String.class));
        assertEquals("rut", chouettePostGeneration.getReceivedExchanges().getFirst().getIn().getHeader(Constants.CHOUETTE_REFERENTIAL));
        assertNull(request.get("dataset"));
        assertEquals("ISHTAR", request.get("origin").asText());
        assertEquals("corr-1", request.get("correlationId").asText());
        assertEquals("admin", request.get("username").asText());

        List<JobEvent> events = events();
        assertEquals(List.of(JobEvent.State.PENDING, JobEvent.State.STARTED, JobEvent.State.OK), events.stream().map(ev -> ev.state).toList());
        for (JobEvent event : events) {
            assertEquals("TH_SM_GENERATION", event.action);
            assertEquals(JobEvent.JobDomain.TIMETABLE, event.domain);
            assertEquals(2L, event.providerId);
            assertEquals("rut", event.referential);
            assertEquals("corr-1", event.correlationId);
            assertEquals("ISHTAR", event.triggerOrigin);
            assertEquals("admin", event.username);
        }
        assertEquals(42L, events.get(2).externalId);
        assertEquals("{\"rowCount\":159944,\"durationMs\":4200}", events.get(2).metrics);
    }

    @Test
    void generationRunningThenFailed() throws Exception {
        adviseChouetteAndStatus();
        context.start();

        replyToPost(202, "{\"id\":42}");
        replyToPolls(generation("RUNNING", "null", "null", null), generation("FAILED", "null", "1200", "disk full"));
        chouetteGetGeneration.expectedMessageCount(2);
        updateStatus.expectedMessageCount(3);

        generateTemplate.sendBodyAndHeaders(null, ishtarHeaders());

        chouetteGetGeneration.assertIsSatisfied();
        updateStatus.assertIsSatisfied();

        List<JobEvent> events = events();
        assertEquals(List.of(JobEvent.State.PENDING, JobEvent.State.STARTED, JobEvent.State.FAILED), events.stream().map(ev -> ev.state).toList());
        assertEquals("disk full", events.get(2).description);
        assertEquals("{\"durationMs\":1200}", events.get(2).metrics);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            400 | {"error":"Invalid body: origin"}                     | Chouette HTTP 400: Invalid body: origin
            404 | {"error":"Dataset rut not found or not eligible"}    | Chouette HTTP 404: Dataset rut not found or not eligible
            409 | {"error":"A generation is already running"}          | Chouette HTTP 409: A generation is already running
            503 | {"error":"GENERATE_TH_SM_DATA is not true"}          | Chouette HTTP 503: GENERATE_TH_SM_DATA is not true
            500 | <html>java.lang.NullPointerException</html>          | Chouette HTTP 500
            """)
    void generationRejectedByChouette(int status, String body, String expectedDescription) throws Exception {
        adviseChouetteAndStatus();
        context.start();

        replyToPost(status, body);
        chouetteGetGeneration.expectedMessageCount(0);
        updateStatus.expectedMessageCount(2);

        generateTemplate.sendBodyAndHeaders(null, ishtarHeaders());

        updateStatus.assertIsSatisfied();
        chouetteGetGeneration.assertIsSatisfied();

        List<JobEvent> events = events();
        assertEquals(List.of(JobEvent.State.PENDING, JobEvent.State.FAILED), events.stream().map(ev -> ev.state).toList());
        assertEquals(expectedDescription, events.get(1).description);
    }

    @Test
    void generationAcceptedWithoutIdFails() throws Exception {
        adviseChouetteAndStatus();
        context.start();

        replyToPost(202, "{}");
        chouetteGetGeneration.expectedMessageCount(0);
        updateStatus.expectedMessageCount(2);

        generateTemplate.sendBodyAndHeaders(null, ishtarHeaders());

        updateStatus.assertIsSatisfied();
        chouetteGetGeneration.assertIsSatisfied();

        List<JobEvent> events = events();
        assertEquals(List.of(JobEvent.State.PENDING, JobEvent.State.FAILED), events.stream().map(ev -> ev.state).toList());
        assertEquals("Chouette HTTP 502: Chouette answer without generation id", events.get(1).description);
    }

    @Test
    void generationAcceptedWithNonJsonBodyFails() throws Exception {
        adviseChouetteAndStatus();
        context.start();

        replyToPost(202, "accepted");
        chouetteGetGeneration.expectedMessageCount(0);
        updateStatus.expectedMessageCount(2);

        generateTemplate.sendBodyAndHeaders(null, ishtarHeaders());

        updateStatus.assertIsSatisfied();
        chouetteGetGeneration.assertIsSatisfied();

        List<JobEvent> events = events();
        assertEquals(List.of(JobEvent.State.PENDING, JobEvent.State.FAILED), events.stream().map(ev -> ev.state).toList());
        assertEquals("Chouette HTTP 502: Chouette answer without generation id", events.get(1).description);
    }

    @Test
    void cronGeneratesAllowListedDatasetsWithKnownProvider() throws Exception {
        adviseChouetteAndStatus();
        context.start();

        chouetteGetDatasets.returnReplyBody(constant("[{\"dataset\":\"rut\",\"inAllowList\":true,\"fileLastModified\":null,\"lastGeneration\":null},"
                + "{\"dataset\":\"unknown\",\"inAllowList\":true,\"fileLastModified\":null,\"lastGeneration\":null}]"));
        replyToPost(503, "{\"error\":\"GENERATE_TH_SM_DATA is not true\"}");
        chouettePostGeneration.expectedMessageCount(1);
        updateStatus.expectedMessageCount(2);

        cronTemplate.sendBody(null);

        chouettePostGeneration.assertIsSatisfied();
        updateStatus.assertIsSatisfied();

        JsonNode request = MAPPER.readTree(chouettePostGeneration.getReceivedExchanges().getFirst().getIn().getBody(String.class));
        assertEquals("rut", chouettePostGeneration.getReceivedExchanges().getFirst().getIn().getHeader(Constants.CHOUETTE_REFERENTIAL));
        assertNull(request.get("dataset"));
        assertEquals("CRON", request.get("origin").asText());
        List<JobEvent> events = events();
        assertEquals(List.of(JobEvent.State.PENDING, JobEvent.State.FAILED), events.stream().map(ev -> ev.state).toList());
        assertEquals("CRON", events.get(1).triggerOrigin);
        assertEquals(2L, events.get(1).providerId);
        assertEquals(events.getFirst().correlationId, events.get(1).correlationId);
    }

    @Test
    void transferOkTriggersGenerationAndIgnoresNotEligibleDataset() throws Exception {
        ReflectionTestUtils.setField(thSmGenerationRouteBuilder, "onTransferEnabled", true);
        adviseChouetteAndStatus();
        AdviceWith.adviceWith(context, "chouette-process-transfer-status", a -> a.interceptSendToEndpoint("direct:checkScheduledJobsBeforeTriggeringRBSpaceValidation")
                .skipSendToOriginalEndpoint().to("mock:checkScheduledJobs"));
        context.start();

        replyToPost(404, "{\"error\":\"rut is not in GENERATE_TH_SM_DATASETS\"}");
        chouettePostGeneration.expectedMessageCount(1);
        checkScheduledJobs.expectedMessageCount(1);
        // Only the DATASPACE_TRANSFER OK event, no TH_SM_GENERATION event on a 404
        updateStatus.expectedMessageCount(1);
        updateStatus.setAssertPeriod(1000);

        Map<String, Object> headers = new HashMap<>();
        headers.put(Constants.PROVIDER_ID, "2");
        headers.put(Constants.CHOUETTE_REFERENTIAL, "rut");
        headers.put(Constants.CORRELATION_ID, "transfer-corr");
        headers.put("action_report_result", "OK");
        processTransferExportResultTemplate.sendBodyAndHeaders(null, headers);

        chouettePostGeneration.assertIsSatisfied();
        checkScheduledJobs.assertIsSatisfied();
        updateStatus.assertIsSatisfied();

        JsonNode request = MAPPER.readTree(chouettePostGeneration.getReceivedExchanges().getFirst().getIn().getBody(String.class));
        assertEquals("rut", chouettePostGeneration.getReceivedExchanges().getFirst().getIn().getHeader(Constants.CHOUETTE_REFERENTIAL));
        assertNull(request.get("dataset"));
        assertEquals("TRANSFER", request.get("origin").asText());
        assertNotEquals("transfer-corr", request.get("correlationId").asText());
        assertEquals("DATASPACE_TRANSFER", events().getFirst().action);
    }

    @ParameterizedTest
    @ValueSource(ints = {409, 503})
    void transferOkIgnoresGenerationAlreadyRunningOrDisabled(int status) throws Exception {
        ReflectionTestUtils.setField(thSmGenerationRouteBuilder, "onTransferEnabled", true);
        adviseChouetteAndStatus();
        AdviceWith.adviceWith(context, "chouette-process-transfer-status", a -> a.interceptSendToEndpoint("direct:checkScheduledJobsBeforeTriggeringRBSpaceValidation")
                .skipSendToOriginalEndpoint().to("mock:checkScheduledJobs"));
        context.start();

        replyToPost(status, "{\"error\":\"not started\"}");
        chouettePostGeneration.expectedMessageCount(1);
        // Only the DATASPACE_TRANSFER OK event, no TH_SM_GENERATION event
        updateStatus.expectedMessageCount(1);
        updateStatus.setAssertPeriod(1000);

        Map<String, Object> headers = new HashMap<>();
        headers.put(Constants.PROVIDER_ID, "2");
        headers.put(Constants.CHOUETTE_REFERENTIAL, "rut");
        headers.put(Constants.CORRELATION_ID, "transfer-corr");
        headers.put("action_report_result", "OK");
        processTransferExportResultTemplate.sendBodyAndHeaders(null, headers);

        chouettePostGeneration.assertIsSatisfied();
        updateStatus.assertIsSatisfied();

        assertEquals("DATASPACE_TRANSFER", events().getFirst().action);
    }

    @Test
    void transferOkGenerationStartedSendsEvents() throws Exception {
        ReflectionTestUtils.setField(thSmGenerationRouteBuilder, "onTransferEnabled", true);
        adviseChouetteAndStatus();
        AdviceWith.adviceWith(context, "chouette-process-transfer-status", a -> a.interceptSendToEndpoint("direct:checkScheduledJobsBeforeTriggeringRBSpaceValidation")
                .skipSendToOriginalEndpoint().to("mock:checkScheduledJobs"));
        context.start();

        replyToPost(202, "{\"id\":42}");
        replyToPolls(generation("OK", "10", "5", null));
        updateStatus.expectedMessageCount(4);

        Map<String, Object> headers = new HashMap<>();
        headers.put(Constants.PROVIDER_ID, "2");
        headers.put(Constants.CHOUETTE_REFERENTIAL, "rut");
        headers.put(Constants.CORRELATION_ID, "transfer-corr");
        headers.put("action_report_result", "OK");
        processTransferExportResultTemplate.sendBodyAndHeaders(null, headers);

        updateStatus.assertIsSatisfied();

        List<JobEvent> thSmEvents = events().stream().filter(ev -> "TH_SM_GENERATION".equals(ev.action)).toList();
        assertEquals(List.of(JobEvent.State.PENDING, JobEvent.State.STARTED, JobEvent.State.OK), thSmEvents.stream().map(ev -> ev.state).toList());
        assertEquals("TRANSFER", thSmEvents.getFirst().triggerOrigin);
        assertEquals(2L, thSmEvents.getFirst().providerId);
    }

    @Test
    void pollFailuresAreRetriedUntilOk() throws Exception {
        adviseChouetteAndStatus();
        context.start();

        replyToPost(202, "{\"id\":42}");
        replyToPolls(new ConnectException("Connection refused"), 503, generation("OK", "10", "5", null));
        chouetteGetGeneration.expectedMessageCount(3);
        updateStatus.expectedMessageCount(3);

        generateTemplate.sendBodyAndHeaders(null, ishtarHeaders());

        chouetteGetGeneration.assertIsSatisfied();
        updateStatus.assertIsSatisfied();

        List<JobEvent> events = events();
        assertEquals(List.of(JobEvent.State.PENDING, JobEvent.State.STARTED, JobEvent.State.OK), events.stream().map(ev -> ev.state).toList());
        assertEquals("{\"rowCount\":10,\"durationMs\":5}", events.get(2).metrics);
    }

    @Test
    void pollAlwaysFailingTimesOutWithLastError() throws Exception {
        ReflectionTestUtils.setField(thSmGenerationRouteBuilder, "maxRetries", 2);
        adviseChouetteAndStatus();
        context.start();

        replyToPost(202, "{\"id\":42}");
        replyToPolls(503);
        chouetteGetGeneration.expectedMessageCount(3);
        updateStatus.expectedMessageCount(3);

        generateTemplate.sendBodyAndHeaders(null, ishtarHeaders());

        chouetteGetGeneration.assertIsSatisfied();
        updateStatus.assertIsSatisfied();

        List<JobEvent> events = events();
        assertEquals(List.of(JobEvent.State.PENDING, JobEvent.State.STARTED, JobEvent.State.TIMEOUT), events.stream().map(ev -> ev.state).toList());
        assertEquals("Poll failed: Chouette HTTP 503", events.get(2).description);
    }

    @Test
    void timeoutAfterRecoveredPollHasNoStaleError() throws Exception {
        ReflectionTestUtils.setField(thSmGenerationRouteBuilder, "maxRetries", 2);
        adviseChouetteAndStatus();
        context.start();

        replyToPost(202, "{\"id\":42}");
        replyToPolls(503, generation("RUNNING", "null", "null", null));
        chouetteGetGeneration.expectedMessageCount(3);
        updateStatus.expectedMessageCount(3);

        generateTemplate.sendBodyAndHeaders(null, ishtarHeaders());

        chouetteGetGeneration.assertIsSatisfied();
        updateStatus.assertIsSatisfied();

        List<JobEvent> events = events();
        assertEquals(List.of(JobEvent.State.PENDING, JobEvent.State.STARTED, JobEvent.State.TIMEOUT), events.stream().map(ev -> ev.state).toList());
        assertNull(events.get(2).description);
    }

    @Test
    void restGenerateRejectedReturnsChouetteStatusAndError() throws Exception {
        adviseChouetteAndStatus();
        context.start();

        replyToPost(409, "{\"error\":\"A generation is already running\"}");
        updateStatus.expectedMessageCount(2);

        Exchange response = restGenerate();

        updateStatus.assertIsSatisfied();

        assertEquals(409, response.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE, Integer.class));
        JsonNode body = MAPPER.readTree(response.getMessage().getBody(String.class));
        assertEquals("A generation is already running", body.get("error").asText());
        String correlationId = body.get("correlationId").asText();
        List<JobEvent> events = events();
        assertEquals(List.of(JobEvent.State.PENDING, JobEvent.State.FAILED), events.stream().map(ev -> ev.state).toList());
        assertEquals(correlationId, events.getFirst().correlationId);
        assertEquals(correlationId, events.get(1).correlationId);
        assertEquals("ISHTAR", events.getFirst().triggerOrigin);
        assertEquals("rut", events.getFirst().referential);
        assertNull(events.getFirst().metrics);
    }

    @Test
    void restGenerateAcceptedReturnsCorrelationId() throws Exception {
        adviseChouetteAndStatus();
        context.start();

        replyToPost(202, "{\"id\":42}");
        replyToPolls(generation("OK", "10", "5", null));
        updateStatus.expectedMessageCount(3);

        Exchange response = restGenerate();

        updateStatus.assertIsSatisfied();

        assertEquals(202, response.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE, Integer.class));
        JsonNode body = MAPPER.readTree(response.getMessage().getBody(String.class));
        assertNull(body.get("error"));
        assertEquals(events().getFirst().correlationId, body.get("correlationId").asText());
    }

    @Test
    void restGenerateChouetteUnreachableReturns502AndFailsJob() throws Exception {
        adviseChouetteAndStatus();
        context.start();

        chouettePostGeneration.whenAnyExchangeReceived(e -> {
            throw new ConnectException("Connection refused: chouette.internal:8080");
        });
        updateStatus.expectedMessageCount(2);

        Exchange response = restGenerate();

        updateStatus.assertIsSatisfied();

        assertEquals(502, response.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE, Integer.class));
        JsonNode body = MAPPER.readTree(response.getMessage().getBody(String.class));
        assertEquals("Chouette unreachable", body.get("error").asText());
        List<JobEvent> events = events();
        assertEquals(List.of(JobEvent.State.PENDING, JobEvent.State.FAILED), events.stream().map(ev -> ev.state).toList());
        assertEquals("Chouette HTTP 502: Chouette unreachable", events.get(1).description);
        assertEquals(body.get("correlationId").asText(), events.get(1).correlationId);
    }

    @Test
    void restGenerateRejectedWithoutJsonErrorExposesStatusOnly() throws Exception {
        adviseChouetteAndStatus();
        context.start();

        replyToPost(500, "<html>java.lang.NullPointerException at mobi.chouette...</html>");
        updateStatus.expectedMessageCount(2);

        Exchange response = restGenerate();

        updateStatus.assertIsSatisfied();

        assertEquals(500, response.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE, Integer.class));
        JsonNode body = MAPPER.readTree(response.getMessage().getBody(String.class));
        assertEquals("Chouette HTTP 500", body.get("error").asText());
        assertEquals("Chouette HTTP 500", events().get(1).description);
    }

    @Test
    void httpHeadersAreNotForwardedToChouetteNorToPollMessages() throws Exception {
        adviseChouetteAndStatus();
        context.start();

        chouettePostGeneration.whenAnyExchangeReceived(e -> {
            e.getMessage().setHeader(Exchange.HTTP_RESPONSE_CODE, 202);
            e.getMessage().setHeader("Location", "http://chouette.internal/th-sm/generations/42");
            e.getMessage().setBody("{\"id\":42}");
        });
        replyToPolls(generation("OK", "10", "5", null));
        chouetteGetGeneration.expectedMessageCount(1);
        updateStatus.expectedMessageCount(3);

        Exchange response = restGenerateTemplate.request(restGenerateTemplate.getDefaultEndpoint().getEndpointUri() + "?throwExceptionOnFailure=false", e -> {
            e.getIn().setHeader(Exchange.HTTP_METHOD, "POST");
            e.getIn().setHeader("X-Client-Header", "leak");
        });

        chouetteGetGeneration.assertIsSatisfied();
        updateStatus.assertIsSatisfied();

        assertEquals(202, response.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE, Integer.class));
        assertNull(chouettePostGeneration.getReceivedExchanges().getFirst().getIn().getHeader("X-Client-Header"));
        assertNull(chouetteGetGeneration.getReceivedExchanges().getFirst().getIn().getHeader("X-Client-Header"));
        assertNull(chouetteGetGeneration.getReceivedExchanges().getFirst().getIn().getHeader("Location"));
        assertEquals(42L, chouetteGetGeneration.getReceivedExchanges().getFirst().getIn().getHeader(Constants.TH_SM_GENERATION_ID, Long.class));
    }

    private void adviseChouetteAndStatus() throws Exception {
        String thSmUrl = chouetteUrl + "/chouette_iev/admin/th-sm";
        AdviceWith.adviceWith(context, "update-status", a -> a.weaveByToUri("jms:queue:JobEventQueue").replace().to("mock:updateStatus"));
        AdviceWith.adviceWith(context, ROUTE_ID_CHOUETTE_TH_SM_START_GENERATION, a -> a.weaveByToUri(thSmUrl + "/datasets/${header." + Constants.CHOUETTE_REFERENTIAL + "}/generations?throwExceptionOnFailure=false").replace().to("mock:chouettePostGeneration"));
        AdviceWith.adviceWith(context, ROUTE_ID_CHOUETTE_TH_SM_POLL_GENERATION, a -> a.weaveByToUri(thSmUrl + "/generations/${header." + Constants.TH_SM_GENERATION_ID + "}?throwExceptionOnFailure=false").replace().to("mock:chouetteGetGeneration"));
        AdviceWith.adviceWith(context, ROUTE_ID_CHOUETTE_TH_SM_GENERATION_CRON, a -> a.weaveByToUri(thSmUrl + "/datasets?allowListOnly=true").replace().to("mock:chouetteGetDatasets"));
    }

    private void replyToPost(int status, String body) {
        chouettePostGeneration.whenAnyExchangeReceived(e -> {
            e.getMessage().setHeader(Exchange.HTTP_RESPONSE_CODE, status);
            e.getMessage().setBody(body);
        });
    }

    /**
     * Each reply is a json body (HTTP 200), an Integer HTTP error status, or an Exception thrown by the call.
     */
    private void replyToPolls(Object... replies) {
        AtomicInteger counter = new AtomicInteger();
        chouetteGetGeneration.whenAnyExchangeReceived(e -> {
            Object reply = replies[Math.min(counter.getAndIncrement(), replies.length - 1)];
            if (reply instanceof Exception ex) {
                throw ex;
            }
            if (reply instanceof Integer status) {
                e.getMessage().setHeader(Exchange.HTTP_RESPONSE_CODE, status);
                e.getMessage().setBody("{\"error\":\"down\"}");
            } else {
                e.getMessage().setHeader(Exchange.HTTP_RESPONSE_CODE, 200);
                e.getMessage().setBody(reply);
            }
        });
    }

    private static String generation(String status, String rowCount, String durationMs, String error) {
        return "{\"id\":42,\"dataset\":\"rut\",\"origin\":\"ISHTAR\",\"correlationId\":\"c\",\"username\":\"u\",\"status\":\"" + status + "\""
                + ",\"rowCount\":" + rowCount + ",\"durationMs\":" + durationMs + ",\"error\":" + (error == null ? "null" : "\"" + error + "\"")
                + ",\"started\":\"2026-12-14T04:00:00Z\",\"ended\":null}";
    }

    private List<JobEvent> events() {
        return updateStatus.getReceivedExchanges().stream().map(e -> JobEvent.fromString(e.getIn().getBody(String.class))).toList();
    }

    private Map<String, Object> ishtarHeaders() {
        Map<String, Object> headers = new HashMap<>();
        headers.put(Constants.CHOUETTE_REFERENTIAL, "rut");
        headers.put(Constants.TH_SM_ORIGIN, ChouetteThSmGenerationRouteBuilder.ORIGIN_ISHTAR);
        headers.put(Constants.USER, "admin");
        headers.put(Constants.CORRELATION_ID, "corr-1");
        return headers;
    }

    private Exchange restGenerate() {
        return restGenerateTemplate.request(restGenerateTemplate.getDefaultEndpoint().getEndpointUri() + "?throwExceptionOnFailure=false", e -> e.getIn().setHeader(Exchange.HTTP_METHOD, "POST"));
    }
}
