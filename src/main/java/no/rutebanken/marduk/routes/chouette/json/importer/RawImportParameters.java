package no.rutebanken.marduk.routes.chouette.json.importer;

import no.rutebanken.marduk.domain.ImportGenerateMapMatching;
import no.rutebanken.marduk.domain.Provider;
import no.rutebanken.marduk.routes.chouette.json.IdParameters;


/**
 * Simple POJO to store parameters comming from web application
 */
public class RawImportParameters {

    private String fileName;
    private String fileType;
    private Long providerId;
    private String user;
    private String description;
    private boolean routeMerge;
    private String splitCharacter;
    private IdParameters idParameters;
    private boolean ignoreCommercialPoints;
    private boolean isAnalyzeJob;
    private boolean keepBoardingAlighting;
    private boolean keepStopGeolocalisation;
    private boolean keepStopNames;
    private ImportMode importMode;
    private Provider provider;
    private String cleanMode;
    private boolean removeParentStations;
    private boolean importShapesFile;
    private boolean updateStopAccess;
    private boolean railUICprocessing;
    private ImportGenerateMapMatching generateMapMatching;
    private boolean routesReorganization;
    private boolean routeSortOrder;
    private boolean netexImportLayouts;
    private boolean netexImportColors;
    private Long distanceGeolocation;
    private boolean useTargetNetwork;
    private String targetNetwork;
    private boolean renameRoutesAfterMerge;
    private boolean importFareFiles;
    private boolean recomputeStopPlacesLocation;
    private String importTargetRoutes;
    private boolean allowNonStandardGtfs;
    private String fillMissingStopName;
    private String fillMissingCoordinates;
    private boolean overwriteLineInformation;
    private boolean allowGtfsFlex;
    private String externalRefField;
    private String routeExternalRefField;
    private String driverControllerCodeField;

    public String getFileName() {
        return fileName;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public String getFileType() {
        return fileType;
    }

    public void setFileType(String fileType) {
        this.fileType = fileType;
    }

    public Long getProviderId() {
        return providerId;
    }

    public void setProviderId(Long providerId) {
        this.providerId = providerId;
    }

    public String getUser() {
        return user;
    }

    public void setUser(String user) {
        this.user = user;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public boolean isRouteMerge() {
        return routeMerge;
    }

    public void setRouteMerge(boolean routeMerge) {
        this.routeMerge = routeMerge;
    }

    public String getSplitCharacter() {
        return splitCharacter;
    }

    public void setSplitCharacter(String splitCharacter) {
        this.splitCharacter = splitCharacter;
    }

    public IdParameters getIdParameters() {
        return idParameters;
    }

    public void setIdParameters(IdParameters idParameters) {
        this.idParameters = idParameters;
    }


    public boolean isIgnoreCommercialPoints() {
        return ignoreCommercialPoints;
    }

    public void setIgnoreCommercialPoints(boolean ignoreCommercialPoints) {
        this.ignoreCommercialPoints = ignoreCommercialPoints;
    }

    public boolean isAnalyzeJob() {
        return isAnalyzeJob;
    }

    public void setAnalyzeJob(boolean analyzeJob) {
        isAnalyzeJob = analyzeJob;
    }

    public boolean isKeepBoardingAlighting() {
        return keepBoardingAlighting;
    }

    public void setKeepBoardingAlighting(boolean keepBoardingAligh) {
        this.keepBoardingAlighting = keepBoardingAligh;
    }

    public void setKeepStopGeolocalisation(boolean keepStopGeolocalisation) {
        this.keepStopGeolocalisation = keepStopGeolocalisation;
    }

    public boolean isKeepStopGeolocalisation() {
        return keepStopGeolocalisation;
    }

    public Provider getProvider() {
        return provider;
    }

    public void setProvider(Provider provider) {
        this.provider = provider;
    }

    public ImportMode getImportMode() {
        return importMode;
    }

    public void setImportMode(ImportMode importMode) {
        this.importMode = importMode;
    }

    public String getCleanMode() {
        return cleanMode;
    }

    public void setCleanMode(String cleanMode) {
        this.cleanMode = cleanMode;
    }

    public boolean isKeepStopNames() {
        return keepStopNames;
    }

    public void setKeepStopNames(boolean keepStopNames) {
        this.keepStopNames = keepStopNames;
    }

    public boolean isRemoveParentStations() {
        return removeParentStations;
    }

    public void setRemoveParentStations(boolean removeParentStations) {
        this.removeParentStations = removeParentStations;
    }

    public boolean isUpdateStopAccess() {
        return updateStopAccess;
    }

    public void setUpdateStopAccess(boolean updateStopAccess) {
        this.updateStopAccess = updateStopAccess;
    }

    public boolean isImportShapesFile() {
        return importShapesFile;
    }

    public void setImportShapesFile(boolean importShapesFile) {
        this.importShapesFile = importShapesFile;
    }

    public boolean isRailUICprocessing() {
        return railUICprocessing;
    }

    public void setRailUICprocessing(boolean railUICprocessing) {
        this.railUICprocessing = railUICprocessing;
    }

    public ImportGenerateMapMatching getGenerateMapMatching() {
        return generateMapMatching;
    }
    public void setGenerateMapMatching(ImportGenerateMapMatching generateMapMatching) {
        this.generateMapMatching = generateMapMatching;
    }

    public boolean isRoutesReorganization() {
        return routesReorganization;
    }

    public void setRoutesReorganization(boolean routesReorganization) {
        this.routesReorganization = routesReorganization;
    }

    public boolean isRouteSortOrder() {
        return routeSortOrder;
    }

    public void setRouteSortOrder(boolean routeSortOrder) {
        this.routeSortOrder = routeSortOrder;
    }

    public boolean isImportFareFiles() {
        return importFareFiles;
    }

    public void setImportFareFiles(boolean importFareFiles) {
        this.importFareFiles = importFareFiles;
    }

    public boolean isNetexImportLayouts() {
        return netexImportLayouts;
    }

    public void setNetexImportLayouts(boolean netexImportLayouts) {
        this.netexImportLayouts = netexImportLayouts;
    }

    public boolean isNetexImportColors() {
        return netexImportColors;
    }

    public void setNetexImportColors(boolean netexImportColors) { this.netexImportColors = netexImportColors; }

    public Long getDistanceGeolocation(){return distanceGeolocation;}

    public void setDistanceGeolocation(Long distanceGeolocation){this.distanceGeolocation = distanceGeolocation;}

    public boolean isUseTargetNetwork() {
        return useTargetNetwork;
    }

    public void setUseTargetNetwork(boolean useTargetNetwork) {
        this.useTargetNetwork = useTargetNetwork;
    }

    public String getTargetNetwork() {
        return targetNetwork;
    }

    public void setTargetNetwork(String targetNetwork) {
        this.targetNetwork = targetNetwork;
    }

    public boolean isRenameRoutesAfterMerge() {
        return renameRoutesAfterMerge;
    }

    public void setRenameRoutesAfterMerge(boolean renameRoutesAfterMerge) {
        this.renameRoutesAfterMerge = renameRoutesAfterMerge;
    }

    public boolean isRecomputeStopPlacesLocation() {
        return recomputeStopPlacesLocation;
    }

    public void setRecomputeStopPlacesLocation(boolean recomputeStopPlacesLocation) {
        this.recomputeStopPlacesLocation = recomputeStopPlacesLocation;
    }

    public String getImportTargetRoutes() {
        return importTargetRoutes;
    }

    public void setImportTargetRoutes(String importTargetRoutes) {
        this.importTargetRoutes = importTargetRoutes;
    }

    public boolean isNonStandardGtfsAllowed() {
        return allowNonStandardGtfs;
    }

    public void setAllowNonStandardGtfs(boolean allowNonStandardGtfs) {
        this.allowNonStandardGtfs = allowNonStandardGtfs;
    }

    public String getFillMissingStopName() {
        return fillMissingStopName;
    }

    public void setFillMissingStopName(String fillMissingStopName) {
        this.fillMissingStopName = fillMissingStopName;
    }

    public String getFillMissingCoordinates() {
        return fillMissingCoordinates;
    }

    public void setFillMissingCoordinates(String fillMissingCoordinates) {
        this.fillMissingCoordinates = fillMissingCoordinates;
    }

    public Boolean isOverwriteLineInformation() {
        return overwriteLineInformation;
    }

    public void setOverwriteLineInformation(Boolean overwriteLineInformation) {
        this.overwriteLineInformation = overwriteLineInformation;
    }

    public Boolean isAllowGtfsFlex() {
        return allowGtfsFlex;
    }

    public void setAllowGtfsFlex(Boolean gtfsFlex) {
        this.allowGtfsFlex = gtfsFlex;
    }

    public String getExternalRefField() {
        return externalRefField;
    }

    public void setExternalRefField(String externalRefField) {
        this.externalRefField = externalRefField;
    }

    public String getRouteExternalRefField() {
        return routeExternalRefField;
    }

    public void setRouteExternalRefField(String routeExternalRefField) {
        this.routeExternalRefField = routeExternalRefField;
    }

    public String getDriverControllerCodeField() {
        return driverControllerCodeField;
    }

    public void setDriverControllerCodeField(String driverControllerCodeField) {
        this.driverControllerCodeField = driverControllerCodeField;
    }
}
