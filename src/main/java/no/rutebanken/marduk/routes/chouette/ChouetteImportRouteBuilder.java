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

import no.rutebanken.marduk.domain.ImportGenerateMapMatching;
import no.rutebanken.marduk.domain.Provider;
import no.rutebanken.marduk.routes.chouette.json.IdParameters;
import no.rutebanken.marduk.routes.chouette.json.Parameters;
import no.rutebanken.marduk.routes.chouette.json.importer.ImportMode;
import no.rutebanken.marduk.routes.chouette.json.importer.RawImportParameters;
import no.rutebanken.marduk.routes.status.JobEvent;
import no.rutebanken.marduk.routes.status.JobEvent.State;
import no.rutebanken.marduk.routes.status.JobEvent.TimetableAction;
import no.rutebanken.marduk.services.UserActionsLoggingService;
import no.rutebanken.marduk.utils.ImportRouteBuilder;
import org.apache.camel.Exchange;
import org.apache.camel.LoggingLevel;
import org.apache.camel.component.http.HttpMethods;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import static no.rutebanken.marduk.Constants.*;
import static no.rutebanken.marduk.utils.Utils.getHttp4;
import static no.rutebanken.marduk.utils.Utils.getLastPathElementOfUrl;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.*;
import static no.rutebanken.marduk.utils.constants.RouteParamsConstants.CamelProperty.CHOUETTE_URL;
import static no.rutebanken.marduk.utils.constants.RouteParamsConstants.Headers.ALL_CAMEL_HEADERS;
import static no.rutebanken.marduk.utils.constants.RouteParamsConstants.Headers.FILTER;
import static org.apache.camel.support.builder.PredicateBuilder.and;

/**
 * Submits files to Chouette
 */
@Component
public class ChouetteImportRouteBuilder extends AbstractChouetteRouteBuilder {



    private final String chouetteUrl;
    private final UserActionsLoggingService userActionsLoggingService;


    @Autowired
    CreateMail createMail;

    public ChouetteImportRouteBuilder( @Value("${chouette.url}") String chouetteUrl, UserActionsLoggingService userActionsLoggingService) {
        this.chouetteUrl = chouetteUrl;
        this.userActionsLoggingService = userActionsLoggingService;
    }

    // @formatter:off
    @Override
    public void configure() throws Exception {
        super.configure();

        from("direct:chouetteCleanStopPlaces")
                .log(LoggingLevel.INFO, correlation() + "Starting Chouette stop place clean")
                .removeHeaders(ALL_CAMEL_HEADERS)
                .setBody(constant((Object) null))
                .setHeader(Exchange.HTTP_METHOD, constant(HttpMethods.POST))
                .setProperty(CHOUETTE_URL, simple(chouetteUrl + "/chouette_iev/referentials/clean/stop_areas"))
                .toD("${exchangeProperty.chouette_url}")
                .routeId("chouette-clean-stop-places");

        from("direct:chouetteCleanAllReferentials")
                .process(e -> e.getIn().setBody(getProviderRepository().getProviders()))
                .split().body().parallelProcessing().executorService(allProvidersExecutorService)
                .removeHeaders(ALL_CAMEL_HEADERS)
                .setHeader(PROVIDER_ID, simple("${body.id}"))
                .validate(header(FILTER).in("all", "level1", "level2"))
                .choice()
                    .when(header(FILTER).isEqualTo("level1"))
                        .filter(simple("${body.chouetteInfo.migrateDataToProvider} != null"))
                        .setBody(constant((Object) null))
                        .to(ROUTE_CHOUETTE_CLEAN_REFERENTIAL)
                    .endChoice()
                    .when(header(FILTER).isEqualTo("level2"))
                        .filter(simple("${body.chouetteInfo.migrateDataToProvider} == null"))
                        .setBody(constant((Object) null))
                        .to(ROUTE_CHOUETTE_CLEAN_REFERENTIAL)
                    .endChoice()
                    .otherwise()
                        .setBody(constant((Object) null))
                        .to(ROUTE_CHOUETTE_CLEAN_REFERENTIAL)
                .end()
                .routeId("chouette-clean-referentials-for-all-providers");

        from(ROUTE_CHOUETTE_CLEAN_REFERENTIAL)
                .log(LoggingLevel.INFO, correlation() + "Starting Chouette dataspace clean")
                .process(e -> {
                    Provider provider = getProviderRepository().getProvider(e.getIn().getHeader(PROVIDER_ID, Long.class));
                    e.getIn().setHeader(CHOUETTE_REFERENTIAL, provider.chouetteInfo.referential);
                })
                .removeHeaders(ALL_CAMEL_HEADERS)
                .setHeader(Exchange.HTTP_METHOD, constant(HttpMethods.POST))
                .setProperty(CHOUETTE_URL, simple(chouetteUrl + "/chouette_iev/referentials/${header." + CHOUETTE_REFERENTIAL + "}/clean"))
                .toD("${exchangeProperty.chouette_url}")
                .routeId("chouette-clean-dataspace");

        from("jms:queue:ChouetteImportQueue?transacted=true").streamCache(Boolean.TRUE)
                .transacted()
                .log(LoggingLevel.INFO, correlation() + "Starting Chouette import")
                .removeHeader(JOB_ID)
                .choice()
                    .when(and(
                        header(GTFS_FLEX_ONLY).isEqualTo(true),
                        exchange -> TimetableAction.IMPORT.equals(ImportRouteBuilder.getTimeTableAction(exchange))
                    ))
                        .to("direct:skipChouetteForGtfsFlexOnly")
                    .otherwise()
                        .process(e -> {
                            Boolean analyze = e.getIn().getHeader(ANALYZE_ACTION, Boolean.class) != null && e.getIn().getHeader(ANALYZE_ACTION, Boolean.class);
                            TimetableAction action = BooleanUtils.toBoolean(analyze) ? TimetableAction.FILE_ANALYZE : TimetableAction.IMPORT;
                            JobEvent.providerJobBuilder(e).timetableAction(action).state(State.PENDING).build();
                        })
                        .to(ROUTE_UPDATE_STATUS)
                        .to(ROUTE_FARES_GTFS_IMPORT_ANNOUNCE)
                        .choice()
                            .when(header(GTFS_FLEX_ONLY).isEqualTo(true))
                                .to("direct:skipChouetteForGtfsFlexOnly")
                            .otherwise()
                        .to("direct:getBlob")
                        .choice()
                            .when(body().isNull())
                                .log(LoggingLevel.WARN, correlation() + "Import failed because blob could not be found")
                                .process(e-> {
                                    if(TimetableAction.IMPORT.equals(ImportRouteBuilder.getTimeTableAction(e)) && e.getIn().getHeader(IMPORT_CONFIGURATION_ID) != null){
                                        ImportRouteBuilder.updateLastTimestamp(e);
                                    }
                                    JobEvent.providerJobBuilder(e).timetableAction(ImportRouteBuilder.getTimeTableAction(e)).state(State.FAILED).build();
                                    if (e.getIn().getHeader(WORKLOW, String.class) != null) {
                                        createMail.createMail(e, null, ImportRouteBuilder.getTimeTableAction(e), false);
                                    }
                                })
                            .otherwise()
                                .process(e -> {
                                    Provider provider = getProviderRepository().getProvider(e.getIn().getHeader(PROVIDER_ID, Long.class));
                                    e.getIn().setHeader(CHOUETTE_REFERENTIAL, provider.chouetteInfo.referential);
                                    e.getIn().setHeader(ENABLE_VALIDATION, provider.chouetteInfo.enableValidation);
                                })
                                .to("log:" + getClass().getName() + "?level=DEBUG&showAll=true&multiline=true")
                                .to("direct:addImportParameters")
                        .end()
                        .end()
                .end()
                .routeId("chouette-import-dataspace");

        from("direct:skipChouetteForGtfsFlexOnly")
                .log(LoggingLevel.INFO, correlation() + "GTFS file only contains GTFS-Flex data: skipping Chouette entirely")
                .to(ROUTE_FARES_GTFS_IMPORT_ANNOUNCE)
                .choice()
                    .when(exchange -> TimetableAction.FILE_ANALYZE.equals(ImportRouteBuilder.getTimeTableAction(exchange)))
                        .process(e -> {
                            TimetableAction action = ImportRouteBuilder.getTimeTableAction(e);
                            JobEvent.providerJobBuilder(e)
                                    .timetableAction(action)
                                    .state(State.OK)
                                    .description("GTFS-Flex only: there is no standard data to analyse or import into Chouette; only Uttu imports are supported.")
                                    .build();
                        })
                        .to(ROUTE_UPDATE_STATUS)
                .end()
                .choice()
                    .when(e -> {
                        String worklow = e.getIn().getHeader(WORKLOW, String.class);
                        return TimetableAction.FILE_ANALYZE.equals(ImportRouteBuilder.getTimeTableAction(e))
                                && worklow != null
                                && (worklow.equals("IMPORT") || worklow.equals("VALIDATION") || worklow.equals("EXPORT"));
                    })
                        .to(ROUTE_ANALYS_RUNNING)
                    .otherwise()
                        .to("direct:triggerUttuGtfsFlexImportIfNeeded")
                .end()
                .routeId("chouette-import-skip-gtfs-flex-only");

        from("direct:triggerUttuGtfsFlexImportIfNeeded")
                .choice()
                    .when(and(
                        header(GTFS_FLEX_FILE).isNotNull(),
                        header(ALLOW_GTFS_FLEX).isEqualTo("true"),
                        exchange -> TimetableAction.IMPORT.equals(ImportRouteBuilder.getTimeTableAction(exchange))
                    ))
                        .process(e -> {
                            e.getIn().setHeader(OKINA_REFERENTIAL,
                                getProviderRepository().getProvider(e.getIn().getHeader(PROVIDER_ID, Long.class)).chouetteInfo.referential);})
                        .log(LoggingLevel.INFO, correlation() + "Chouette import validated (level 1): triggering Uttu GTFS-Flex import")
                        .wireTap("jms:queue:GtfsFlexUttuPredefinedImport")
                .end()
                .routeId("chouette-import-trigger-uttu-gtfs-flex");


        from("direct:addImportParameters")
                .process(e -> {
                    String fileName = e.getIn().getHeader(FILE_NAME, String.class);
                    String fileType = e.getIn().getHeader(FILE_TYPE, String.class);
                    Long providerId = e.getIn().getHeader(PROVIDER_ID, Long.class);
                    String splitCharacter = e.getIn().getHeader(SPLIT_CHARACTER, String.class);
                    String routeMergeStr = e.getIn().getHeader(ROUTE_MERGE, String.class);
                    boolean routeMerge = !StringUtils.isEmpty(routeMergeStr) && Boolean.parseBoolean(routeMergeStr);

                    String overwriteLineInformationStr = e.getIn().getHeader(OVERWRITE_LINE_INFORMATION, String.class);
                    boolean overwriteLineInformation = !StringUtils.isEmpty(overwriteLineInformationStr) && Boolean.parseBoolean(overwriteLineInformationStr);

                    String cleanMode = e.getIn().getHeader(CLEAN_MODE, String.class);

                    String generateMapMatchingStr = e.getIn().getHeader(GENERATE_MAP_MATCHING, String.class);
                    ImportGenerateMapMatching generateMapMatching = ImportGenerateMapMatching.NONE;
                    if (StringUtils.isNotBlank(generateMapMatchingStr)){
                        generateMapMatching = ImportGenerateMapMatching.valueOf(generateMapMatchingStr);
                    }

                    String routesReorgStr = e.getIn().getHeader(ROUTES_REORGANIZATION, String.class);
                    boolean routesReorg = !StringUtils.isEmpty(routesReorgStr) && Boolean.parseBoolean(routesReorgStr);

                    String routeSortOrderStr = e.getIn().getHeader(ROUTE_SORT_ORDER, String.class);
                    boolean routeSortOrder = !StringUtils.isEmpty(routeSortOrderStr) && Boolean.parseBoolean(routeSortOrderStr);

                    String netexImportLayoutsStr = e.getIn().getHeader(NETEX_IMPORT_LAYOUTS, String.class);
                    boolean netexImportLayouts = !StringUtils.isEmpty(netexImportLayoutsStr) && Boolean.parseBoolean(netexImportLayoutsStr);

                    String netexImportColorsStr = e.getIn().getHeader(NETEX_IMPORT_COLORS, String.class);
                    boolean netexImportColors = !StringUtils.isEmpty(netexImportColorsStr) && Boolean.parseBoolean(netexImportColorsStr);

                    String keepBoardingAlightingPossibilityStr = e.getIn().getHeader(KEEP_BOARDING_ALIGHTING_POSSIBILITY, String.class);
                    boolean keepBoardingAlightingPossibility = !StringUtils.isEmpty(keepBoardingAlightingPossibilityStr) && Boolean.parseBoolean(keepBoardingAlightingPossibilityStr);

                    String keepStopGeolocalisationStr = e.getIn().getHeader(KEEP_STOP_GEOLOCALISATION, String.class);
                    boolean keepStopGeolocalisation = !StringUtils.isEmpty(keepStopGeolocalisationStr) && Boolean.parseBoolean(keepStopGeolocalisationStr);


                    String keepStopNamestr = e.getIn().getHeader(KEEP_STOP_NAMES, String.class);
                    boolean keepStopNames = !StringUtils.isEmpty(keepStopNamestr) && Boolean.parseBoolean(keepStopNamestr);

                    String importShapesFileStr = e.getIn().getHeader(IMPORT_SHAPES_FILE, String.class);
                    boolean importShapesFile = !StringUtils.isEmpty(importShapesFileStr) && Boolean.parseBoolean(importShapesFileStr);

                    String updateStopAccessStr = e.getIn().getHeader(UPDATE_STOP_ACCESSIBILITY, String.class);
                    boolean updateStopAccess = !StringUtils.isEmpty(updateStopAccessStr) && Boolean.parseBoolean(updateStopAccessStr);

                    String railUICProcessingStr = e.getIn().getHeader(RAIL_UIC_PROCESSING, String.class);
                    boolean railUICProcessing = !StringUtils.isEmpty(railUICProcessingStr) && Boolean.parseBoolean(railUICProcessingStr);

                    String commercialPointIdPrefixToRemove = e.getIn().getHeader(COMMERCIAL_POINT_ID_PREFIX_TO_REMOVE, String.class);
                    String quayPrefixToRemove = e.getIn().getHeader(QUAY_ID_PREFIX_TO_REMOVE, String.class);
                    String stopAreaPrefixToRemove = e.getIn().getHeader(STOP_AREA_PREFIX_TO_REMOVE, String.class);
                    String areaCentroidPrefixToRemove = e.getIn().getHeader(AREA_CENTROID_PREFIX_TO_REMOVE, String.class);
                    String linePrefixToRemove = e.getIn().getHeader(LINE_PREFIX_TO_REMOVE, String.class);
                    String importTargetRoutes = e.getIn().getHeader(IMPORT_TARGET_ROUTES, String.class);

                    String user = e.getIn().getHeader(USER, String.class);
                    String description = e.getIn().getHeader(DESCRIPTION, String.class);
                    IdParameters idParams = new IdParameters();
                    idParams.setQuayIdPrefixToRemove(quayPrefixToRemove);
                    idParams.setLinePrefixToRemove(linePrefixToRemove);

                    boolean isAnalyzeJob = e.getIn().getHeader(ANALYZE_ACTION, Boolean.class) != null && e.getIn().getHeader(ANALYZE_ACTION, Boolean.class);

                    String ignoreCommercialPointsStr = e.getIn().getHeader(IGNORE_COMMERCIAL_POINTS, String.class);
                    boolean ignoreCommercialPoints = !StringUtils.isEmpty(ignoreCommercialPointsStr) && Boolean.parseBoolean(ignoreCommercialPointsStr);


                    String removeParentStationStr = e.getIn().getHeader(REMOVE_PARENT_STATIONS, String.class);
                    boolean removeParentStations = !StringUtils.isEmpty(removeParentStationStr) && Boolean.parseBoolean(removeParentStationStr);

                    Long distanceGeolocation = e.getIn().getHeader(DISTANCE_GEOLOCATION, Long.class);

                    if (StringUtils.isNotEmpty(commercialPointIdPrefixToRemove)) {
                        idParams.setCommercialPointIdPrefixToRemove(commercialPointIdPrefixToRemove);
                    } else {
                        idParams.setStopAreaPrefixToRemove(stopAreaPrefixToRemove);
                        idParams.setAreaCentroidPrefixToRemove(areaCentroidPrefixToRemove);
                    }

                    String allowNonStandardGtfsRawStr = e.getIn().getHeader(ALLOW_NON_STANDARD_GTFS, String.class);
                    boolean allowNonStandardGtfs = BooleanUtils.toBoolean(allowNonStandardGtfsRawStr);

                    String fillMissingStopName = e.getIn().getHeader(FILL_MISSING_STOP_NAME, String.class);
                    String fillMissingCoordinates = e.getIn().getHeader(FILL_MISSING_COORDINATES, String.class);

                    RawImportParameters rawImportParameters = new RawImportParameters();
                    String importModeStr = e.getIn().getHeader(IMPORT_MODE, String.class);

                    if (StringUtils.isNotEmpty(importModeStr)) {
                        ImportMode importMode = ImportMode.valueOf(importModeStr);
                        rawImportParameters.setImportMode(importMode);
                    }

                    boolean useTargetNetwork = BooleanUtils.isTrue(e.getIn().getHeader(USE_TARGET_NETWORK, Boolean.class));
                    String targetNetwork = e.getIn().getHeader(TARGET_NETWORK, String.class);

                    boolean renameRoutesAfterMerge = BooleanUtils.isTrue(e.getIn().getHeader(RENAME_ROUTES_AFTER_MERGE, Boolean.class));

                    String importFareFilesStr = e.getIn().getHeader(IMPORT_FARE_FILES, String.class);
                    boolean importFareFiles = !StringUtils.isEmpty(importFareFilesStr) && Boolean.parseBoolean(importFareFilesStr);

                    boolean recomputeStopPlacesLocation = BooleanUtils.isTrue(e.getIn().getHeader(RECOMPUTE_STOP_PLACES_LOCATION, Boolean.class));

                    String allowGtfsFlexStr = e.getIn().getHeader(ALLOW_GTFS_FLEX, String.class);
                    boolean allowGtfsFlex = !StringUtils.isEmpty(allowGtfsFlexStr) && Boolean.parseBoolean(allowGtfsFlexStr);

                    String externalRefField = e.getIn().getHeader(EXTERNAL_REF_FIELD, String.class);
                    String routeExternalRefField = e.getIn().getHeader(ROUTE_EXTERNAL_REF_FIELD, String.class);
                    String driverControllerCodeField = e.getIn().getHeader(DRIVER_CONTROLLER_CODE_FIELD, String.class);

                    rawImportParameters.setFileName(fileName);
                    rawImportParameters.setFileType(fileType);
                    rawImportParameters.setProviderId(providerId);
                    rawImportParameters.setUser(user);
                    rawImportParameters.setDescription(description);
                    rawImportParameters.setRouteMerge(routeMerge);
                    rawImportParameters.setGenerateMapMatching(generateMapMatching);
                    rawImportParameters.setRoutesReorganization(routesReorg);
                    rawImportParameters.setRouteSortOrder(routeSortOrder);
                    rawImportParameters.setNetexImportLayouts(netexImportLayouts);
                    rawImportParameters.setNetexImportColors(netexImportColors);
                    rawImportParameters.setSplitCharacter(splitCharacter);
                    rawImportParameters.setIdParameters(idParams);
                    rawImportParameters.setCleanMode(cleanMode);
                    rawImportParameters.setIgnoreCommercialPoints(ignoreCommercialPoints);
                    rawImportParameters.setAnalyzeJob(isAnalyzeJob);
                    rawImportParameters.setKeepBoardingAlighting(keepBoardingAlightingPossibility);
                    rawImportParameters.setKeepStopGeolocalisation(keepStopGeolocalisation);
                    rawImportParameters.setKeepStopNames(keepStopNames);
                    rawImportParameters.setRemoveParentStations(removeParentStations);
                    rawImportParameters.setImportShapesFile(importShapesFile);
                    rawImportParameters.setUpdateStopAccess(updateStopAccess);
                    rawImportParameters.setRailUICprocessing(railUICProcessing);
                    rawImportParameters.setDistanceGeolocation(distanceGeolocation);
                    rawImportParameters.setUseTargetNetwork(useTargetNetwork);
                    rawImportParameters.setTargetNetwork(targetNetwork);
                    rawImportParameters.setRenameRoutesAfterMerge(renameRoutesAfterMerge);
                    rawImportParameters.setImportFareFiles(importFareFiles);
                    rawImportParameters.setRecomputeStopPlacesLocation(recomputeStopPlacesLocation);
                    rawImportParameters.setImportTargetRoutes(importTargetRoutes);
                    rawImportParameters.setAllowNonStandardGtfs(allowNonStandardGtfs);
                    rawImportParameters.setFillMissingStopName(fillMissingStopName);
                    rawImportParameters.setFillMissingCoordinates(fillMissingCoordinates);
                    rawImportParameters.setOverwriteLineInformation(overwriteLineInformation);
                    rawImportParameters.setAllowGtfsFlex(allowGtfsFlex);
                    rawImportParameters.setExternalRefField(externalRefField);
                    rawImportParameters.setRouteExternalRefField(routeExternalRefField);
                    rawImportParameters.setDriverControllerCodeField(driverControllerCodeField);
                    e.getIn().setHeader(JSON_PART, getStringImportParameters(rawImportParameters));
                    userActionsLoggingService.recordUserAction(e);
                }) //Using header to addToExchange json data
                .log(LoggingLevel.DEBUG, correlation() + "import parameters: " + header(JSON_PART))
                .to("direct:sendImportJobRequest")
                .routeId("chouette-import-addToExchange-parameters");

        from("direct:sendImportJobRequest")
                .log(LoggingLevel.DEBUG, correlation() + "Creating multipart request")
                .process(this::toImportMultipart)
                .setHeader(Exchange.CONTENT_TYPE, constant("multipart/form-data"))
                .to("log:" + getClass().getName() + "?level=DEBUG&showAll=true&multiline=true")
                .log(LoggingLevel.INFO, "chouetteUrl: " + chouetteUrl)
                .choice()
                    .when(simple("${header." + ANALYZE_ACTION + "}"))
                        .setProperty(CHOUETTE_URL, simple(chouetteUrl + "/chouette_iev/referentials/${header." + CHOUETTE_REFERENTIAL + "}/analyzeFile/${header." + FILE_TYPE + ".toLowerCase()}"))
                    .otherwise()
                        .setProperty(CHOUETTE_URL, simple(chouetteUrl + "/chouette_iev/referentials/${header." + CHOUETTE_REFERENTIAL + "}/importer/${header." + FILE_TYPE + ".toLowerCase()}"))
                    .end()
                .log(LoggingLevel.DEBUG, correlation() + "Calling Chouette with URL: ${exchangeProperty.chouette_url}")
                .setHeader(Exchange.HTTP_METHOD, constant(HttpMethods.POST))
                // Attempt to retrigger delivery in case of errors
                .toD("${exchangeProperty.chouette_url}")
                .to("log:" + getClass().getName() + "?level=DEBUG&showAll=true&multiline=true")
                .process(e -> {
                    e.getIn().setHeader(JOB_STATUS_URL, getHttp4(e.getIn().getHeader("Location", String.class)));
                    e.getIn().setHeader(JOB_ID, getLastPathElementOfUrl(e.getIn().getHeader("Location", String.class)));
                })
                .setHeader(JOB_STATUS_ROUTING_DESTINATION, constant("direct:processImportResult"))
                .choice()
                    .when(simple("${header." + ANALYZE_ACTION + "}"))
                        .setHeader(JOB_STATUS_JOB_TYPE, constant(TimetableAction.FILE_ANALYZE.name()))
                    .otherwise()
                        .setHeader(JOB_STATUS_JOB_TYPE, constant(TimetableAction.IMPORT.name()))
                    .end()
                .removeHeader("loopCounter")
                .to("jms:queue:ChouettePollStatusQueue")
                .routeId("chouette-send-import-job");


        from("direct:processImportResult")
                .to("log:" + getClass().getName() + "?level=DEBUG&showAll=true&multiline=true")
                .setBody(constant(""))
                .choice()
                    .when(and(constant("true").isEqualTo(header(ANALYZE_ACTION)), simple("${header.action_report_result} == 'OK' && ${header.validation_report_result} == 'OK'")))
                    .to("direct:proceedAnalyseResult")
                .otherwise()
                    .to("direct:proceedResult")
                .end()
                .to(ROUTE_UPDATE_STATUS)
                .wireTap(ROUTE_FARES_GTFS_IMPORT_TRACK_CHOUETTE_IMPORT)
                .routeId("chouette-process-import-status");

        // Check that no other import jobs in status SCHEDULED exists for this referential. If so, do not trigger export
        from(ROUTE_CHECK_SCHEDULED_JOBS_BEFORE_TRIGGERING_NEXT_ACTION)
                .setProperty("job_status_url", simple(chouetteUrl + "/chouette_iev/referentials/${header." + CHOUETTE_REFERENTIAL + "}/jobs?timetableAction=importer&status=SCHEDULED&status=STARTED"))
                .toD("${exchangeProperty.job_status_url}")
                .choice()
                    .when().jsonpath("$.*[?(@.status == 'SCHEDULED')].status")
                        .log(LoggingLevel.INFO, correlation() + "Import and validation ok, skipping next step as there are more import jobs active")
                    .otherwise()
                        .log(LoggingLevel.INFO, correlation() + "Import and validation ok, triggering next step.")
                        .setBody(constant(""))
                        .to("log:" + getClass().getName() + "?level=DEBUG&showAll=true&multiline=true")
                        .choice()
                            .when(constant("true").isEqualTo(header(ENABLE_VALIDATION)))
                                .log(LoggingLevel.INFO, correlation() + "Import ok, triggering validation")
                                .setHeader(JOB_STATUS_JOB_VALIDATION_LEVEL, constant(TimetableAction.VALIDATION_LEVEL_1.name()))
                                .to("jms:queue:ChouetteValidationQueue")
                            .when(method(getClass(), "isValidationExportScheduled").isEqualTo(true))
                                .log(LoggingLevel.INFO, correlation() + "Import ok, validation and export are scheduled, stopping here")
                            .when(method(getClass(), "shouldTransferData").isEqualTo(true))
                                .log(LoggingLevel.INFO, correlation() + "Import ok, transfering data to next dataspace")
                                .to("jms:queue:ChouetteTransferExportQueue")
                            .when(method(getClass(), "isAutoTransferData").isEqualTo(true))
                                .log(LoggingLevel.INFO, correlation() + "Import ok, triggering export")
                                .to(ROUTE_CHOUETTE_EXPORT_NETEX_QUEUE)
                        .end()
                .end()
                .routeId("chouette-process-job-list-after-import");

        from("direct:proceedAnalyseResult")
                .routeId("proceedAnalyseResult")
                .process(this::addAnalysisResultToExchange)
                .choice()
                    .when(header("isLaunchable").isEqualTo(true))
                        .to(ROUTE_ANALYSIS_OK)
                    .otherwise()
                        .to(ROUTE_ANALYSIS_ERROR)
                .endChoice()
                .end();

        from(ROUTE_ANALYSIS_OK)
            .log(LoggingLevel.INFO, correlation() + "File analysis completed successfully")
            .process(e-> {
                JobEvent.providerJobBuilder(e).timetableAction(ImportRouteBuilder.getTimeTableAction(e)).state(State.OK).build();
                if(e.getIn().getHeader(WORKLOW, String.class) != null && e.getIn().getHeader(WORKLOW, String.class).equals("ANALYZE")) {
                    createMail.createMail(e, null, ImportRouteBuilder.getTimeTableAction(e), true);
                }
            })
            .choice()
                .when(e -> e.getIn().getHeader(WORKLOW, String.class) != null &&
                        (e.getIn().getHeader(WORKLOW, String.class).equals("IMPORT") ||
                                e.getIn().getHeader(WORKLOW, String.class).equals("VALIDATION") ||
                                e.getIn().getHeader(WORKLOW, String.class).equals("EXPORT")))
                .to(ROUTE_ANALYS_RUNNING);

        from(ROUTE_ANALYS_RUNNING)
            .process(e -> e.getIn().setHeader(ANALYZE_ACTION, false))
            .to("jms:queue:ChouetteImportQueue");

        from(ROUTE_ANALYSIS_ERROR)
            .log(LoggingLevel.ERROR, correlation() + "File analysis found a major issue. Cannot launch import")
            .process(e -> {
                JobEvent.providerJobBuilder(e).timetableAction(ImportRouteBuilder.getTimeTableAction(e)).state(State.FAILED).build();
                if (e.getIn().getHeader(WORKLOW, String.class) != null) {
                    createMail.createMail(e, null, ImportRouteBuilder.getTimeTableAction(e), false);
                }
            });

        from("direct:proceedResult")
                .routeId("proceedResult")
                //import ok
                .choice()
                    .when(and(constant("false").isEqualTo(header(ENABLE_VALIDATION)), simple("${header.action_report_result} == 'OK'")))
                        .to(ROUTE_CHECK_SCHEDULED_JOBS_BEFORE_TRIGGERING_NEXT_ACTION)
                        .process(e -> JobEvent.providerJobBuilder(e).timetableAction(ImportRouteBuilder.getTimeTableAction(e)).state(State.OK).build())
                        .to("direct:triggerUttuGtfsFlexImportIfNeeded")
                    //import ok
                    .when(simple("${header.action_report_result} == 'OK' && ${header.validation_report_result} == 'OK'"))
                        .to(ROUTE_CHECK_SCHEDULED_JOBS_BEFORE_TRIGGERING_NEXT_ACTION)
                        .process(e -> JobEvent.providerJobBuilder(e).timetableAction(ImportRouteBuilder.getTimeTableAction(e)).state(State.OK).build())
                    //import ko
                    .when(simple("${header.action_report_result} == 'OK' && ${header.validation_report_result} == 'NOK'"))
                        .log(LoggingLevel.INFO, correlation() + "Import ok but validation failed")
                        .process(e -> {
                            if(TimetableAction.IMPORT.equals(ImportRouteBuilder.getTimeTableAction(e)) && e.getIn().getHeader(IMPORT_CONFIGURATION_ID) != null){
                                ImportRouteBuilder.updateLastTimestamp(e);
                            }
                            JobEvent.providerJobBuilder(e).timetableAction(ImportRouteBuilder.getTimeTableAction(e)).state(State.FAILED).build();
                            if (e.getIn().getHeader(WORKLOW, String.class) != null) {
                                createMail.createMail(e, null, ImportRouteBuilder.getTimeTableAction(e), false);
                            }
                        })
                    //import ko
                    .when(simple("${header.action_report_result} == 'NOK'"))
                        .log(LoggingLevel.WARN, correlation() + "Import not ok")
                        .process(e -> {
                            if(TimetableAction.IMPORT.equals(ImportRouteBuilder.getTimeTableAction(e)) && e.getIn().getHeader(IMPORT_CONFIGURATION_ID) != null){
                                ImportRouteBuilder.updateLastTimestamp(e);
                            }
                            JobEvent.providerJobBuilder(e).timetableAction(ImportRouteBuilder.getTimeTableAction(e)).state(State.FAILED).build();
                            if (e.getIn().getHeader(WORKLOW, String.class) != null) {
                                createMail.createMail(e, null, ImportRouteBuilder.getTimeTableAction(e), false);
                            }

                        })
                    //import ko
                    .otherwise()
                        .log(LoggingLevel.ERROR, correlation() + "Something went wrong on import")
                        .process(e -> {
                            if(TimetableAction.IMPORT.equals(ImportRouteBuilder.getTimeTableAction(e)) && e.getIn().getHeader(IMPORT_CONFIGURATION_ID) != null){
                                ImportRouteBuilder.updateLastTimestamp(e);
                            }
                            JobEvent.providerJobBuilder(e).timetableAction(ImportRouteBuilder.getTimeTableAction(e)).state(State.FAILED).build();
                            if (e.getIn().getHeader(WORKLOW, String.class) != null) {
                                createMail.createMail(e, null, ImportRouteBuilder.getTimeTableAction(e), false);
                            }
                        })
                .end();
    }

    private void addAnalysisResultToExchange(Exchange e) {
        e.getIn().setHeader(IS_LAUNCHABLE, false);
        try {
            String validationReportUrl = e.getIn().getHeader(VALIDATION_REPORT_URL, String.class);
            String analysisReportUrl = validationReportUrl.replace("validation_report.json", "analysis_report.json").replace("http4://", "http://");
            URL urlAnalysisReport = new URL(analysisReportUrl);
            try (InputStream inputStreamUrlInfo = urlAnalysisReport.openStream()) {
            JSONParser jsonParser = new JSONParser();
            JSONObject jsonObject = (JSONObject) jsonParser.parse(new InputStreamReader(inputStreamUrlInfo, StandardCharsets.UTF_8));
            JSONObject report = (JSONObject) jsonObject.get("analyze_report");

            if (report != null) {
                Boolean canLaunchimport = (Boolean) report.get("canLaunchImport");
                if (BooleanUtils.toBoolean(canLaunchimport)) {
                    e.getIn().setHeader(IS_LAUNCHABLE, true);
                }
            }
            }
        } catch (Exception ex) {
            log.error("Unable to recover analysis report {}", ex.getMessage());
        }
    }

    private String getStringImportParameters(RawImportParameters rawImportParameters) {
        rawImportParameters.setProvider(getProviderRepository().getProvider(rawImportParameters.getProviderId()));
        return Parameters.createStringImportParameters(rawImportParameters);
    }
}


