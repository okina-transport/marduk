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

import no.rutebanken.marduk.Constants;
import no.rutebanken.marduk.domain.AttributionsExportModes;
import no.rutebanken.marduk.domain.IdFormat;
import no.rutebanken.marduk.routes.chouette.json.AgencyParameters;
import no.rutebanken.marduk.routes.chouette.json.IdParameters;
import no.rutebanken.marduk.routes.chouette.json.Parameters;
import no.rutebanken.marduk.routes.file.ZipFileUtils;
import no.rutebanken.marduk.routes.status.JobEvent;
import no.rutebanken.marduk.routes.status.JobEvent.State;
import no.rutebanken.marduk.routes.status.JobEvent.TimetableAction;
import no.rutebanken.marduk.services.UserActionsLoggingService;
import no.rutebanken.marduk.services.processors.MergeOfferAndFaresInGTFSProcessor;
import no.rutebanken.marduk.services.processors.MergeOfferAndFlexInGTFSProcessor;
import no.rutebanken.marduk.utils.FileUtils;
import org.apache.camel.Exchange;
import org.apache.camel.LoggingLevel;
import org.apache.camel.component.http.HttpMethods;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.InputStream;
import java.io.PrintWriter;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import static java.util.stream.Collectors.toList;
import static no.rutebanken.marduk.Constants.*;
import static no.rutebanken.marduk.utils.Utils.getLastPathElementOfUrl;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.*;
import static no.rutebanken.marduk.utils.constants.RouteParamsConstants.Headers.ALL_CAMEL_HEADERS;
import static no.rutebanken.marduk.utils.constants.RouteParamsConstants.Headers.LOCATION;

/**
 * Exports gtfs files from Chouette
 */
@Component
public class ChouetteExportGtfsRouteBuilder extends AbstractChouetteRouteBuilder {


    private final String chouetteUrl;
    private final boolean publicPublication;
    private final ExportToConsumersProcessor exportToConsumersProcessor;
    private final UpdateExportTemplateProcessor updateExportTemplateProcessor;
    private final CreateMail createMail;
    private final MergeOfferAndFaresInGTFSProcessor mergeOfferAndFaresInGTFSProcessor;
    private final MergeOfferAndFlexInGTFSProcessor mergeOfferAndFlexInGTFSProcessor;
    private final UserActionsLoggingService userActionsLoggingService;
    private final ExportTemplateStatusUpdater exportTemplateStatusUpdater;
    private final String logUrl = "log:" + getClass().getName() + "?level=DEBUG&showAll=true&multiline=true";


    public ChouetteExportGtfsRouteBuilder(@Value("${chouette.url}") String chouetteUrl, @Value("${google.publish.public:false}") boolean publicPublication, ExportToConsumersProcessor exportToConsumersProcessor,
                                          UpdateExportTemplateProcessor updateExportTemplateProcessor, CreateMail createMail, MergeOfferAndFaresInGTFSProcessor mergeOfferAndFaresInGTFSProcessor, MergeOfferAndFlexInGTFSProcessor mergeOfferAndFlexInGTFSProcessor, UserActionsLoggingService userActionsLoggingService,
                                          ExportTemplateStatusUpdater exportTemplateStatusUpdater) {
        this.chouetteUrl = chouetteUrl;
        this.publicPublication = publicPublication;
        this.exportToConsumersProcessor = exportToConsumersProcessor;
        this.updateExportTemplateProcessor = updateExportTemplateProcessor;
        this.createMail = createMail;
        this.mergeOfferAndFaresInGTFSProcessor = mergeOfferAndFaresInGTFSProcessor;
        this.mergeOfferAndFlexInGTFSProcessor = mergeOfferAndFlexInGTFSProcessor;
        this.userActionsLoggingService = userActionsLoggingService;
        this.exportTemplateStatusUpdater = exportTemplateStatusUpdater;
    }

    @Override
    public void configure() throws Exception {
        super.configure();

        from("jms:queue:ChouetteExportGtfsQueue?transacted=true").streamCache(Boolean.TRUE)
                .transacted()
                .log(LoggingLevel.INFO, getClass().getName(), "Starting Chouette GTFS export for provider with id ${header." + PROVIDER_ID + "}")
                .doTry()
                    .process(e -> {
                        // Force new correlation ID : each export must have its own correlation ID to me displayed correctly in export screen
                        e.getIn().setHeader(CORRELATION_ID,  UUID.randomUUID().toString());
                        e.getIn().removeHeader(JOB_ID);
                        String exportName = "gtfs";
                        if(!e.getIn().getHeader(GTFS_EXPORT_GLOBAL, Boolean.class)){
                            exportName = org.springframework.util.StringUtils.hasText(e.getIn().getHeader(EXPORTED_FILENAME, String.class)) ?
                                    (String) e.getIn().getHeader(EXPORTED_FILENAME) :
                                    FileUtils.toSafeFileName(e.getIn().getHeader(EXPORT_NAME, String.class));
                        }
                        e.getIn().setHeader(FILE_NAME, exportName);
                        e.getIn().setHeader(FILE_TYPE, "gtfs");
                        log.info("Lancement export GTFS - Fichier : {} - Espace de données : {}",exportName,getProviderRepository().getProvider(e.getIn().getHeader(PROVIDER_ID, Long.class)).chouetteInfo.referential);
                    })
                    .process(e -> JobEvent.providerJobBuilder(e).timetableAction(TimetableAction.EXPORT).state(State.PENDING).build())
                    .to(ROUTE_UPDATE_STATUS)
                    .process(e -> e.getIn().setHeader(CHOUETTE_REFERENTIAL, getProviderRepository().getProvider(e.getIn().getHeader(PROVIDER_ID, Long.class)).chouetteInfo.referential))
                    .process(e -> e.getIn().setHeader(OKINA_REFERENTIAL, getProviderRepository().getProvider(e.getIn().getHeader(PROVIDER_ID, Long.class)).chouetteInfo.referential))
                    .process(this::setJsonPartHeaderFromExchange) //Reading exchange to create a json with all parameters
                    .bean(userActionsLoggingService, "recordUserAction")
                    .log(LoggingLevel.INFO, correlation() + "Creating multipart request")
                    .to(logUrl)
                    .process(this::toGenericChouetteMultipart)
                    .to(logUrl)
                    .setHeader(Exchange.CONTENT_TYPE, simple("multipart/form-data"))
                    .to(logUrl)
                    .toD(chouetteUrl + "/chouette_iev/referentials/${header." + CHOUETTE_REFERENTIAL + "}/exporter/gtfs")
                    .to(logUrl)
                    .process(e -> {
                        e.getIn().setHeader(JOB_STATUS_URL, e.getIn().getHeader(LOCATION).toString());
                        e.getIn().setHeader(JOB_ID, getLastPathElementOfUrl(e.getIn().getHeader(LOCATION, String.class)));
                    })
                    .setHeader(JOB_STATUS_ROUTING_DESTINATION, constant(ROUTE_PROCESS_EXPORT_RESULT))
                    .setHeader(JOB_STATUS_JOB_TYPE, constant(TimetableAction.EXPORT.name()))
                    .removeHeader("loopCounter")
                    .to("jms:queue:ChouettePollStatusQueue")
                .endDoTry()
                .doCatch(Exception.class)
                    .log(LoggingLevel.ERROR, correlation() + "Unexpected error while launching GTFS export, marking it as failed: ${exception.stacktrace}")
                    .setHeader(JOB_STATUS_JOB_TYPE, constant(TimetableAction.EXPORT.name()))
                    .to(ROUTE_NOTIFY_UNEXPECTED_JOB_ERROR)
                .end()
                .routeId("chouette-send-export-job");


        from(ROUTE_PROCESS_EXPORT_RESULT)
                .to("log:" + getClass().getName() + "?level=DEBUG&showAll=true&multiline=true")
                .process(e->{
                    TimetableAction action = null;
                    if (e.getIn().getHeader(GTFS_EXPORT_GLOBAL, Boolean.class) != null &&
                            e.getIn().getHeader(GTFS_EXPORT_GLOBAL, Boolean.class).equals(true)) {
                        action = TimetableAction.EXPORT_GTFS_MERGED;
                        // For global GTFS exports, result is forced to OK. A failure in one organization should not cause a global failure.
                        e.getIn().setHeader("action_report_result", "OK");
                    }else{
                        action = TimetableAction.EXPORT;
                    }
                    e.getIn().setHeader(EXPORT_ACTION, action.toString());
                })
                .choice()
                    .when(simple("${header.action_report_result} == 'OK'"))
                        .to("direct:handleGtfsExportOK")
                    .otherwise()
                        .to("direct:handleGtfsExportERROR")
                .end()
                .routeId("chouette-process-export-status");


        from("direct:handleGtfsExportERROR")
                .choice()
                    .when(simple("${header.action_report_result} == 'NOK'"))
                        .log(LoggingLevel.WARN, correlation() + "Export failed")
                        .process(this::notifyTimetableOnException)
                    .endChoice()
                    .otherwise()
                        .log(LoggingLevel.ERROR, correlation() + "Something went wrong on export")
                        .process(this::notifyTimetableOnException)
                    .endChoice()
                .end()
                .to(ROUTE_UPDATE_STATUS)
                .process(exportTemplateStatusUpdater::markFailed)
                .routeId("handle-gtfs-export-error");

        from("direct:handleGtfsExportOK")
                .log(LoggingLevel.INFO,"Export GTFS terminé - Fichier : ${header." + FILE_NAME + "} - Espace de données : ${header." + CHOUETTE_REFERENTIAL + "}")
                .log(LoggingLevel.INFO, correlation() + "Export ended with status '${header.action_report_result}'")
                .log(LoggingLevel.INFO, correlation() + "Calling url ${header.data_url}")
                .removeHeaders(ALL_CAMEL_HEADERS)
                .setBody(simple(""))
                .setHeader(Exchange.HTTP_METHOD, constant(org.apache.camel.component.http.HttpMethods.GET))
                .choice()
                .when(e -> e.getIn().getHeader(GTFS_EXPORT_GLOBAL, Boolean.class))
                .toD("${header.data_url}")
                .setHeader(FILE_HANDLE, simple("mobiiti_technique/gtfs/allFiles/${header.ID_FORMAT}/${header." + CHOUETTE_REFERENTIAL + "}-" + Constants.CURRENT_AGGREGATED_GTFS_FILENAME))
                .to("direct:uploadBlob")
                .to("direct:exportMergedGtfs")
                .endChoice()
                .end()
                .choice()
                .when(header(FARES_INCLUDED_HEADER).isEqualTo(Boolean.TRUE))
                   .log(LoggingLevel.INFO,"Launching fares export")
                   .to("jms:queue:exportGtfsFaresQueue")
                .when(header(FLEX_INCLUDED_HEADER).isEqualTo(Boolean.TRUE))
                    .log(LoggingLevel.INFO,"Launching flex export")
                    .to("jms:queue:exportGtfsFlexQueue")
                .otherwise()
                   .to("direct:terminateGtfsExport")
                .end()
                .routeId("handle-gtfs-export-ok");

        from("jms:queue:exportGtfsFaresCompleted")
                .doTry()
                    .choice()
                        .when(header(FARES_EXPORT_STATUS).isEqualTo("OK"))
                            .log(LoggingLevel.INFO,"GTFS fares export completed successfully")
                            .process(mergeOfferAndFaresInGTFSProcessor)
                            .to("direct:gtfsExportPostFaresProcess")
                        .endChoice()
                        .otherwise()
                            .log(LoggingLevel.ERROR,"Error on GTFS fares export")
                            .to("direct:handleGtfsExportERROR")
                        .endChoice()
                    .end()
                .endDoTry()
                .doCatch(Exception.class)
                    .log(LoggingLevel.ERROR, correlation() + "Unexpected error after GTFS fares export, marking export as failed: ${exception.stacktrace}")
                    .to(ROUTE_NOTIFY_UNEXPECTED_JOB_ERROR)
                .end()
                .routeId("export-gtfs-fares-completed");

        from("jms:queue:exportGtfsFlexUttuCompleted")
                .doTry()
                    .choice()
                        .when(header(FLEX_EXPORT_STATUS).isEqualTo("OK"))
                            .log(LoggingLevel.INFO,"GTFS flex export completed successfully")
                            .process(mergeOfferAndFlexInGTFSProcessor)
                            .to("direct:terminateGtfsExport")
                        .endChoice()
                        .otherwise()
                            .log(LoggingLevel.ERROR,"Error on GTFS flex export")
                            .to("direct:handleGtfsExportERROR")
                        .endChoice()
                    .end()
                .endDoTry()
                .doCatch(Exception.class)
                    .log(LoggingLevel.ERROR, correlation() + "Unexpected error after GTFS flex export, marking export as failed: ${exception.stacktrace}")
                    .to(ROUTE_NOTIFY_UNEXPECTED_JOB_ERROR)
                .end()
                .routeId("export-gtfs-flex-completed");



        from("direct:gtfsExportPostFaresProcess")
                .choice()
                .when(header(FLEX_INCLUDED_HEADER).isEqualTo(Boolean.TRUE))
                    .log(LoggingLevel.INFO,"PostFareProcess - Launching flex export")
                    .to("jms:queue:exportGtfsFlexQueue")
                .otherwise()
                    .to("direct:terminateGtfsExport")
                .routeId("gtfs-export-post-fares-process");


        from("direct:terminateGtfsExport")
                .process(exportToConsumersProcessor)
                .to("direct:updateExportToConsumerStatus")
                .setHeader(BLOBSTORE_MAKE_BLOB_PUBLIC, constant(publicPublication))
                .log(LoggingLevel.INFO,"Upload to consumers and blob store completed")
                .process(updateExportTemplateProcessor)
                .process(e -> {
                    TimetableAction action =  TimetableAction.valueOf(e.getIn().getHeader(EXPORT_ACTION, String.class));
                    JobEvent.providerJobBuilder(e).timetableAction(action).state(State.OK).build();
                    if (e.getIn().getHeader(WORKLOW, String.class) != null) {
                        createMail.createMail(e, "GTFS", TimetableAction.EXPORT, true);
                    }
                })
                .to(ROUTE_UPDATE_STATUS)
        .routeId("terminate-gtfs-export");


        from("direct:addGtfsFeedInfo")
                .log(LoggingLevel.INFO, correlation() + "Adding feed_info.txt to GTFS file")
                .process(e -> {
                    // Add feed info
                    String feedInfoContent = "feed_publisher_name,feed_publisher_url,feed_lang,feed_start_date,feed_end_date,feed_version,feed_contact_email,feed_contact_url\n";

                    feedInfoContent += "MOBIITI_A_CORRIGER" + ",";                     // feed_publisher_name
                    feedInfoContent += "https://www.okina.fr/#A_CORRIGER" + ",";   // feed_publisher_url
                    feedInfoContent += "fr-FR" + ",";                                 // feed_lang
                    feedInfoContent += ",";   // feed_start_date
                    feedInfoContent += ",";   // feed_end_date
                    feedInfoContent += ",";   // feed_version
                    feedInfoContent += ",";   // feed_contact_email
                    feedInfoContent += ",";   // feed_contact_url

                    File tmpFolder = new File(System.getProperty("java.io.tmpdir"));
                    File tmpFolder2 = new File(tmpFolder, UUID.randomUUID().toString());
                    tmpFolder2.mkdirs();
                    File feedInfoFile = new File(tmpFolder2, "feed_info.txt");

                    PrintWriter writer = new PrintWriter(feedInfoFile);
                    writer.write(feedInfoContent);
                    writer.close();


                    e.getIn().setBody(ZipFileUtils.addFilesToZip(e.getIn().getBody(InputStream.class), new File[]{feedInfoFile}));

                    feedInfoFile.delete();
                    tmpFolder2.delete();
                })
                .routeId("chouette-process-export-gtfs-feedinfo");

        from("direct:chouetteGtfsExportForAllProviders")
                .process(e -> {
                    setJsonPartHeaderFromExchange(e);
                    String correlationId = UUID.randomUUID().toString();
                    e.getIn().setHeader(Constants.CORRELATION_ID, correlationId);
                    String allReferentialsNames = null;

                    if (e.getIn().getHeader(EXPORT_REFERENTIALS_NAMES) != null && StringUtils.isNotEmpty((String) e.getIn().getHeader(EXPORT_REFERENTIALS_NAMES))) {
                        allReferentialsNames = e.getIn().getHeader(EXPORT_REFERENTIALS_NAMES, String.class);
                        List<String> referentialsNames = Arrays.stream(StringUtils.split(allReferentialsNames, ",")).map(s -> "mobiiti_" + s).collect(toList());
                        log.info("GTFS export global with mobi_iti providers => " + referentialsNames);

                    }
                    else {
                        log.info("GTFS export global with all mobi_iti providers");
                        e.getIn().setBody(getProviderRepository().getMobiitiProviders());
                        allReferentialsNames = getProviderRepository().getMobiitiProviders().stream().map(prov-> prov.getName().replace("mobiiti_","")).collect(Collectors.joining(","));
                        e.getIn().setHeader(EXPORT_REFERENTIALS_NAMES, allReferentialsNames);
                    }

                    JobEvent.systemJobBuilder(e).jobDomain(JobEvent.JobDomain.TIMETABLE_PUBLISH).action("EXPORT_GTFS_MERGED").state(JobEvent.State.PENDING).type("gtfs").correlationId(correlationId).build();
                })
                .to(ROUTE_UPDATE_STATUS)
                .process(this::toGenericChouetteMultipart)
                .setHeader(Exchange.CONTENT_TYPE, simple("multipart/form-data"))
                .setHeader(Exchange.HTTP_METHOD, constant(HttpMethods.POST))
                .toD(chouetteUrl + "/chouette_iev/referentials/${header." + CHOUETTE_REFERENTIAL + "}/globalExport/gtfs")
                .process(e -> {
                    e.getIn().setHeader(JOB_STATUS_URL, e.getIn().getHeader(LOCATION).toString());
                    e.getIn().setHeader(JOB_ID, getLastPathElementOfUrl(e.getIn().getHeader(LOCATION, String.class)));
                })
                .setHeader(JOB_STATUS_ROUTING_DESTINATION, constant(ROUTE_PROCESS_EXPORT_RESULT))
                .setHeader(JOB_STATUS_JOB_TYPE, constant("EXPORT_GTFS_MERGED"))
                .removeHeader("loopCounter")
                .to("jms:queue:ChouettePollStatusQueue")
                .routeId("chouette-gtfs-export-all-providers");
    }

    private void setJsonPartHeaderFromExchange(Exchange e) {
        String user = e.getIn().getHeader(USER, String.class);
        String gtfsParams;

        Date startDate = null;
        Date endDate = null;
        Long exportConfigurationId = e.getIn().getHeader(EXPORT_CONFIGURATION_ID) != null ? Long.valueOf((String) e.getIn().getHeader(EXPORT_CONFIGURATION_ID)) : null;
        String exportName = e.getIn().getHeader(EXPORT_NAME) != null ? (String) e.getIn().getHeader(EXPORT_NAME) : null;
        String stopIdPrefix = e.getIn().getHeader(STOP_ID_PREFIX) != null ? (String) e.getIn().getHeader(STOP_ID_PREFIX) : null;
        IdFormat idFormat = e.getIn().getHeader(ID_FORMAT) != null ? IdFormat.valueOf((String)e.getIn().getHeader(ID_FORMAT)) : null;
        String idSuffix = e.getIn().getHeader(ID_SUFFIX) != null ? (String) e.getIn().getHeader(ID_SUFFIX) : null;
        String linePrefix = e.getIn().getHeader(LINE_ID_PREFIX) != null ? (String) e.getIn().getHeader(LINE_ID_PREFIX) : null;
        String commercialPointIdPrefix = e.getIn().getHeader(COMMERCIAL_POINT_ID_PREFIX) != null ? (String) e.getIn().getHeader(COMMERCIAL_POINT_ID_PREFIX) : null;
        boolean discardCommercialPoints = BooleanUtils.isTrue((Boolean) e.getIn().getHeader(DISCARD_COMMERCIAL_POINTS));
        boolean googleMapsCompatibility = BooleanUtils.isTrue((Boolean) e.getIn().getHeader(GOOGLE_MAPS_COMPATIBILITY));
        boolean useExtendedGtfsRouteTypes = BooleanUtils.isTrue((Boolean) e.getIn().getHeader(USE_EXTENDED_GTFS_ROUTE_TYPES));
        boolean serviceJourneyTripObjectName = BooleanUtils.isTrue((Boolean) e.getIn().getHeader(SERVICE_JOURNEY_IN_TRIP_OBJECT_NAME));
        IdParameters idParams = new IdParameters(stopIdPrefix,idFormat,idSuffix,linePrefix,commercialPointIdPrefix);
        AttributionsExportModes attributionsExportModes = e.getIn().getHeader(EXPORT_ATTRIBUTIONS) != null ? AttributionsExportModes.valueOf((String) e.getIn().getHeader(EXPORT_ATTRIBUTIONS)) : AttributionsExportModes.NONE;
        String exportedFilename = "gtfs.zip";
        if(!e.getIn().getHeader(GTFS_EXPORT_GLOBAL, Boolean.class)){
            exportedFilename = e.getIn().getHeader(EXPORTED_FILENAME) != null ? (String) e.getIn().getHeader(EXPORTED_FILENAME) : FileUtils.toSafeFileName(exportName) + ".zip";
        }


        if(e.getIn().getHeader(EXPORT_START_DATE) != null && e.getIn().getHeader(EXPORT_END_DATE) != null){
            Long start = e.getIn().getHeader(EXPORT_START_DATE) != null ? e.getIn().getHeader(EXPORT_START_DATE, Long.class) : null;
            Long end =  e.getIn().getHeader(EXPORT_END_DATE) != null ? e.getIn().getHeader(EXPORT_END_DATE, Long.class) : null;
            startDate = (start != null) ? new Date(start) : null;
            endDate = (end != null) ? new Date(end) : null;
        }

        String agencyName = e.getIn().getHeader(AGENCY_NAME) != null ? (String) e.getIn().getHeader(AGENCY_NAME) : null;
        String agencyId = e.getIn().getHeader(AGENCY_ID) != null ? (String) e.getIn().getHeader(AGENCY_ID) : null;
        String agencyURL = e.getIn().getHeader(AGENCY_URL) != null ? (String) e.getIn().getHeader(AGENCY_URL) : null;
        String agencyTimezone = e.getIn().getHeader(AGENCY_TIMEZONE) != null ? (String) e.getIn().getHeader(AGENCY_TIMEZONE) : null;
        String agencyLang = e.getIn().getHeader(AGENCY_LANG) != null ? (String) e.getIn().getHeader(AGENCY_LANG) : null;

        AgencyParameters agencyParams = new AgencyParameters();
        agencyParams.setAgencyId(agencyId);
        agencyParams.setAgencyName(agencyName);
        agencyParams.setAgencyURL(agencyURL);
        agencyParams.setAgencyTimezone(agencyTimezone);
        agencyParams.setAgencyLang(agencyLang);

        boolean mappingLinesIds = BooleanUtils.isTrue((Boolean) e.getIn().getHeader(MAPPING_LINES_IDS));
        boolean keepOriginalId = BooleanUtils.isTrue((Boolean) e.getIn().getHeader(KEEP_ORIGINAL_ID));
        boolean exportAllLines = BooleanUtils.isTrue((Boolean) e.getIn().getHeader(EXPORT_ALL_LINES));

        String exportedReferentials = e.getIn().getHeader(EXPORT_REFERENTIALS_NAMES) != null ? (String) e.getIn().getHeader(EXPORT_REFERENTIALS_NAMES) : null;

        if (e.getIn().getHeader(EXPORT_LINES_IDS) == null && startDate != null && endDate != null) {
            gtfsParams = Parameters.getGtfsExportParameters(getProviderRepository().getProvider(e.getIn().getHeader(PROVIDER_ID, Long.class)), exportName, user, keepOriginalId, null, startDate, endDate, exportedFilename, idParams, mappingLinesIds, discardCommercialPoints, attributionsExportModes, googleMapsCompatibility, useExtendedGtfsRouteTypes, agencyParams, exportedReferentials, exportConfigurationId, exportAllLines, serviceJourneyTripObjectName);
        } else if (e.getIn().getHeader(EXPORT_LINES_IDS) != null) {
            String linesIdsS = e.getIn().getHeader(EXPORT_LINES_IDS, String.class);
            List<Long> linesIds = Arrays.stream(StringUtils.split(linesIdsS, ",")).map(Long::valueOf).collect(toList());
            gtfsParams = Parameters.getGtfsExportParameters(getProviderRepository().getProvider(e.getIn().getHeader(PROVIDER_ID, Long.class)), exportName, user, keepOriginalId, linesIds, startDate, endDate, exportedFilename, idParams, mappingLinesIds, discardCommercialPoints, attributionsExportModes, googleMapsCompatibility, useExtendedGtfsRouteTypes, agencyParams, exportedReferentials, exportConfigurationId, exportAllLines, serviceJourneyTripObjectName);
        } else {
            gtfsParams = Parameters.getGtfsExportParameters(getProviderRepository().getProvider(e.getIn().getHeader(PROVIDER_ID, Long.class)), user, keepOriginalId, exportedFilename, discardCommercialPoints, attributionsExportModes, googleMapsCompatibility, useExtendedGtfsRouteTypes, exportConfigurationId, exportAllLines);
        }

        e.getIn().setHeader(JSON_PART, gtfsParams);
    }

    private void notifyTimetableOnException(Exchange e) {
        TimetableAction action = TimetableAction.valueOf(e.getIn().getHeader(EXPORT_ACTION, String.class));
        JobEvent.providerJobBuilder(e).timetableAction(action).state(State.FAILED).build();
        if (e.getIn().getHeader(WORKLOW, String.class) != null) {
            createMail.createMail(e, "GTFS", TimetableAction.EXPORT, false);
        }
    }

}


