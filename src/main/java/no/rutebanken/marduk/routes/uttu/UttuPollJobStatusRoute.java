package no.rutebanken.marduk.routes.uttu;

import com.fasterxml.jackson.databind.ObjectMapper;
import no.rutebanken.marduk.routes.chouette.AbstractChouetteRouteBuilder;
import no.rutebanken.marduk.routes.uttu.json.UttuJobStatus;
import org.apache.camel.Exchange;
import org.apache.camel.LoggingLevel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import static no.rutebanken.marduk.Constants.*;
import static no.rutebanken.marduk.utils.constants.MessageConstants.UTTU_UNREACHABLE;
import static org.apache.camel.support.builder.PredicateBuilder.or;

@Component
public class UttuPollJobStatusRoute extends AbstractChouetteRouteBuilder {

    @Value("${chouette.max.retries:3000}")
    private int maxRetries;

    @Value("${chouette.retry.delay:15000}")
    private long retryDelay;

    @Value("${uttu.url}")
    private String uttuUrl;

    @Value("${uttu.unreachable.max.retries:10}")
    private int maxUnreachableRetries;

    @Value("${uttu.job.not.found.max.retries:75}")
    private int maxNotFoundRetries;

    private static final String UNREACHABLE = "UNREACHABLE";
    private static final String NOT_FOUND_COUNTER = "uttuNotFoundCounter";
    private static final String NOT_STARTED_MESSAGE = "L'import GTFS Flex n'a pas été démarré par le service d'import GTFS Flex (Uttu)";
    private static final String TIMEOUT_MESSAGE = "Délai dépassé pour l'import GTFS Flex";
    private static final int HTTP_TIMEOUT_MILLIS = 30000;

    @Override
    public void configure() throws Exception {
        super.configure();

        from("jms:queue:UttuPollStatusQueue?transacted=true")
                .transacted()
                .validate(header(CORRELATION_ID).isNotNull())
                .validate(header(JOB_STATUS_ROUTING_DESTINATION).isNotNull())
                .validate(header(JOB_STATUS_JOB_TYPE).isNotNull())
                .to("direct:uttuCheckJobStatus")
                .routeId("uttu-validate-job-status-parameters");

        from("direct:uttuCheckJobStatus")
                .process(e -> e.getIn().setHeader("loopCounter", (Integer) e.getIn().getHeader("loopCounter", 0) + 1))
                .process(this::checkUttuJobStatus)
                .choice()
                    .when(or(simple("${exchangeProperty.uttuJobStatus} == 'OK'"), simple("${exchangeProperty.uttuJobStatus} == 'FAILED'")))
                        .setHeader(UTTU_IMPORT_STATUS, simple("${exchangeProperty.uttuJobStatus}"))
                        .toD("${header." + JOB_STATUS_ROUTING_DESTINATION + "}")
                    .when(simple("${exchangeProperty.uttuJobStatus} == '" + UNREACHABLE + "' && ${header." + UTTU_UNREACHABLE_COUNTER + "} > " + maxUnreachableRetries))
                        .log(LoggingLevel.ERROR, correlation() + "Uttu unreachable: the GTFS-Flex import is failed")
                        .setHeader(UTTU_IMPORT_STATUS, constant("FAILED"))
                        .setHeader(UTTU_IMPORT_ERROR, constant(UTTU_UNREACHABLE))
                        .toD("${header." + JOB_STATUS_ROUTING_DESTINATION + "}")
                    .when(simple("${exchangeProperty.uttuJobStatus} == 'PENDING' && ${header." + NOT_FOUND_COUNTER + "} > " + maxNotFoundRetries))
                        .log(LoggingLevel.ERROR, correlation() + "Uttu did not start the GTFS-Flex import job: the GTFS-Flex import is failed")
                        .setHeader(UTTU_IMPORT_STATUS, constant("FAILED"))
                        .setHeader(UTTU_IMPORT_ERROR, constant(NOT_STARTED_MESSAGE))
                        .toD("${header." + JOB_STATUS_ROUTING_DESTINATION + "}")
                    .when(simple("${header.loopCounter} > " + maxRetries))
                        .log(LoggingLevel.WARN, correlation() + "Uttu GTFS-Flex import job timed out. Stopping.")
                        .setHeader(UTTU_IMPORT_STATUS, constant("FAILED"))
                        .setHeader(UTTU_IMPORT_ERROR, constant(TIMEOUT_MESSAGE))
                        .toD("${header." + JOB_STATUS_ROUTING_DESTINATION + "}")
                    .otherwise()
                        .to("direct:uttuRescheduleJob")
                .end()
                .routeId("uttu-get-job-status");

        from("direct:uttuRescheduleJob")
                .removeHeader("scheduledJobId")
                .setBody(constant(""))
                .delay(retryDelay)
                .to("jms:queue:UttuPollStatusQueue")
                .routeId("uttu-reschedule-job");
    }

    private void checkUttuJobStatus(Exchange e) {
        String correlationId = e.getIn().getHeader(CORRELATION_ID, String.class);
        try {
            URL url = new URL(uttuUrl + "/job/correlation/" + correlationId);
            HttpURLConnection con = (HttpURLConnection) url.openConnection();
            con.setRequestMethod("GET");
            con.setRequestProperty("Accept", "application/json");
            con.setConnectTimeout(HTTP_TIMEOUT_MILLIS);
            con.setReadTimeout(HTTP_TIMEOUT_MILLIS);
            int responseCode = con.getResponseCode();
            if (responseCode == 404) {
                e.getIn().setHeader(UTTU_UNREACHABLE_COUNTER, 0);
                e.getIn().setHeader(NOT_FOUND_COUNTER, e.getIn().getHeader(NOT_FOUND_COUNTER, 0, Integer.class) + 1);
                e.setProperty("uttuJobStatus", "PENDING");
            } else if (responseCode >= 200 && responseCode < 300) {
                String body;
                try (InputStream is = con.getInputStream()) {
                    body = new String(is.readAllBytes(), StandardCharsets.UTF_8);
                }
                UttuJobStatus status = new ObjectMapper().readValue(body, UttuJobStatus.class);
                if (status.getId() != null) {
                    e.getIn().setHeader(JOB_ID, status.getId());
                }
                e.getIn().setHeader(UTTU_UNREACHABLE_COUNTER, 0);
                e.getIn().setHeader(NOT_FOUND_COUNTER, 0);
                e.setProperty("uttuJobStatus", status.getStatus());
            } else {
                throw new IOException("Unexpected HTTP status " + responseCode + " from Uttu (" + url + ")");
            }
        } catch (IOException ex) {
            log.warn("Error getting the Uttu job of correlation id {}: {}", correlationId, ex.getMessage());
            e.getIn().setHeader(UTTU_UNREACHABLE_COUNTER, e.getIn().getHeader(UTTU_UNREACHABLE_COUNTER, 0, Integer.class) + 1);
            e.setProperty("uttuJobStatus", UNREACHABLE);
        }
    }
}
