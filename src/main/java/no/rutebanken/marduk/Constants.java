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

package no.rutebanken.marduk;

public class Constants {
    public static final String FILE_TYPE = "RutebankenFileType";
    public static final String FILE_HANDLE = "RutebankenFileHandle";
    public static final String EXPORT_FILE_NAME = "ExportFileName";
    public static final String EXPORT_CONFIGURATION_ID = "ExportConfigurationId";
    public static final String FILE_PARENT_COLLECTION = "RutebankenFileParentCollection";
    public static final String PROVIDER_ID = "RutebankenProviderId";
    public static final String PROVIDER_IDS = "RutebankenProviderIds";
    public static final String ORIGINAL_PROVIDER_ID = "RutebankenOriginalProviderId"; // The original provider id that started this chain of events
    public static final String EXPORT_LINES_IDS = "EXPORT_LINES_IDS";
    public static final String EXPORT_REFERENTIALS_NAMES = "EXPORT_REFERENTIALS_NAMES";
    public static final String EXPORT_START_DATE = "EXPORT_START_DATE";
    public static final String EXPORT_END_DATE = "EXPORT_END_DATE";
    public static final String EXPORT_NAME = "EXPORT_NAME";
    public static final String EXPORT_ATTRIBUTIONS = "EXPORT_ATTRIBUTIONS";
    public static final String EXPORTED_FILENAME = "EXPORTED_FILENAME";
    public static final String EXPORT_ALL_LINES = "EXPORT_ALL_LINES";
    public static final String CURRENT_EXPORT = "CURRENT_EXPORT";
    public static final String STOP_ID_PREFIX = "STOP_ID_PREFIX";
    public static final String LINE_ID_PREFIX = "LINE_ID_PREFIX";
    public static final String ID_FORMAT = "ID_FORMAT";
    public static final String IMPORT_TYPE = "ImportType";
    public static final String SPLIT_CHARACTER = "splitCharacter";
    public static final String ROUTE_MERGE = "routeMerge";
    public static final String CLEAN_MODE = "cleanMode";
    public static final String IGNORE_COMMERCIAL_POINTS = "ignoreCommercialPoints";
    public static final String ANALYSIS_JOB_ID = "analysisJobId";
    public static final String KEEP_BOARDING_ALIGHTING_POSSIBILITY = "keepBoardingAlightingPossibility";
    public static final String KEEP_STOP_GEOLOCALISATION = "keepStopGeolocalisation";
    public static final String KEEP_STOP_NAMES = "keepStopNames";
    public static final String IMPORT_SHAPES_FILE = "importShapesFile";
    public static final String ROUTE_SORT_ORDER = "routeSortOrder";
    public static final String NETEX_IMPORT_LAYOUTS = "netexImportLayouts";
    public static final String NETEX_IMPORT_COLORS = "netexImportColors";
    public static final String USE_TARGET_NETWORK = "useTargetNetwork";
    public static final String TARGET_NETWORK = "targetNetwork";
    public static final String RENAME_ROUTES_AFTER_MERGE = "renameRoutesAfterMerge";
    public static final String IMPORT_FARE_FILES = "importFareFiles";
    public static final String RECOMPUTE_STOP_PLACES_LOCATION = "recomputeStopPlacesLocation";
    public static final String IMPORT_TARGET_ROUTES = "importTargetRoutes";
    public static final String OVERWRITE_LINE_INFORMATION = "overwriteLineInformation";
    public static final String LUG_STATUS = "lugStatus";
    public static final String ALLOW_GTFS_FLEX = "allowGtfsFlex";
    public static final String EXTERNAL_REF_FIELD = "externalRefField";
    public static final String ROUTE_EXTERNAL_REF_FIELD = "routeExternalRefField";
    public static final String DRIVER_CONTROLLER_CODE_FIELD = "driverControllerCodeField";
    public static final String UTTU_IMPORT_STATUS = "uttuImportStatus";
    public static final String UTTU_IMPORT_ERROR = "uttuImportError";
    public static final String UTTU_UNREACHABLE_COUNTER = "uttuUnreachableCounter";
    public static final String GTFS_FLEX_FILE = "gtfsFlexFile";
    public static final String GTFS_FLEX_ONLY = "gtfsFlexOnly";

    public static final String UPDATE_STOP_ACCESSIBILITY = "updateStopAccessibility";

    public static final String RAIL_UIC_PROCESSING = "railUICprocessing";


    public static final String ID_SUFFIX = "ID_SUFFIX";
    public static final String COMMERCIAL_POINT_ID_PREFIX = "COMMERCIAL_POINT_ID_PREFIX";
    public static final String DISCARD_COMMERCIAL_POINTS = "DISCARD_COMMERCIAL_POINTS";
    public static final String GOOGLE_MAPS_COMPATIBILITY = "GOOGLE_MAPS_COMPATIBILITY";
    public static final String USE_EXTENDED_GTFS_ROUTE_TYPES = "USE_EXTENDED_GTFS_ROUTE_TYPES";
    public static final String STOP_AREA_PREFIX_TO_REMOVE = "stopAreaPrefixToRemove";
    public static final String AREA_CENTROID_PREFIX_TO_REMOVE = "areaCentroidPrefixToRemove";
    public static final String MAPPING_LINES_IDS = "MAPPING_LINES_IDS";
    public static final String KEEP_ORIGINAL_ID = "KEEP_ORIGINAL_ID";
    public static final String COMMERCIAL_POINT_ID_PREFIX_TO_REMOVE = "commercialPointIdPrefixToRemove";
    public static final String QUAY_ID_PREFIX_TO_REMOVE = "quayIdPrefixToRemove";
    public static final String LINE_PREFIX_TO_REMOVE = "linePrefixToRemove";
    public static final String REMOVE_PARENT_STATIONS = "removeParentStations";
    public static final String DISTANCE_GEOLOCATION = "distanceGeolocation";
    public static final String IS_SIMULATION_EXPORT = "isSimulationExport";
    public static final String ROLE_EXPORT_SIMULATION = "exportSimulation";
    public static final String EXPORT_SIMULATION_NAME = "exportSimulationName";


    // tag for tiamat exports
    public static final String TIAMAT_STOP_PLACES_EXPORT = "TIAMAT_STOP_PLACES_EXPORT";
    public static final String TIAMAT_POINTS_OF_INTEREST_EXPORT = "TIAMAT_POINTS_OF_INTEREST_EXPORT";
    public static final String TIAMAT_PARKINGS_EXPORT = "TIAMAT_PARKINGS_EXPORT";

    // fare exports
    public static final String FARE_NETEX_EXPORT = "FARE_NETEX_EXPORT";

    // (providerId can change during the process when transferring data from one referential to another
    public static final String CORRELATION_ID = "RutebankenCorrelationId";
    public static final String CHOUETTE_REFERENTIAL = "RutebankenChouetteReferential";
    public static final String FARES_INCLUDED_HEADER = "faresIncluded";
    public static final String FLEX_INCLUDED_HEADER = "includeFlex";
    public static final String FARES_EXPORT_STATUS = "faresExportStatus";
    public static final String FARES_GTFS_IMPORT_FOLDER = "faresGtfsImportFolder";
    public static final String FARES_GTFS_IMPORT_PROVIDER = "faresGtfsImportProvider";
    public static final String FARES_GTFS_IMPORT_STARTED = "faresGtfsImportStarted";
    public static final String FARES_GTFS_IMPORT_EXPECTED = "faresGtfsImportExpected";
    public static final String FARES_GTFS_IMPORT_UNREACHABLE_COUNTER = "faresUnreachableCounter";
    public static final int FARES_GTFS_IMPORT_MAX_LOOKUP_RETRIES = 10;
    public static final String FLEX_EXPORT_STATUS = "FlexExportStatus";
    public static final String FARES_DIRECTORY = "faresDirectory";
    public static final String JSON_PART = "RutebankenJsonPart";
    public static final String FILE_NAME = "RutebankenFileName";
    public static final String USER = "RutebankenUser";
    public static final String DESCRIPTION = "RutebankenDescription";
    public static final String NO_GTFS_EXPORT = "RutebankenNoGtfsExport";
    public static final String NETEX_EXPORT_GLOBAL = "RutebankenNetexExportGlobal";
    public static final String GTFS_EXPORT_GLOBAL = "RutebankenGtfsExportGlobal";
    public static final String IMPORT = "RutebankenImport";
    public static final String SERVICE_JOURNEY_IN_TRIP_OBJECT_NAME = "ServiceJourneyInTripObjectName";

    public static final String CURRENT_AGGREGATED_GTFS_FILENAME = "aggregated-gtfs.zip";
    public static final String CURRENT_AGGREGATED_NETEX_FILENAME = "aggregated-netex.zip";
    public static final String CURRENT_AGGREGATED_CONCERTO_FILENAME = "concerto.csv";

    public static final String ENABLE_VALIDATION = "RutebankenEnableValidation";
    public static final String FILE_SKIP_STATUS_UPDATE_FOR_DUPLICATES = "RutebankenSkipStatusUpdateForDuplicateFiles";

    public static final String BLOBSTORE_PATH_INBOUND = "inbound/received/";
    public static final String BLOBSTORE_PATH_OUTBOUND = "outbound/";

    public static final String JOB_STATUS_URL = "RutebankenJobStatusURL";
    public static final String JOB_ID = "RutebankenJobId";
    public static final String JOB_STATUS_ROUTING_DESTINATION = "RutebankenJobStatusRoutingDestination";
    public static final String JOB_STATUS_JOB_TYPE = "RutebankenJobStatusType";
    public static final String JOB_STATUS_JOB_VALIDATION_LEVEL = "RutebankenJobStatusValidationLevel";
    public static final String JOB_OPERATORS = "JobOperators";

    public static final String JOB_ACTION = "RutebankenJobAction";

    public static final String BLOBSTORE_MAKE_BLOB_PUBLIC = "RutebankenBlobstoreMakeBlobPublic";

    public static final String SINGLETON_ROUTE_DEFINITION_GROUP_NAME = "RutebankenSingletonRouteDefinitionGroup";

    public static final String FOLDER_NAME = "RutebankenFolderName";
    public static final String SYSTEM_STATUS = "RutebankenSystemStatus";

    public static final String ETCD_KEY = "RutebankenEtcdKey";

    public static final String ET_CLIENT_NAME_HEADER = "ET-Client-Name";
    public static final String ET_CLIENT_ID_HEADER = "ET-Client-ID";

    public static final String PROVIDER_BLACK_LIST = "RutebankenProviderBlackList";
    public static final String PROVIDER_WHITE_LIST = "RutebankenProviderWhiteList";
    public static final String TRANSFORMATION_ROUTING_DESTINATION = "RutebankenTransformationRoutingDestination";

    public static final String TIME_ZONE = "Europe/Paris";

    public static final String OKINA_REFERENTIAL = "x-okina-referential";

    public static final String NOTIFICATION_URL = "NotificationUrl";

    public static final String IMPORT_CONFIGURATION_SCHEDULER = "importConfigurationScheduler";
    public static final String VALIDATION_EXPORT_SCHEDULER = "validationExportScheduler";

    public static final String ANALYZE_ACTION = "Analyze";

    public static final String IS_LAUNCHABLE = "isLaunchable";

    public static final String VALIDATION_REPORT_URL = "validation_report_url";

    public static final String IMPORT_MODE = "ImportMode";

    public static final String MOBIITI_TECHNIQUE = "mobiiti_technique";
    public static final String MERGED_NETEX_ROOT_DIR = "mobiiti_technique/netex/merged";
    public static final String MERGED_NETEX_STOPS_ROOT_DIR = "mobiiti_technique/netex_stops";
    public static final String MERGED_NETEX_POI_ROOT_DIR = "mobiiti_technique/netex_poi";
    public static final String MERGED_NETEX_PARKINGS_ROOT_DIR = "mobiiti_technique/netex_parkings";
    public static final String MISSING_EXPORTS = "missingExports";

    public static final String IMPORT_CONFIGURATION_ID = "importConfigurationId";
    public static final String FORCE_IMPORT = "forceImport";
    public static final String IMPORT_CONFIGURATION = "importConfiguration";
    public static final String IS_ACTIVE = "isActive";
    public static final String WORKLOW = "worklow";
    public static final String RECIPIENTS = "recipients";
    public static final String MULTIPLE_EXPORT = "multipleExport";
    public static final String GENERATE_MAP_MATCHING = "generateMapMatching";

    public static final String ROUTES_REORGANIZATION = "routesReorganization";

    public static final String EXPORT_FROM_TIAMAT = "exportFromTiamat";
    public static final String EXPORT_FROM_FARES = "exportFromFares";
    public static final String FARES_EXPORT_FILENAME = "faresExportFilename";
    public static final String FARES_EXPORT_SUBFOLDER = "faresExportSubFolder";
    public static final String NETEX_EXPORT_GLOBAL_OK = "netexExportGlobalOk";
    public static final String GTFS_EXPORT_GLOBAL_OK = "gtfsExportGlobalOk";

    public static final String EXPORT_GLOBAL_NETEX_ZIP = "export_global_netex.zip";
    public static final String EXPORT_GLOBAL_GTFS_ZIP = "export_global_gtfs.zip";

    public static final String POST_PROCESS = "postProcess";
    public static final String POST_PROCESS_FAILED = "POST_PROCESS_FAILED";
    public static final String POST_PROCESS_ERROR_MESSAGE = "POST_PROCESS_ERROR_MESSAGE";
    public static final String POST_PROCESS_EXPORT_TYPE = "JobType";
    public static final String TIAMAT_POST_PROCESS_STATUS_QUEUE = "TiamatPostProcessStatusQueue";

    public static final String EXPORT_TO_CONSUMER_STATUS = "exportToConsumerStatus";
    public static final String EXPORT_TO_CONSUMER_DATA = "exportToConsumerDATA";
    public static final String CONTINUE_IMPORT = "continueImport";

    public static final String STOP_OPERATORS_POST_PROCESS_NAME = "STOP_OPERATORS";

    public static final String SUB_FOLDER = "subFolder";

    public static final String AGENCY_ID = "agencyId";
    public static final String AGENCY_NAME = "agencyName";
    public static final String AGENCY_URL = "agencyURL";
    public static final String AGENCY_TIMEZONE = "agencyTimezone";
    public static final String AGENCY_LANG = "agencyLang";
    public static final String EXPORT_ACTION = "exportAction";

    public static final String ORIGINAL_JOB = "originalJob";

    public static final String EXPORT_GENERATED_MISSING_QUAYS = "exportGeneratedMissingQuays";
    public static final String EXPORT_EXTERNAL_IDS = "exportExternalIds";
    public static final String GENERATE_EXPORT_DIFF = "generateExportDiff";
    public static final String HAS_POST_PROCESS = "hasPostProcess";

    public static final String ALLOW_NON_STANDARD_GTFS = "allowNonStandardGtfs";
    public static final String FILL_MISSING_STOP_NAME = "fillMissingStopName";
    public static final String FILL_MISSING_COORDINATES = "fillMissingCoordinates";

    public static final String CLEAN_INPUT_NETEX_ZIP = "cleanInputNetexZip";
    public static final String INPUT_OFFER_ZIP_FILE_PATH = "inputOfferZipFilePath";

    public static final String UTTU_JOB_ID = "UttuJobId";

    public static final String TH_SM_ORIGIN = "ThSmOrigin";
    public static final String TH_SM_GENERATION_ID = "ThSmGenerationId";
    public static final String TH_SM_LAST_POLL_ERROR = "ThSmLastPollError";
    public static final String LOOP_COUNTER = "loopCounter";
}

