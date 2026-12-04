/*
 * Licensed under the EUPL, Version 1.2 or – as soon they will be approved by
 * the European Commission - subsequent versions of the EUPL (the "Licence");
 * You may not use this work except in compliance with the Licence.
 * You may obtain a copy of the Licence at:
 *
 *   https://joinup.ec.europa.eu/software/page/eupl
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the Licence is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the Licence for the specific language governing permissions and
 * limitations under the Licence.
 *
 */

package no.rutebanken.marduk.routes.chouette;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import no.rutebanken.marduk.Constants;
import no.rutebanken.marduk.routes.chouette.json.ActionReportWrapper;
import no.rutebanken.marduk.routes.chouette.json.Job;
import no.rutebanken.marduk.routes.chouette.json.JobResponse;
import no.rutebanken.marduk.routes.chouette.json.JobResponseWithLinks;
import no.rutebanken.marduk.routes.chouette.mapping.ProviderAndJobsMapper;
import no.rutebanken.marduk.routes.status.JobEvent;
import no.rutebanken.marduk.routes.status.JobEvent.State;
import no.rutebanken.marduk.routes.status.JobEvent.TimetableAction;
import no.rutebanken.marduk.security.TokenService;
import no.rutebanken.marduk.utils.PollJobStatusRoute;
import org.apache.camel.Exchange;
import org.apache.camel.LoggingLevel;
import org.apache.camel.component.http.HttpMethods;
import org.apache.camel.model.dataformat.JsonLibrary;
import org.apache.commons.lang3.StringUtils;
import org.apache.http.client.utils.URIBuilder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.*;
import java.util.stream.Collectors;

import static no.rutebanken.marduk.Constants.*;
import static no.rutebanken.marduk.routes.chouette.json.Status.*;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_UPDATE_STATUS;
import static org.apache.camel.support.builder.PredicateBuilder.*;

@Component
public class ChouettePollJobStatusRoute extends AbstractChouetteRouteBuilder {

    private static final String LOG_NAME = ChouettePollJobStatusRoute.class.getName();
    // JMS property carried by the poll message: time (ms) at which the next poll was scheduled
    private static final String POLL_SCHEDULED_AT = "pollScheduledAt";
    private static final String POLL_ACTUAL_DELAY = "pollActualDelay";
    private static final String POLL_SEND_DURATION = "pollSendDuration";

    @Value("${chouette.max.retries:3000}")
    private int maxRetries;

    @Value("${chouette.retry.delay:15000}")
    private long retryDelay;

    @Value("${chouette.url}")
    private String chouetteUrl;

    @Value("${lug.url}")
    private String lugUrl;

    private int maxConsumers = 5;

    @Autowired
    ExportToConsumersProcessor exportToConsumersProcessor;

    @Autowired
    UpdateExportTemplateProcessor updateExportTemplateProcessor;

    @Autowired
    CreateMail createMail;

    @Autowired
    PollJobStatusRoute pollJobStatusRoute;

    @Autowired
    TokenService tokenService;

    /**
     * This routebuilder polls a job until it is terminated. It expects a few headers set on the message it receives:
     * Constants.CHOUETTE_JOB_STATUS_URL - the url to poll
     * Constants.CHOUETTE_JOB_STATUS_ROUTING_DESTINATION - a routing slip which defines where to send poll result
     * .. and a few more related to status updates
     */

    @SuppressWarnings("unchecked")
    @Override
    public void configure() throws Exception {
        super.configure();

        from("direct:chouetteGetJobsForProvider")
                .log(LoggingLevel.DEBUG, correlation() + "Fetching jobs for provider id '${header." + PROVIDER_ID + "}'")
                .process(e -> e.getIn().setHeader(CHOUETTE_REFERENTIAL, getProviderRepository().getProvider(e.getIn().getHeader(PROVIDER_ID, Long.class)).chouetteInfo.referential))
                .setProperty("chouette_url", simple(chouetteUrl + "/chouette_iev/referentials/${header." + CHOUETTE_REFERENTIAL + "}/jobs"))
                .to("direct:chouetteGetJobs")
                .routeId("chouette-list-jobs-for-provider");

        from("direct:chouetteGetJobs")
                .removeHeaders("Camel*")
                .setBody(constant(""))
                .setHeader(Exchange.HTTP_METHOD, constant(org.apache.camel.component.http.HttpMethods.GET))
                .process(e -> {
                    String url = (String) e.getProperty("chouette_url");

                    // Convert camel dynamic endpoint format (http4:xxxx) to url (http://xxx) before manipulating url. Needed as interception
                    // does not seem to work with // in target anymore (as of camel 2.22.0)
                    boolean dynamicEndpointNotation=!url.contains("://");
                    if (dynamicEndpointNotation) {
                        url = url.replaceFirst(":", "://");
                    }
                    URIBuilder b = new URIBuilder(url);
                    if (e.getIn().getHeader("action") != null) {
                        b.addParameter("action", (String) e.getIn().getHeader("action"));
                    }
                    if (e.getIn().getHeader("status") != null) {

                        Object status = e.getIn().getHeader("status");
                        if (status instanceof List) {
                            for (String s : (List<String>) status) {
                                b.addParameter("status", s);
                            }
                        } else {
                            b.addParameter("status", (String) status);
                        }
                    }
                        b.addParameter("addActionParameters", Boolean.FALSE.toString());
                    String newUri = b.toString();
                    e.setProperty("chouette_url", newUri);
                })
                .toD("${exchangeProperty.chouette_url}")
                .unmarshal().json(JsonLibrary.Jackson, JobResponse[].class)
                .routeId("chouette-list-jobs");


        from("direct:chouetteCancelJob")
                .process(e -> e.getIn().setHeader(CHOUETTE_REFERENTIAL, getProviderRepository().getProvider(e.getIn().getHeader(PROVIDER_ID, Long.class)).chouetteInfo.referential))
                .removeHeaders("Camel*")
                .setBody(constant((Object) null))
                .setHeader(Exchange.HTTP_METHOD, constant(org.apache.camel.component.http.HttpMethods.DELETE))
                .setProperty("chouette_url", simple(chouetteUrl + "/chouette_iev/referentials/${header." + CHOUETTE_REFERENTIAL + "}/scheduled_jobs/${header." + Constants.JOB_ID + "}"))
                .toD("${exchangeProperty.chouette_url}")
                .setBody(constant((Object) null))
                .routeId("chouette-cancel-job");

        from("direct:chouetteCancelAllJobsForProvider")
                .process(e -> e.getIn().setHeader("status", Arrays.asList("STARTED", "SCHEDULED")))
                .to("direct:chouetteGetJobsForProvider")
                .sort(body(), new JobResponseDescendingSorter())
                .removeHeaders("Camel*")
                .split().body().parallelProcessing().executorService(allProvidersExecutorService)
                .setHeader(Constants.JOB_ID, simple("${body.id}"))
                .setBody(constant((Object) null))
                .to("direct:chouetteCancelJob")
                .routeId("chouette-cancel-all-jobs-for-provider");

        from("direct:chouetteCancelAllJobsForAllProviders")
                .process(e -> e.getIn().setBody(getProviderRepository().getProviders()))
                .split().body().parallelProcessing().executorService(allProvidersExecutorService)
                .setHeader(Constants.PROVIDER_ID, simple("${body.id}"))
                .setBody(constant((Object) null))
                .removeHeaders("Camel*")
                .to("direct:chouetteCancelAllJobsForProvider")
                .routeId("chouette-cancel-all-jobs-for-all-providers");

        from("direct:chouetteGetJobsAll")
                .log(LoggingLevel.DEBUG, correlation() + "Fetching jobs for all providers}'")
                .setProperty("chouette_url", simple(chouetteUrl + "/chouette_iev/referentials/jobs"))
                .to("direct:chouetteGetJobs")
                .process(e -> {
                    JobResponse[] jobs = e.getIn().getBody(JobResponse[].class);
                    e.getIn().setBody(new ProviderAndJobsMapper().mapJobResponsesToProviderAndJobs(jobs, getProviderRepository().getProviders()));
                })
                .end()
                .routeId("chouette-get-jobs-all");



        from("direct:terminateChouettePostProcess")
                .process(e -> {
                    Object netexGlobalRaw = e.getIn().getHeader(NETEX_EXPORT_GLOBAL);
                    Object simulationExpRaw = e.getIn().getHeader(IS_SIMULATION_EXPORT);

                    e.getIn().setHeader(NETEX_EXPORT_GLOBAL, pollJobStatusRoute.convertToBoolean(netexGlobalRaw));
                    e.getIn().setHeader(IS_SIMULATION_EXPORT, pollJobStatusRoute.convertToBoolean(simulationExpRaw));
                })
                .process(exportToConsumersProcessor)
                .process(updateExportTemplateProcessor)
                .process(e -> JobEvent.providerJobBuilder(e).timetableAction(TimetableAction.valueOf((String) e.getIn().getHeader(Constants.JOB_STATUS_JOB_TYPE))).state(State.OK).build())
                .to(ROUTE_UPDATE_STATUS)
                .routeId("terminate-chouette-post-process");

        from("jms:queue:ChouettePollStatusQueue?transacted=true&maxConcurrentConsumers=" + maxConsumers)
                .transacted()
                .validate(header(Constants.CORRELATION_ID).isNotNull())
                .validate(header(Constants.JOB_STATUS_ROUTING_DESTINATION).isNotNull())
                .validate(header(Constants.JOB_STATUS_URL).isNotNull())
                .validate(header(Constants.JOB_STATUS_JOB_TYPE).isNotNull())
                .process(e -> {
                    Long scheduledAt = e.getIn().getHeader(POLL_SCHEDULED_AT, Long.class);
                    e.setProperty(POLL_ACTUAL_DELAY, scheduledAt == null ? "n/a (first poll)" : (System.currentTimeMillis() - scheduledAt) + " ms");
                })
                .log(LoggingLevel.DEBUG, LOG_NAME, correlation() + "Poll message received for job ${header." + JOB_ID + "} (loop ${header.loopCounter}) on thread ${threadName}: delay since scheduling = ${exchangeProperty." + POLL_ACTUAL_DELAY + "} (configured delay " + retryDelay + " ms)")
                .to("direct:checkJobStatus")
                .routeId("chouette-validate-job-status-parameters");

        from("direct:checkJobStatus")
                .process(e -> {
                    e.getIn().setHeader("loopCounter", (Integer) e.getIn().getHeader("loopCounter", 0) + 1);
                })
                .setProperty(CHOUETTE_REFERENTIAL, header(CHOUETTE_REFERENTIAL))
                .setProperty("url", header(JOB_STATUS_URL))
                .removeHeaders("Camel*")
                .setBody(constant(""))
                .setHeader(Exchange.HTTP_METHOD, constant(HttpMethods.GET))
                .process(e -> {
                    URL url = new URL(e.getProperty("url").toString().replace("http4", "http"));
                    HttpURLConnection con = (HttpURLConnection) url.openConnection();
                    con.setRequestProperty("Authorization","Bearer " + tokenService.getToken());
                    String response = getResponseAsString(con);
                    e.getIn().setBody(response);
                })
                .choice()
                    .when(simple("${header.TIAMAT_STOP_PLACES_EXPORT} != null || ${header.TIAMAT_POINTS_OF_INTEREST_EXPORT} != null || ${header.TIAMAT_PARKINGS_EXPORT} != null"))
                        .process(e -> {

                            final boolean isPOI = e.getIn().getHeader(TIAMAT_POINTS_OF_INTEREST_EXPORT) != null;
                            final boolean isParkings = e.getIn().getHeader(TIAMAT_PARKINGS_EXPORT) != null;

                            String skipJobReportsJobId;

                            if (isPOI) {
                                skipJobReportsJobId = e.getIn().getHeader(TIAMAT_POINTS_OF_INTEREST_EXPORT).toString();
                            } else if (isParkings) {
                                skipJobReportsJobId = e.getIn().getHeader(TIAMAT_PARKINGS_EXPORT).toString();
                            } else {
                                skipJobReportsJobId = e.getIn().getHeader(TIAMAT_STOP_PLACES_EXPORT).toString();
                            }

                            String exportJobId = e.getIn().getHeader(JOB_ID) != null ? e.getIn().getHeader(JOB_ID).toString() : null;
                            if (skipJobReportsJobId.equals(exportJobId)) {
                                if (isPOI) {
                                    log.info("TIAMAT_POINTS_OF_INTEREST_EXPORT matching job ids : {}", skipJobReportsJobId);
                                } else if (isParkings) {
                                    log.info("TIAMAT_PARKINGS_EXPORT matching job ids : {}", skipJobReportsJobId);
                                } else {
                                    log.info("TIAMAT_STOP_PLACES_EXPORT matching job ids : {}", skipJobReportsJobId);
                                }
                                boolean isExportDone = false;
                                if(TimetableAction.EXPORT.name().equals(e.getIn().getHeader(JOB_STATUS_JOB_TYPE))) {
                                    Job job = e.getIn().getBody(Job.class);
                                    e.getProperties().put("STATUS", job.getStatus().name());
                                    e.getIn().setBody(job);
                                    Set<String> operators = job.getOperators() == null ? Collections.EMPTY_SET : job.getOperators().stream()
                                            .filter(StringUtils::isNotEmpty)
                                            .collect(Collectors.toSet());
                                    e.getIn().setHeader(JOB_OPERATORS,operators);
                                    isExportDone = job.getStatus().isDone();
                                    pollJobStatusRoute.countEvent(isPOI, isParkings, job, operators);
                                } else if(TimetableAction.EXPORT_NETEX.name().equals(e.getIn().getHeader(JOB_STATUS_JOB_TYPE))) {
                                    String json = e.getIn().getBody(String.class);
                                    JobResponse jobResponse = new ObjectMapper().readValue(json, JobResponse.class);
                                    isExportDone = jobResponse.getStatus().isDone();
                                    if(TERMINATED == jobResponse.getStatus()) {
                                        e.getProperties().put("STATUS", "FINISHED");
                                        e.getIn().setHeader("action_report_result", "OK");
                                        e.getIn().setBody(json);
                                    }
                                    else {
                                        e.getProperties().put("STATUS", jobResponse.getStatus().name());
                                    }
                                }



                                // remove header to ensure we don't fall into a "reschedulejob infinite loop" on aborted/failed jobs
                                if (isExportDone) {
                                    e.getIn().removeHeader(TIAMAT_STOP_PLACES_EXPORT);
                                    e.getIn().removeHeader(TIAMAT_POINTS_OF_INTEREST_EXPORT);
                                    e.getIn().removeHeader(TIAMAT_PARKINGS_EXPORT);
                                }
                            } else {
                                log.warn("ERROR : a non tiamat job should not trigger this camel process. Non matching job ids => " + skipJobReportsJobId + " vs " + exportJobId + " XXXXXXXXXX SHOULD NOT HAPPEN !!");
                                e.getIn().removeHeader(TIAMAT_STOP_PLACES_EXPORT);
                                e.getIn().removeHeader(TIAMAT_POINTS_OF_INTEREST_EXPORT);
                                e.getIn().removeHeader(TIAMAT_PARKINGS_EXPORT);
                            }
                        })
                        .choice()
                            .when(simple("${exchangeProperty.STATUS} == 'FINISHED'"))
                                .toD("${header." + JOB_STATUS_ROUTING_DESTINATION + "}")
                            .endChoice()
                            .otherwise()
                                .to("direct:rescheduleJob")
                            .end()
                        .endChoice()
                        .stop()
                    .endChoice()
                    .otherwise()
                        .unmarshal().json(JsonLibrary.Jackson, JobResponseWithLinks.class)
                        .choice()
                            .when(
                                    and(
                                            simple("${body.status} == ${type:no.rutebanken.marduk.routes.chouette.json.Status.TERMINATED}"),
                                            isEqualTo(simple("${body.action}"), simple("importer")),
                                            isEqualTo(simple("${body.type}"), simple("gtfs")))
                            ).to("direct:archiveGtfsData")
                        .endChoice()
                    .end()
                .setProperty("current_status", simple("${body.status}"))
                .choice()
                    .when(and(simple("${body.status} == ${type:no.rutebanken.marduk.routes.chouette.json.Status.TERMINATED}"),  simple("${header." + POST_PROCESS + "} != null")))
                        .to("direct:sendToLUG")
                    .endChoice()
                    .when(or(simple("${body.status} != ${type:no.rutebanken.marduk.routes.chouette.json.Status.SCHEDULED} && ${body.status} != ${type:no.rutebanken.marduk.routes.chouette.json.Status.STARTED} && ${body.status} != ${type:no.rutebanken.marduk.routes.chouette.json.Status.RESCHEDULED}"),
                            simple("${header.loopCounter} > " + maxRetries)))
                        .to("direct:jobStatusDone")
                    .endChoice()
                .otherwise()
                     // Update status
                    .to("direct:rescheduleJob")
                .end()
                .routeId("chouette-get-job-status");


        from("direct:rescheduleJob")
                .choice()
                .when(simple("${exchangeProperty.current_status} == '" + STARTED + "' && ${header.loopCounter} == 1"))
                .process(e -> JobEvent.providerJobBuilder(e).timetableAction(TimetableAction.valueOf((String) e.getIn().getHeader(Constants.JOB_STATUS_JOB_TYPE))).state(State.STARTED).jobId(e.getIn().getHeader(Constants.JOB_ID, Long.class)).build())
                .to(ROUTE_UPDATE_STATUS)
                .end()
                // Remove or ActiveMQ will think message is overdue and resend immediately
                .removeHeader("scheduledJobId")
                // Remove the Artemis scheduled delivery time of the consumed message, so that it is not copied to the new message
                .removeHeader("_AMQ_SCHED_DELIVERY")
                .setBody(constant(""))
                .process(e -> e.getIn().setHeader(POLL_SCHEDULED_AT, System.currentTimeMillis()))
                .log(LoggingLevel.DEBUG, LOG_NAME, correlation() + "Scheduling next poll for job ${header." + JOB_ID + "} (loop ${header.loopCounter}) with a broker delivery delay of " + retryDelay + " ms, on thread ${threadName}")
                // Delivery delay handled by the Artemis broker (JMS 2.0), so that no Marduk thread is blocked while waiting
                .to("jms:queue:ChouettePollStatusQueue?deliveryDelay=" + retryDelay)
                .process(e -> e.setProperty(POLL_SEND_DURATION, System.currentTimeMillis() - e.getIn().getHeader(POLL_SCHEDULED_AT, Long.class)))
                .log(LoggingLevel.DEBUG, LOG_NAME, correlation() + "Next poll for job ${header." + JOB_ID + "} handed to the broker in ${exchangeProperty." + POLL_SEND_DURATION + "} ms, thread ${threadName} released")
                .routeId("chouette-reschedule-job");


        from("direct:sendToLUG")
                .log(LoggingLevel.INFO, correlation() + "Process completed. Sending job to LUG")
                .setBody().constant(null)
                .removeHeaders("CamelHttp*")
                .removeHeaders("Authorization*")
                .removeHeaders("Camel*")
                .doTry()
                    .toD(lugUrl + "/api/mobi-iti/post-process")
                .doCatch(Exception.class)
                    .log(LoggingLevel.ERROR, correlation() + "Unable to send job to LUG : ${exception.message}")
                    .setHeader(POST_PROCESS_EXPORT_TYPE, header(FILE_TYPE))
                    .to("direct:lugUnavailable")
                .end()
                .routeId("send-to-LUG");

        from("direct:jobStatusDone")
                .log(LoggingLevel.DEBUG, correlation() + "Exited retry loop with status ${header.current_status}")
                .to("log:" + getClass().getName() + "?level=DEBUG&showAll=true&multiline=true")
                .choice()
                    .when(simple("${header.current_status} == '" + SCHEDULED + "' || ${header.current_status} == '" + STARTED + "' || ${header.current_status} == '" + RESCHEDULED + "'"))
                        .log(LoggingLevel.WARN, correlation() + "Job timed out with state ${header.current_status}. Config should probably be tweaked. Stopping route.")
                        .process(e -> JobEvent.providerJobBuilder(e).timetableAction(TimetableAction.valueOf((String) e.getIn().getHeader(JOB_STATUS_JOB_TYPE))).state(State.TIMEOUT).build())
                        .to(ROUTE_UPDATE_STATUS)
                        .stop()
                    .when(simple("${header.current_status} == '" + ABORTED + "'"))
                        .log(LoggingLevel.WARN, correlation() + "Job ended in state FAILED. Stopping route.")
                        .process(e -> {
                            JobEvent.providerJobBuilder(e).timetableAction(TimetableAction.valueOf((String) e.getIn().getHeader(JOB_STATUS_JOB_TYPE))).state(State.FAILED).build();
                            if (e.getIn().getHeader(WORKLOW, String.class) != null) {
                                createMail.createMail(e, null, null, false);
                            }
                        })
                        .to(ROUTE_UPDATE_STATUS)
                        .stop()
                    .when(simple("${header.current_status} == '" + CANCELED + "'"))
                        .log(LoggingLevel.WARN, correlation() + "Job ended in state CANCELLED. Stopping route.")
                        .process(e -> JobEvent.providerJobBuilder(e).timetableAction(TimetableAction.valueOf((String) e.getIn().getHeader(JOB_STATUS_JOB_TYPE))).state(State.CANCELLED).build())
                        .to(ROUTE_UPDATE_STATUS)
                        .stop()
                .end()
                .process(e -> {
                    JobResponseWithLinks response = e.getIn().getBody(JobResponseWithLinks.class);
                    Optional<String> actionReportUrlOptional = response.links.stream().filter(li -> "action_report".equals(li.rel)).findFirst().map(li -> li.href);
                    e.getIn().setHeader("action_report_url", actionReportUrlOptional.orElseThrow(() -> new IllegalArgumentException("No URL found for action report.")));
                    Optional<String> validationReportUrlOptional = response.links.stream().filter(li -> "validation_report".equals(li.rel)).findFirst().map(li -> li.href);
                    e.getIn().setHeader("validation_report_url", validationReportUrlOptional.orElse(null));
                    Optional<String> dataUrlOptional = response.links.stream().filter(li -> "data".equals(li.rel)).findFirst().map(li -> li.href);
                    e.getIn().setHeader("data_url", dataUrlOptional.orElse(null));
                })
                // Fetch and parse action report
                .to("log:" + getClass().getName() + "?level=DEBUG&showAll=true&multiline=true")
                .log(LoggingLevel.DEBUG, getClass().getName(), "Calling action report url ${header.action_report_url}")
                .removeHeaders("Camel*")
                .setBody(simple(""))
                .setHeader(Exchange.HTTP_METHOD, constant(HttpMethods.GET))
                .toD("${header.action_report_url}")
                .to("log:" + getClass().getName() + "?level=DEBUG&showAll=true&multiline=true")

                .doTry()
                .unmarshal().json(JsonLibrary.Jackson, ActionReportWrapper.class).process(e -> { /** Dummy line to make doCatch available */})
                .doCatch(JsonMappingException.class)
                .log(LoggingLevel.WARN, correlation() + "Received invalid (empty?) action report for terminated job. Giving up.")
                .process(e ->{
                    JobEvent.providerJobBuilder(e).timetableAction(TimetableAction.valueOf((String) e.getIn().getHeader(JOB_STATUS_JOB_TYPE))).state(State.FAILED).build();
                } )
                .to(ROUTE_UPDATE_STATUS)
                .stop()
                .end()
                .choice()
                    .when(simple("${body.finalised} == false && ${header.RutebankenGtfsExportGlobal} != true"))
                        .choice()
                            .when(simple("${header.loopCounter} > " + maxRetries))
                                .log(LoggingLevel.WARN, correlation() + "Received non-finalised action report for terminated job. Giving up.")
                                .process(e -> JobEvent.providerJobBuilder(e).timetableAction(TimetableAction.valueOf((String) e.getIn().getHeader(JOB_STATUS_JOB_TYPE))).state(State.FAILED).build())
                                .to(ROUTE_UPDATE_STATUS)
                            .otherwise()
                                .log(LoggingLevel.INFO, correlation() + "Received non-finalised action report for terminated job. Waiting before retry ")
                                // Update status
                                .to("direct:rescheduleJob")
                        .end()
                    .stop()
                .end()
                .process(e -> e.getIn().setHeader("action_report_result", e.getIn().getBody(ActionReportWrapper.class).actionReport.result))
                // Fetch and parse validation report
                .to("log:" + getClass().getName() + "?level=DEBUG&showAll=true&multiline=true")
                .choice()
                    .when(simple("${header.validation_report_url} != null"))
                        .log(LoggingLevel.DEBUG, correlation() + "Calling validation report url ${header.validation_report_url}")
                        .removeHeaders("Camel*")
                        .setBody(simple(""))
                        .setHeader(Exchange.HTTP_METHOD, constant(HttpMethods.GET))
                        .toD("${header.validation_report_url}")
                        .to("direct:checkValidationReport")
                    .otherwise()
                        .setHeader("validation_report_result", constant("NOT_PRESENT"))
                        .toD("${header." + JOB_STATUS_ROUTING_DESTINATION + "}")
                .end()
                .routeId("chouette-process-job-reports");

        from("direct:checkValidationReport")
                .choice()
                    .when()
                        .jsonpath("$.validation_report.check_points[?(@.severity == 'ERROR' && @.result == 'NOK')]")
                        .setHeader("validation_report_result", constant("NOK"))
                    .otherwise()
                        .setHeader("validation_report_result", constant("OK"))
                .end()
                .log(LoggingLevel.DEBUG, correlation() + "action_report_result=${header.action_report_result} validation_report_result=${header.validation_report_result}")
                .toD("${header." + Constants.JOB_STATUS_ROUTING_DESTINATION + "}")
                .routeId("chouette-process-validation-report");


    }

    public static String getResponseAsString(HttpURLConnection con) throws Exception {
        StringBuilder response = new StringBuilder();
        try (InputStream inputStream = con.getInputStream();
             BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream))) {

            String line;
            while ((line = reader.readLine()) != null) {
                response.append(line).append("\n");
            }
        }
        return response.toString().trim();
    }
}


