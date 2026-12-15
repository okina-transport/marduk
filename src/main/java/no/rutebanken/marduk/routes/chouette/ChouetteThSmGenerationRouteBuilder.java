package no.rutebanken.marduk.routes.chouette;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import no.rutebanken.marduk.Constants;
import no.rutebanken.marduk.routes.BaseRouteBuilder;
import no.rutebanken.marduk.routes.status.JobEvent;
import no.rutebanken.marduk.routes.status.JobEvent.State;
import no.rutebanken.marduk.routes.status.JobEvent.TimetableAction;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.LoggingLevel;
import org.apache.camel.Message;
import org.apache.camel.component.http.HttpMethods;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static no.rutebanken.marduk.Constants.CHOUETTE_REFERENTIAL;
import static no.rutebanken.marduk.Constants.CORRELATION_ID;
import static no.rutebanken.marduk.Constants.LOOP_COUNTER;
import static no.rutebanken.marduk.Constants.PROVIDER_ID;
import static no.rutebanken.marduk.Constants.TH_SM_GENERATION_ID;
import static no.rutebanken.marduk.Constants.TH_SM_LAST_POLL_ERROR;
import static no.rutebanken.marduk.Constants.TH_SM_ORIGIN;
import static no.rutebanken.marduk.Constants.USER;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.*;
import static org.apache.camel.support.builder.PredicateBuilder.and;

/**
 * Tracked TH SM (theoretical stop monitoring) csv generation in Chouette, triggered from Ishtar, the cron or a transfer.
 */
@Component
public class ChouetteThSmGenerationRouteBuilder extends BaseRouteBuilder {

    private static final Logger LOG = LoggerFactory.getLogger(ChouetteThSmGenerationRouteBuilder.class);

    public static final String ORIGIN_ISHTAR = "ISHTAR";
    public static final String ORIGIN_CRON = "CRON";
    public static final String ORIGIN_TRANSFER = "TRANSFER";

    // Exchange properties holding the Chouette answer to POST /generations, read by the REST route
    public static final String HTTP_STATUS = "thSmHttpStatus";
    public static final String HTTP_BODY = "thSmHttpBody";
    private static final String GENERATION_STATUS = "thSmGenerationStatus";
    private static final String GENERATION_METRICS = "thSmGenerationMetrics";
    private static final String GENERATION_ERROR = "thSmGenerationError";
    private static final String TRANSFER_CORRELATION_ID = "thSmTransferCorrelationId";
    // Size of the description column of the Nabu event table
    private static final int DESCRIPTION_MAX_LENGTH = 255;
    // Only these headers go to Chouette and into the poll messages: request and response HTTP headers are dropped
    private static final String[] GENERATION_HEADERS = {CORRELATION_ID, CHOUETTE_REFERENTIAL, PROVIDER_ID, USER, TH_SM_ORIGIN};
    private static final String[] POLL_HEADERS = {CORRELATION_ID, CHOUETTE_REFERENTIAL, PROVIDER_ID, USER, TH_SM_ORIGIN,
            TH_SM_GENERATION_ID, LOOP_COUNTER, TH_SM_LAST_POLL_ERROR};

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String ROW_COUNT = "rowCount";
    private static final String DURATION_MS = "durationMs";
    private static final String TH_SM_GENERATION_LOG = "TH SM generation ${header." + TH_SM_GENERATION_ID + "}";
    private static final String ERROR_ATTRIBUTE = "error";

    @Value("${chouette.generate-siri-from-th-csv.schedule:0+00+04+?+*+MON-FRI}")
    private String cronSchedule;

    @Value("${chouette.generate-siri-from-th-csv.enabled:false}")
    private boolean cronEnabled;

    @Value("${chouette.th-sm.on-transfer.enabled:false}")
    private boolean onTransferEnabled;

    @Value("${chouette.th-sm.poll.delay:3000}")
    private long pollDelay;

    @Value("${chouette.th-sm.poll.max-retries:600}")
    private int maxRetries;

    @Value("${chouette.url}")
    private String chouetteUrl;

    @Override
    public void configure() throws Exception {
        super.configure();

        String thSmUrl = chouetteUrl + "/chouette_iev/admin/th-sm";

        if (cronEnabled) {
            // Same quartz name as the former ChouetteGenerateThSmCsvRouteBuilder, to reuse the persisted trigger
            singletonFrom("quartz://marduk/chouetteGenerateTheoreticalSiriSmCsvQuartz?cron=" + cronSchedule + "&trigger.timeZone=" + Constants.TIME_ZONE)
                    .filter(e -> shouldQuartzRouteTrigger(e, cronSchedule))
                    .log(LoggingLevel.INFO, "Quartz triggers TH SM generation for allow-listed datasets")
                    .to(ROUTE_CHOUETTE_TH_SM_GENERATION_CRON)
                    .routeId(ROUTE_ID_CHOUETTE_TH_SM_GENERATION_QUARTZ);
        } else {
            LOG.info("TH SM generation cron is disabled");
        }

        from(ROUTE_CHOUETTE_TH_SM_GENERATION_CRON)
                .removeHeaders("Camel*")
                .setBody(constant((Object) null))
                .setHeader(Exchange.HTTP_METHOD, constant(HttpMethods.GET))
                .to(thSmUrl + "/datasets?allowListOnly=true")
                .process(e -> {
                    List<String> datasets = new ArrayList<>();
                    for (JsonNode dataset : MAPPER.readTree(e.getIn().getBody(String.class))) {
                        datasets.add(dataset.path("dataset").asText());
                    }
                    e.getIn().setBody(datasets);
                })
                .log(LoggingLevel.INFO, "TH SM generation for allow-listed datasets: ${body}")
                .split(body())
                    .setHeader(CHOUETTE_REFERENTIAL, body())
                    .setHeader(TH_SM_ORIGIN, constant(ORIGIN_CRON))
                    .setBody(constant((Object) null))
                    .doTry()
                        .to(ROUTE_CHOUETTE_TH_SM_GENERATE)
                    .doCatch(Exception.class)
                        .log(LoggingLevel.ERROR, correlation() + "TH SM generation could not be started: ${exception.message}")
                    .end()
                .end()
                .routeId(ROUTE_ID_CHOUETTE_TH_SM_GENERATION_CRON);

        // Called through a wireTap from the transfer, so that a generation failure does not fail the transfer
        from(ROUTE_CHOUETTE_TH_SM_GENERATION_ON_TRANSFER)
                .filter(e -> onTransferEnabled)
                .setProperty(TRANSFER_CORRELATION_ID, header(CORRELATION_ID))
                // The provider is resolved from the referential: PROVIDER_ID has already switched to the next provider level
                .removeHeaders("*", CHOUETTE_REFERENTIAL, USER)
                .process(e -> e.getIn().setHeader(CORRELATION_ID, UUID.randomUUID().toString()))
                .log(LoggingLevel.INFO, correlation() + "TH SM generation triggered by transfer ${exchangeProperty." + TRANSFER_CORRELATION_ID + "}")
                .setHeader(TH_SM_ORIGIN, constant(ORIGIN_TRANSFER))
                .setBody(constant((Object) null))
                .doTry()
                    .to(ROUTE_CHOUETTE_TH_SM_GENERATE)
                .doCatch(Exception.class)
                    .log(LoggingLevel.ERROR, correlation() + "TH SM generation after transfer could not be started: ${exception.message}")
                .end()
                .routeId(ROUTE_ID_CHOUETTE_TH_SM_GENERATION_ON_TRANSFER);

        // Headers: CHOUETTE_REFERENTIAL, TH_SM_ORIGIN, optional PROVIDER_ID, USER, CORRELATION_ID
        from(ROUTE_CHOUETTE_TH_SM_GENERATE)
                .process(e -> {
                    Message in = e.getIn();
                    if (in.getHeader(CORRELATION_ID) == null) {
                        in.setHeader(CORRELATION_ID, UUID.randomUUID().toString());
                    }
                    if (in.getHeader(PROVIDER_ID) == null) {
                        getProviderRepository().getByReferential(in.getHeader(CHOUETTE_REFERENTIAL, String.class))
                                .ifPresent(provider -> in.setHeader(PROVIDER_ID, provider.getId()));
                    }
                })
                .choice()
                    .when(header(PROVIDER_ID).isNull())
                        .log(LoggingLevel.WARN, correlation() + "No provider found for referential, TH SM generation skipped")
                    .otherwise()
                        .to(ROUTE_CHOUETTE_TH_SM_START_GENERATION)
                .end()
                .routeId(ROUTE_ID_CHOUETTE_TH_SM_GENERATE);

        from(ROUTE_CHOUETTE_TH_SM_START_GENERATION)
                .log(LoggingLevel.INFO, correlation() + "Starting TH SM generation (origin ${header." + TH_SM_ORIGIN + "})")
                // On transfer, a 404 (dataset not eligible), 409 (generation already running) or 503 (generation disabled in Chouette)
                // must not produce any event: PENDING is sent after the response
                .filter(header(TH_SM_ORIGIN).isNotEqualTo(ORIGIN_TRANSFER))
                    .process(e -> setJobEvent(e, State.PENDING, null, null))
                    .to(ROUTE_UPDATE_STATUS)
                .end()
                .process(e -> {
                    Map<String, Object> request = new LinkedHashMap<>();
                    request.put("origin", e.getIn().getHeader(TH_SM_ORIGIN, String.class));
                    request.put("correlationId", e.getIn().getHeader(CORRELATION_ID, String.class));
                    request.put("username", e.getIn().getHeader(USER, String.class));
                    e.getIn().setBody(MAPPER.writeValueAsString(request));
                })
                .removeHeaders("*", GENERATION_HEADERS)
                .setHeader(Exchange.HTTP_METHOD, constant(HttpMethods.POST))
                .setHeader(Exchange.CONTENT_TYPE, constant("application/json"))
                .doTry()
                    .toD(thSmUrl + "/datasets/${header." + CHOUETTE_REFERENTIAL + "}/generations?throwExceptionOnFailure=false")
                    .setProperty(HTTP_STATUS, header(Exchange.HTTP_RESPONSE_CODE))
                    .setProperty(HTTP_BODY, bodyAs(String.class))
                .doCatch(Exception.class)
                    // Chouette unreachable: handled as a rejection so that the job ends FAILED instead of staying PENDING
                    .log(LoggingLevel.ERROR, correlation() + "Chouette unreachable for TH SM generation: ${exception.message}")
                    .setProperty(HTTP_STATUS, constant(502))
                    .setProperty(HTTP_BODY, constant("{\"error\":\"Chouette unreachable\"}"))
                .end()
                .removeHeaders("*", GENERATION_HEADERS)
                .choice()
                    .when(and(header(TH_SM_ORIGIN).isEqualTo(ORIGIN_TRANSFER), exchangeProperty(HTTP_STATUS).isEqualTo(404)))
                        .log(LoggingLevel.INFO, correlation() + "Dataset not eligible for TH SM generation on transfer, ignored")
                    .when(and(header(TH_SM_ORIGIN).isEqualTo(ORIGIN_TRANSFER), exchangeProperty(HTTP_STATUS).isEqualTo(409)))
                        .log(LoggingLevel.INFO, correlation() + "A TH SM generation is already running for the dataset, generation on transfer ignored")
                    .when(and(header(TH_SM_ORIGIN).isEqualTo(ORIGIN_TRANSFER), exchangeProperty(HTTP_STATUS).isEqualTo(503)))
                        .log(LoggingLevel.INFO, correlation() + "TH SM generation disabled in Chouette, generation on transfer ignored")
                    .otherwise()
                        .to(ROUTE_CHOUETTE_TH_SM_PROCESS_GENERATION_RESPONSE)
                .end()
                .routeId(ROUTE_ID_CHOUETTE_TH_SM_START_GENERATION);

        from(ROUTE_CHOUETTE_TH_SM_PROCESS_GENERATION_RESPONSE)
                .filter(header(TH_SM_ORIGIN).isEqualTo(ORIGIN_TRANSFER))
                    .process(e -> setJobEvent(e, State.PENDING, null, null))
                    .to(ROUTE_UPDATE_STATUS)
                .end()
                .process(ChouetteThSmGenerationRouteBuilder::readGenerationId)
                .choice()
                    .when(simple("${exchangeProperty." + HTTP_STATUS + "} range '200..299'"))
                        .log(LoggingLevel.INFO, correlation() + TH_SM_GENERATION_LOG + " started in Chouette")
                        .process(e -> setJobEvent(e, State.STARTED, null, null))
                        .to(ROUTE_UPDATE_STATUS)
                        .setHeader(LOOP_COUNTER, constant(0))
                        .setBody(constant(""))
                        .setExchangePattern(ExchangePattern.InOnly)
                        .to(CHOUETTE_TH_SM_POLL_QUEUE + "?deliveryDelay=" + pollDelay)
                    .otherwise()
                        .log(LoggingLevel.WARN, correlation() + "TH SM generation rejected by Chouette (HTTP ${exchangeProperty." + HTTP_STATUS + "}): ${exchangeProperty." + HTTP_BODY + "}")
                        .process(e -> setJobEvent(e, State.FAILED, null, rejectionDescription(e)))
                        .to(ROUTE_UPDATE_STATUS)
                .end()
                .routeId(ROUTE_ID_CHOUETTE_TH_SM_PROCESS_GENERATION_RESPONSE);

        from(CHOUETTE_TH_SM_POLL_QUEUE + "?transacted=true")
                .transacted()
                .process(e -> e.getIn().setHeader(LOOP_COUNTER, e.getIn().getHeader(LOOP_COUNTER, 0, Integer.class) + 1))
                .removeHeaders("*", POLL_HEADERS)
                .setBody(constant((Object) null))
                .setHeader(Exchange.HTTP_METHOD, constant(HttpMethods.GET))
                // A failed poll (connection error, non-2xx, invalid body) counts as an attempt and is rescheduled, not rolled back
                .doTry()
                    .toD(thSmUrl + "/generations/${header." + TH_SM_GENERATION_ID + "}?throwExceptionOnFailure=false")
                    .process(e -> {
                        int code = e.getIn().getHeader(Exchange.HTTP_RESPONSE_CODE, 0, Integer.class);
                        if (code < 200 || code > 299) {
                            LOG.warn("TH SM generation poll: Chouette HTTP {}: {}", code, e.getIn().getBody(String.class));
                            throw new PollFailedException("Poll failed: Chouette HTTP " + code);
                        }
                        JsonNode generation = MAPPER.readTree(e.getIn().getBody(String.class));
                        e.setProperty(GENERATION_STATUS, generation.path("status").asText());
                        e.setProperty(GENERATION_METRICS, metrics(generation));
                        e.setProperty(GENERATION_ERROR, generation.path(ERROR_ATTRIBUTE).isTextual() ? generation.path(ERROR_ATTRIBUTE).asText() : null);
                    })
                    .removeHeader(TH_SM_LAST_POLL_ERROR)
                .doCatch(Exception.class)
                    .process(e -> {
                        Exception ex = e.getProperty(Exchange.EXCEPTION_CAUGHT, Exception.class);
                        // Description exposed in Nabu and Ishtar: no internal detail, the full error is logged
                        e.getIn().setHeader(TH_SM_LAST_POLL_ERROR, ex instanceof PollFailedException ? ex.getMessage() : "Poll failed: Chouette unreachable or invalid answer");
                    })
                    .log(LoggingLevel.WARN, correlation() + TH_SM_GENERATION_LOG + " poll ${header." + LOOP_COUNTER + "} failed: ${exception}")
                .end()
                .removeHeaders("*", POLL_HEADERS)
                .choice()
                    .when(exchangeProperty(GENERATION_STATUS).isEqualTo("OK"))
                        .log(LoggingLevel.INFO, correlation() + TH_SM_GENERATION_LOG + " ended OK: ${exchangeProperty." + GENERATION_METRICS + "}")
                        .process(e -> setJobEvent(e, State.OK, e.getProperty(GENERATION_METRICS, String.class), null))
                        .to(ROUTE_UPDATE_STATUS)
                    .when(exchangeProperty(GENERATION_STATUS).isEqualTo("FAILED"))
                        .log(LoggingLevel.WARN, correlation() + TH_SM_GENERATION_LOG + " FAILED: ${exchangeProperty." + GENERATION_ERROR + "}")
                        .process(e -> setJobEvent(e, State.FAILED, e.getProperty(GENERATION_METRICS, String.class), e.getProperty(GENERATION_ERROR, String.class)))
                        .to(ROUTE_UPDATE_STATUS)
                    .when(e -> e.getIn().getHeader(LOOP_COUNTER, Integer.class) > maxRetries)
                        .log(LoggingLevel.WARN, correlation() + TH_SM_GENERATION_LOG + " timed out after ${header." + LOOP_COUNTER + "} polls")
                        .process(e -> setJobEvent(e, State.TIMEOUT, null, e.getIn().getHeader(TH_SM_LAST_POLL_ERROR, String.class)))
                        .to(ROUTE_UPDATE_STATUS)
                    .otherwise()
                        .to(ROUTE_CHOUETTE_TH_SM_RESCHEDULE_POLL)
                .end()
                .routeId(ROUTE_ID_CHOUETTE_TH_SM_POLL_GENERATION);

        from(ROUTE_CHOUETTE_TH_SM_RESCHEDULE_POLL)
                // Remove or ActiveMQ will think message is overdue and resend immediately
                .removeHeader("scheduledJobId")
                // Remove the Artemis scheduled delivery time of the consumed message, so that it is not copied to the new message
                .removeHeader("_AMQ_SCHED_DELIVERY")
                .setBody(constant(""))
                .to(CHOUETTE_TH_SM_POLL_QUEUE + "?deliveryDelay=" + pollDelay)
                .routeId(ROUTE_ID_CHOUETTE_TH_SM_RESCHEDULE_POLL);
    }

    private void setJobEvent(Exchange e, State state, String metrics, String description) {
        Message in = e.getIn();
        JobEvent jobEvent = JobEvent.builder()
                .timetableAction(TimetableAction.TH_SM_GENERATION)
                .state(state)
                .providerId(in.getHeader(PROVIDER_ID, Long.class))
                .correlationId(in.getHeader(CORRELATION_ID, String.class))
                .referential(in.getHeader(CHOUETTE_REFERENTIAL, String.class))
                .username(in.getHeader(USER, String.class))
                .jobId(in.getHeader(TH_SM_GENERATION_ID, Long.class))
                .triggerOrigin(in.getHeader(TH_SM_ORIGIN, String.class))
                .metrics(metrics)
                .description(StringUtils.abbreviate(description, DESCRIPTION_MAX_LENGTH))
                .build();
        in.setBody(jobEvent.toString());
    }

    // A 2xx answer without a numeric id cannot be polled: handled as a rejection so that the job ends FAILED
    private static void readGenerationId(Exchange e) {
        int status = e.getProperty(HTTP_STATUS, 0, Integer.class);
        if (status < 200 || status > 299) {
            return;
        }
        JsonNode id = null;
        try {
            JsonNode body = MAPPER.readTree(e.getProperty(HTTP_BODY, String.class));
            id = body == null ? null : body.path("id");
        } catch (Exception ex) {
            // body is not json
        }
        if (id != null && id.isIntegralNumber()) {
            e.getIn().setHeader(TH_SM_GENERATION_ID, id.asLong());
        } else {
            LOG.warn("TH SM generation accepted by Chouette without generation id: {}", e.getProperty(HTTP_BODY, String.class));
            e.setProperty(HTTP_STATUS, 502);
            e.setProperty(HTTP_BODY, "{\"error\":\"Chouette answer without generation id\"}");
        }
    }

    private static String metrics(JsonNode generation) {
        ObjectNode metrics = MAPPER.createObjectNode();
        if (generation.path(ROW_COUNT).isNumber()) {
            metrics.put(ROW_COUNT, generation.path(ROW_COUNT).asLong());
        }
        if (generation.path(DURATION_MS).isNumber()) {
            metrics.put(DURATION_MS, generation.path(DURATION_MS).asLong());
        }
        return metrics.isEmpty() ? null : metrics.toString();
    }

    public static String rejectionDescription(Exchange e) {
        String error = rejectionError(e);
        return "Chouette HTTP " + e.getProperty(HTTP_STATUS) + (StringUtils.isBlank(error) ? "" : ": " + error);
    }

    /**
     * Error message of a Chouette rejection of POST /generations: the "error" field of the json body, else the raw body.
     */
    public static String rejectionError(Exchange e) {
        String body = e.getProperty(HTTP_BODY, String.class);
        try {
            JsonNode node = MAPPER.readTree(body);
            if (node != null && node.path(ERROR_ATTRIBUTE).isTextual()) {
                return node.path(ERROR_ATTRIBUTE).asText();
            }
        } catch (Exception ex) {
            // body is not json
        }
        // No usable error field: the description keeps only the HTTP status, the raw body is logged by the route
        return null;
    }

    private static class PollFailedException extends IllegalStateException {
        PollFailedException(String message) {
            super(message);
        }
    }
}
