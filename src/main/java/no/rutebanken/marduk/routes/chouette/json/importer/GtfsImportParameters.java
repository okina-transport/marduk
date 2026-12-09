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

package no.rutebanken.marduk.routes.chouette.json.importer;

import com.fasterxml.jackson.annotation.JsonProperty;
import no.rutebanken.marduk.domain.ChouetteInfo;
import no.rutebanken.marduk.routes.chouette.json.ChouetteJobParameters;

public class GtfsImportParameters extends ChouetteJobParameters {

    public Parameters parameters;

    static class Parameters {

        @JsonProperty("gtfs-import")
        public Gtfs gtfsImport;

    }

    static class Gtfs extends AbstractImportParameters {

        @JsonProperty("object_id_prefix")
        public String objectIdPrefix;

        @JsonProperty("split_id_on_dot")
        private String splitIdOnDot = "0";

        @JsonProperty("max_distance_for_commercial")
        public String maxDistanceForCommercial = "10";

        @JsonProperty("ignore_last_word")
        public String ignoreLastWord = "0";

        @JsonProperty("ignore_end_chars")
        public String ignoreEndChars = "0";

        @JsonProperty("max_distance_for_connection_link")
        public String maxDistanceForConnectionLink = "0";

        @JsonProperty("route_type_id_scheme")
        public String routeTypeIdScheme = "any";

        @JsonProperty("parse_connection_links")
        public Boolean parseConnectionLinks = true;

        @JsonProperty("route_merge")
        public Boolean routeMerge = false;

        @JsonProperty("split_character")
        public String splitCharacter = "";

        @JsonProperty("commercial_point_prefix_to_remove")
        public String commercialPointIdPrefixToRemove = "";

        @JsonProperty("quay_id_prefix_to_remove")
        public String quayIdPrefixToRemove = "";

        @JsonProperty("line_prefix_to_remove")
        public String linePrefixToRemove = "";

        @JsonProperty("import_shapes_file")
        public Boolean importShapesFile = true;

        @JsonProperty("update_stop_accessibility")
        public Boolean updateStopAccess = false;

        @JsonProperty("rail_uic_processing")
        public Boolean railUICprocessing = false;

        @JsonProperty("distance_geolocation")
        public Long distanceGeolocation = 200L;

        @JsonProperty("route_sort_order")
        public Boolean routeSortOrder = false;

        @JsonProperty("use_target_network")
        public Boolean useTargetNetwork = false;

        @JsonProperty("target_network")
        public String targetNetwork;

        @JsonProperty("rename_routes_after_merge")
        public Boolean renameRoutesAfterMerge;

        @JsonProperty("import_fare_files")
        public Boolean importFareFiles;

        @JsonProperty("import_target_routes")
        public String importTargetRoutes;

        @JsonProperty("allow_non_standard_gtfs")
        private boolean allowNonStandardGtfs = false;

        @JsonProperty("fill_missing_stop_name")
        private String fillMissingStopName = "";

        @JsonProperty("fill_missing_coordinates")
        private String fillMissingCoordinates = "";

        @JsonProperty("overwrite_line_information")
        private Boolean overwriteLineInformation = false;

        @JsonProperty("allow_gtfs_flex")
        private boolean allowGtfsFlex = false;

        @JsonProperty("external_ref_field")
        private String externalRefField = null;

        @JsonProperty("route_external_ref_field")
        private String routeExternalRefField = null;

        @JsonProperty("driver_controller_code_field")
        private String driverControllerCodeField = null;
    }

    public static GtfsImportParameters create(RawImportParameters rawImportParameters) {

        Gtfs gtfsImport = new Gtfs();
        ChouetteInfo chouetteInfo = rawImportParameters.getProvider().chouetteInfo;

        gtfsImport.name = rawImportParameters.getFileName();
        gtfsImport.objectIdPrefix = chouetteInfo.xmlns;
        gtfsImport.referentialName = rawImportParameters.getProvider().name;
        gtfsImport.organisationName = chouetteInfo.organisation;
        gtfsImport.userName = rawImportParameters.getUser();
        gtfsImport.description = rawImportParameters.getDescription();
        gtfsImport.cleanMode = rawImportParameters.getCleanMode();
        gtfsImport.stopAreaRemoteIdMapping = chouetteInfo.enableStopPlaceIdMapping;
        gtfsImport.generateMissingRouteSectionsForModes = chouetteInfo.generateMissingServiceLinksForModes;
        if (chouetteInfo.allowCreateMissingStopPlace && !rawImportParameters.isAnalyzeJob()) {
            gtfsImport.stopAreaImportMode = AbstractImportParameters.StopAreaImportMode.CREATE_NEW;
        } else {
            gtfsImport.stopAreaImportMode = AbstractImportParameters.StopAreaImportMode.READ_ONLY;
        }
        gtfsImport.routeMerge = rawImportParameters.isRouteMerge();
        gtfsImport.generateMapMatching = rawImportParameters.getGenerateMapMatching();
        gtfsImport.routesReorganization = rawImportParameters.isRoutesReorganization();
        gtfsImport.routeSortOrder = rawImportParameters.isRouteSortOrder();
        gtfsImport.splitCharacter = rawImportParameters.getSplitCharacter();
        gtfsImport.commercialPointIdPrefixToRemove = rawImportParameters.getIdParameters().getCommercialPointIdPrefixToRemove();
        gtfsImport.quayIdPrefixToRemove = rawImportParameters.getIdParameters().getQuayIdPrefixToRemove();
        gtfsImport.linePrefixToRemove = rawImportParameters.getIdParameters().getLinePrefixToRemove();
        gtfsImport.keepBoardingAlighting = rawImportParameters.isKeepBoardingAlighting();
        gtfsImport.keepStopGeolocalisation = rawImportParameters.isKeepStopGeolocalisation();
        gtfsImport.keepStopNames = rawImportParameters.isKeepStopNames();
        gtfsImport.importShapesFile = rawImportParameters.isImportShapesFile();
        gtfsImport.overwriteLineInformation = rawImportParameters.isOverwriteLineInformation();
        Parameters parameters = new Parameters();
        parameters.gtfsImport = gtfsImport;
        GtfsImportParameters gtfsImportParameters = new GtfsImportParameters();
        gtfsImportParameters.parameters = parameters;
        gtfsImportParameters.enableValidation = chouetteInfo.enableValidation;
        gtfsImport.removeParentStations = rawImportParameters.isRemoveParentStations();
        gtfsImport.updateStopAccess = rawImportParameters.isUpdateStopAccess();
        gtfsImport.railUICprocessing = rawImportParameters.isRailUICprocessing();
        gtfsImport.distanceGeolocation = rawImportParameters.getDistanceGeolocation();
        gtfsImport.useTargetNetwork = rawImportParameters.isUseTargetNetwork();
        gtfsImport.targetNetwork = rawImportParameters.getTargetNetwork();
        gtfsImport.renameRoutesAfterMerge = rawImportParameters.isRenameRoutesAfterMerge();
        gtfsImport.importFareFiles = rawImportParameters.isImportFareFiles();
        gtfsImport.recomputeStopPlacesLocation = rawImportParameters.isRecomputeStopPlacesLocation();
        gtfsImport.importTargetRoutes = rawImportParameters.getImportTargetRoutes();
        gtfsImport.allowNonStandardGtfs = rawImportParameters.isNonStandardGtfsAllowed();
        gtfsImport.fillMissingStopName = rawImportParameters.getFillMissingStopName();
        gtfsImport.fillMissingCoordinates = rawImportParameters.getFillMissingCoordinates();
        gtfsImport.allowGtfsFlex = rawImportParameters.isAllowGtfsFlex();
        gtfsImport.externalRefField = rawImportParameters.getExternalRefField();
        gtfsImport.routeExternalRefField = rawImportParameters.getRouteExternalRefField();
        gtfsImport.driverControllerCodeField = rawImportParameters.getDriverControllerCodeField();

        return gtfsImportParameters;
    }


}
