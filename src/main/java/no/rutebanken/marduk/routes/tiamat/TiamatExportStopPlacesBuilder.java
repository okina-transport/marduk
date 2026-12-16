package no.rutebanken.marduk.routes.tiamat;

import no.rutebanken.marduk.routes.chouette.AbstractChouetteRouteBuilder;
import no.rutebanken.marduk.routes.chouette.ExportToConsumersProcessor;
import no.rutebanken.marduk.routes.chouette.NotifyExportTemplateJobCompletionProcessor;
import no.rutebanken.marduk.routes.chouette.UpdateExportTemplateProcessor;
import no.rutebanken.marduk.routes.chouette.json.Job;
import no.rutebanken.marduk.routes.status.JobEvent;
import no.rutebanken.marduk.security.TokenService;
import no.rutebanken.marduk.services.UserActionsLoggingService;
import no.rutebanken.marduk.services.processors.ExportDiffProcessor;
import no.rutebanken.marduk.services.processors.GetTiamatFileProcessor;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.LoggingLevel;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static no.rutebanken.marduk.Constants.*;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_UPDATE_STATUS;


/**
 * Exports stop places for specific provider
 */
@Component
public class TiamatExportStopPlacesBuilder extends AbstractChouetteRouteBuilder {

    private static final String TIAMAT_EXPORT_ROUTING_DESTINATION = "direct:processTiamatExportResult";

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final String stopPlacesExportUrl;
    private final ExportToConsumersProcessor exportToConsumersProcessor;
    private final GetTiamatFileProcessor getTiamatFileProcessor;
    private final UpdateExportTemplateProcessor updateExportTemplateProcessor;
    private final NotifyExportTemplateJobCompletionProcessor notifyExportTemplateJobCompletionProcessor;
    private final String lugUrl;
    private final TokenService tokenService;
    private final UserActionsLoggingService userActionsLoggingService;
    private final ExportDiffProcessor exportDiffProcessor;

    public TiamatExportStopPlacesBuilder(@Value("${stop-places-export.api.url}") String stopPlacesExportUrl, ExportToConsumersProcessor exportToConsumersProcessor, GetTiamatFileProcessor getTiamatFileProcessor,
                                         UpdateExportTemplateProcessor updateExportTemplateProcessor, NotifyExportTemplateJobCompletionProcessor notifyExportTemplateJobCompletionProcessor,
                                         @Value("${lug.url}") String lugUrl, TokenService tokenService, UserActionsLoggingService userActionsLoggingService, ExportDiffProcessor exportDiffProcessor) {
        this.stopPlacesExportUrl = stopPlacesExportUrl;
        this.exportToConsumersProcessor = exportToConsumersProcessor;
        this.getTiamatFileProcessor = getTiamatFileProcessor;
        this.updateExportTemplateProcessor = updateExportTemplateProcessor;
        this.notifyExportTemplateJobCompletionProcessor = notifyExportTemplateJobCompletionProcessor;
        this.lugUrl = lugUrl;
        this.tokenService = tokenService;
        this.userActionsLoggingService = userActionsLoggingService;
        this.exportDiffProcessor = exportDiffProcessor;
    }

    @Override
    public synchronized void configure() throws Exception {
        super.configure();

        from("jms:queue:TiamatStopPlacesExport").streamCache(Boolean.TRUE)
                .transacted()
                .log(LoggingLevel.INFO, getClass().getName(), "Starting Tiamat export stop places for provider with id ${header.tiamatProviderId}")
                .process(e -> {
                    String correlationId = UUID.randomUUID().toString();
                    JobEvent.providerJobBuilder(e).timetableAction(JobEvent.TimetableAction.EXPORT).state(JobEvent.State.PENDING).type("arret").correlationId(correlationId).build();
                })
                .to(ROUTE_UPDATE_STATUS)
                .choice()
                    .when(simple("${header.RutebankenOriginalProviderId} == null"))
                    .log(LoggingLevel.INFO, "Valorisation du tiamatProviderId avec RutebankenOriginialProviderId")
                    .process(e -> {
                        Long tiamatProviderId = Long.valueOf(e.getIn().getHeaders().get(PROVIDER_ID).toString());
                        e.getIn().getHeaders().put("tiamatProviderId", tiamatProviderId);
                        e.getIn().getHeaders().put(CHOUETTE_REFERENTIAL, getProviderRepository().getProvider(e.getIn().getHeader(PROVIDER_ID, Long.class)).chouetteInfo.referential);
                    })
                .end()
                .choice()
                    .when(simple("${header.RutebankenCorrelationId} == null"))
                    .log(LoggingLevel.INFO, "Ajout d'un correlation id")
                    .process(e -> e.getIn().setHeader(CORRELATION_ID, e.getIn().getHeader(CORRELATION_ID, UUID.randomUUID().toString())))
                .end()
                .bean(userActionsLoggingService, "recordStopExport")
                .process(e -> {
                    Object tiamatProviderId = e.getIn().getHeaders().get("tiamatProviderId");
                    log.info("Tiamat Stop Places Export : launching export for provider {}", tiamatProviderId);
                    boolean hasPostProcess = StringUtils.isNotEmpty(e.getIn().getHeader(POST_PROCESS, String.class));
                    URL url = new URL(stopPlacesExportUrl.replace("http4", "http") + "/initiate?providerId=" + tiamatProviderId);
                    HttpURLConnection con = (HttpURLConnection) url.openConnection();
                    con.setRequestProperty(USER, e.getIn().getHeader(USER) != null ? e.getIn().getHeader(USER).toString() : "Mobi-iti");
                    con.setRequestProperty(EXPORT_GENERATED_MISSING_QUAYS, e.getIn().getHeader(EXPORT_GENERATED_MISSING_QUAYS).toString());
                    con.setRequestProperty(EXPORT_EXTERNAL_IDS, e.getIn().getHeader(EXPORT_EXTERNAL_IDS).toString());
                    con.setRequestProperty(HAS_POST_PROCESS, Boolean.toString(hasPostProcess));
                    feedExportFileName(con, e);
                    con.setRequestProperty("Authorization","Bearer " + tokenService.getToken());


                    e.getIn().setBody(con.getInputStream());

                    Job job = e.getIn().getBody(Job.class);
                    e.getIn().getHeaders().put(FILE_NAME, job.getFileName());
                    // required to skip chouette reports parsing when polling job status
                    e.getIn().setHeader(TIAMAT_STOP_PLACES_EXPORT, job.getId());
                    String tiamatJobStatusUrl = stopPlacesExportUrl + "/" + job.getId() + "/status";
                    e.getIn().setHeader(JOB_STATUS_URL, tiamatJobStatusUrl);
                    e.getIn().setHeader(JOB_ID, job.getId());
                    log.info("Tiamat Stop Places Export  : export parsed => {} : {}", job.getId(), tiamatJobStatusUrl);
                    log.info("Lancement export Arrêts - Fichier : {} - Espace de données : {}" , job.getFileName(), getProviderRepository().getProvider(e.getIn().getHeader(PROVIDER_ID, Long.class)).chouetteInfo.referential);
                })

                .setHeader(JOB_STATUS_ROUTING_DESTINATION, constant(TIAMAT_EXPORT_ROUTING_DESTINATION))
                .setHeader(JOB_STATUS_JOB_TYPE, constant(JobEvent.TimetableAction.EXPORT.name()))
                .to("jms:queue:ChouettePollStatusQueue")
                .routeId("tiamat-stop-places-export-job");

        // called after a tiamat stop places export has been terminated (see CHOUETTE_JOB_STATUS_ROUTING_DESTINATION above and route direct:checkJobStatus)
        from(TIAMAT_EXPORT_ROUTING_DESTINATION).streamCache(Boolean.TRUE)
                .log(LoggingLevel.INFO,"Export Arrêts terminé - Fichier : ${header." + FILE_NAME + "} - Espace de données : ${header." + CHOUETTE_REFERENTIAL + "}")
                .log(LoggingLevel.INFO, getClass().getName(), "Tiamat process export results for provider with id ${header.tiamatProviderId}")
                .setHeader(EXPORT_FROM_TIAMAT, simple("true"))
                .process(updateExportTemplateProcessor)
                .process(e -> {
                    if (e.getIn().getBody() instanceof Job) {
                        e.getIn().setHeader(ORIGINAL_JOB, e.getIn().getBody());
                    }
                    JobEvent.providerJobBuilder(e).timetableAction(JobEvent.TimetableAction.EXPORT).state(JobEvent.State.OK).type("arret").build();
                })
                .to(ROUTE_UPDATE_STATUS)
                .choice()
                .when(header(POST_PROCESS).isEqualTo(STOP_OPERATORS_POST_PROCESS_NAME))
                    .to("direct:sendStopPlaceExportToLug")
                .otherwise()
                    .to("direct:processTiamatExportEnd")
                .end()

                .routeId("tiamat-stop-places-export-result-job");

        from("direct:sendStopPlaceExportToLug")
                .log(LoggingLevel.INFO, "Launching post process.")
                .process(e ->{
                    Job job = null;
                    if (e.getIn().getHeader(ORIGINAL_JOB) != null){
                        job = e.getIn().getHeader(ORIGINAL_JOB, Job.class);
                    }else{
                        job = e.getIn().getBody(Job.class);
                    }
                    e.getIn().setHeader(SUB_FOLDER, job.getSubFolder());
                })
                .setBody().constant(null)
                .removeHeaders("CamelHttp*")
                .removeHeaders("Authorization*")
                .removeHeaders("Camel*")
                .doTry()
                    .toD(lugUrl + "/api/mobi-iti/post-process")
                .doCatch(Exception.class)
                    .log(LoggingLevel.ERROR, "Unable to send stop places export to LUG : ${exception.message}")
                    .setHeader(POST_PROCESS_EXPORT_TYPE, constant("arret"))
                    .to("direct:lugUnavailable")
                .end()
                .routeId("tiamat-stop-places-send-to-lug");

        from("direct:processTiamatExportEnd")
            .process(getTiamatFileProcessor)
            .process(exportDiffProcessor)
            .wireTap("direct:setLugCompleted")
            .process(exportToConsumersProcessor)
            .to("direct:updateExportToConsumerStatus")
            // After updateExportToConsumerStatus, exchange body has been replaced by job. We neeed to put back inputStream in the body
            .process(getTiamatFileProcessor)
            .log(LoggingLevel.INFO, "Upload to consumers and blob store completed")
            .process(notifyExportTemplateJobCompletionProcessor)
            .choice()
                .when(header(CHOUETTE_REFERENTIAL).isEqualTo("mobiiti_technique"))
                    .log(LoggingLevel.INFO, "Sending of the netex file stops generated by mobiiti_technique => " + MERGED_NETEX_STOPS_ROOT_DIR + "/CurrentAndFuture_latest.zip")
                    .setHeader(FILE_HANDLE, simple(MERGED_NETEX_STOPS_ROOT_DIR + "/CurrentAndFuture_latest.zip"))
                    .to("direct:uploadBlob")
            .end()
            .routeId("tiamat-stop-places-export-end-process");


        from("direct:setLugFailed")
                .process(e -> e.getIn().setBody(toPostProcessStatusMessage(e, "FAILED", e.getIn().getHeader(POST_PROCESS_ERROR_MESSAGE, String.class))))
                .to("direct:sendPostProcessStatusToTiamat")
                .routeId("tiamat-set-lug-failed");

        from("direct:setLugCompleted")
                .process(e -> e.getIn().setBody(toPostProcessStatusMessage(e, "COMPLETED", null)))
                .to("direct:sendPostProcessStatusToTiamat")
                .routeId("tiamat-set-lug-completed");

        from("direct:sendPostProcessStatusToTiamat")
                .removeHeaders("*")
                .setExchangePattern(ExchangePattern.InOnly)
                .log(LoggingLevel.INFO, "Sending post process status to tiamat : ${body}")
                .to("jms:queue:" + TIAMAT_POST_PROCESS_STATUS_QUEUE)
                .routeId("tiamat-send-post-process-status");
    }

    private String toPostProcessStatusMessage(Exchange e, String status, String errorMessage) throws JsonProcessingException {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("jobId", e.getIn().getHeader(JOB_ID, Long.class));
        message.put("status", status);
        message.put("errorMessage", errorMessage);
        return OBJECT_MAPPER.writeValueAsString(message);
    }

    private void feedExportFileName(HttpURLConnection con, Exchange e) {
        String exportFileName = "";
        if (e.getIn().getHeader(EXPORT_FILE_NAME) != null) {
            exportFileName = e.getIn().getHeader(EXPORT_FILE_NAME, String.class);
        }else if (e.getIn().getHeader(EXPORTED_FILENAME) != null){
            exportFileName = e.getIn().getHeader(EXPORTED_FILENAME, String.class);
        }

        if (StringUtils.isNotBlank(exportFileName)){
            con.setRequestProperty(EXPORT_FILE_NAME, exportFileName);
        }
    }

}
