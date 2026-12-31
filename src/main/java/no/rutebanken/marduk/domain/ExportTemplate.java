package no.rutebanken.marduk.domain;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public class ExportTemplate implements Serializable {

    private Long id;
    private String name;
    private String description;
    private ExportType type;
    private Long startDate;
    private Long endDate;
    private String exportedFileName;
    private List<Line> lines;
    private List<Consumer> consumers;
    private List<String> referentials;
    private String stopIdPrefix;
    private String lineIdPrefix;
    private IdFormat idFormat;
    private String idSuffix;
    private String commercialPointIdPrefix;
    private Boolean discardCommercialPoints;
    private Boolean googleMapsCompatibility;
    private Boolean exportEnabled;
    private AttributionsExportModes attributionsExportModes;
    private String postProcess;
    private Long exportJobId;
    private Boolean useExtendedGtfsRouteTypes;
    private String agencyId;
    private String agencyName;
    private String agencyURL;
    private String agencyTimezone;
    private String agencyLang;
    private Boolean exportAllLines;
    private boolean exportGeneratedMissingQuays;
    private boolean exportExternalIds;
    private String status;
    private boolean includeFares;
    private boolean serviceJourneyTripObjectName;
    private boolean includeFlex;

    private List<Map<String, String>> exportScope;



    public List<Map<String, String>> getExportScope() {
        return exportScope;
    }

    public void setExportScope(List<Map<String, String>> exportScope) {
        this.exportScope = exportScope;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public ExportType getType() {
        return type;
    }

    public void setType(ExportType type) {
        this.type = type;
    }

    public Long getStartDate() {
        return startDate;
    }

    public void setStartDate(Long startDate) {
        this.startDate = startDate;
    }

    public Long getEndDate() {
        return endDate;
    }

    public void setEndDate(Long endDate) {
        this.endDate = endDate;
    }

    public String getExportedFileName() {
        return exportedFileName;
    }

    public void setExportedFileName(String exportedFileName) {
        this.exportedFileName = exportedFileName;
    }

    public List<Line> getLines() {
        return lines;
    }

    public void setLines(List<Line> lines) {
        this.lines = lines;
    }

    public List<Consumer> getConsumers() {
        return consumers;
    }

    public void setConsumers(List<Consumer> consumers) {
        this.consumers = consumers;
    }

    public List<String> getReferentials() {
        return referentials;
    }

    public void setReferentials(List<String> referentials) {
        this.referentials = referentials;
    }

    public String getStopIdPrefix() {
        return stopIdPrefix;
    }

    public void setStopIdPrefix(String stopIdPrefix) {
        this.stopIdPrefix = stopIdPrefix;
    }

    public String getLineIdPrefix() {
        return lineIdPrefix;
    }

    public void setLineIdPrefix(String lineIdPrefix) {
        this.lineIdPrefix = lineIdPrefix;
    }

    public IdFormat getIdFormat() {
        return idFormat;
    }

    public void setIdFormat(IdFormat idFormat) {
        this.idFormat = idFormat;
    }

    public String getIdSuffix() {
        return idSuffix;
    }

    public void setIdSuffix(String idSuffix) {
        this.idSuffix = idSuffix;
    }

    public String getCommercialPointIdPrefix() {
        return commercialPointIdPrefix;
    }

    public void setCommercialPointIdPrefix(String commercialPointIdPrefix) {
        this.commercialPointIdPrefix = commercialPointIdPrefix;
    }

    public Boolean getDiscardCommercialPoints() {
        return discardCommercialPoints;
    }

    public void setDiscardCommercialPoints(Boolean discardCommercialPoints) {
        this.discardCommercialPoints = discardCommercialPoints;
    }

    public Boolean getGoogleMapsCompatibility() {
        return googleMapsCompatibility;
    }

    public void setGoogleMapsCompatibility(Boolean googleMapsCompatibility) {
        this.googleMapsCompatibility = googleMapsCompatibility;
    }

    public Boolean getExportEnabled() {
        return exportEnabled;
    }

    public void setExportEnabled(Boolean exportEnabled) {
        this.exportEnabled = exportEnabled;
    }

    public AttributionsExportModes getAttributionsExportModes() {
        return attributionsExportModes;
    }

    public void setAttributionsExportModes(AttributionsExportModes attributionsExportModes) {
        this.attributionsExportModes = attributionsExportModes;
    }

    public String getPostProcess() {
        return postProcess;
    }

    public void setPostProcess(String postProcess) {
        this.postProcess = postProcess;
    }

    public Long getExportJobId() {
        return exportJobId;
    }

    public void setExportJobId(Long exportJobId) {
        this.exportJobId = exportJobId;
    }

    public Boolean getUseExtendedGtfsRouteTypes() {
        return useExtendedGtfsRouteTypes;
    }

    public void setUseExtendedGtfsRouteTypes(Boolean useExtendedGtfsRouteTypes) {
        this.useExtendedGtfsRouteTypes = useExtendedGtfsRouteTypes;
    }

    public String getAgencyId() {
        return agencyId;
    }

    public void setAgencyId(String agencyId) {
        this.agencyId = agencyId;
    }

    public String getAgencyName() {
        return agencyName;
    }

    public void setAgencyName(String agencyName) {
        this.agencyName = agencyName;
    }

    public String getAgencyURL() {
        return agencyURL;
    }

    public void setAgencyURL(String agencyURL) {
        this.agencyURL = agencyURL;
    }

    public void setAgencyUrl(String agencyUrl) {
        this.agencyURL = agencyUrl;
    }

    public String getAgencyTimezone() {
        return agencyTimezone;
    }

    public void setAgencyTimezone(String agencyTimezone) {
        this.agencyTimezone = agencyTimezone;
    }

    public String getAgencyLang() {
        return agencyLang;
    }

    public void setAgencyLang(String agencyLang) {
        this.agencyLang = agencyLang;
    }

    public boolean isExportAllLines() { return exportAllLines; }

    public void setExportAllLines(boolean exportAllLines) { this.exportAllLines = exportAllLines; }

    public boolean isExportGeneratedMissingQuays() { return exportGeneratedMissingQuays; }

    public void setExportGeneratedMissingQuays(boolean exportGeneratedMissingQuays) { this.exportGeneratedMissingQuays = exportGeneratedMissingQuays; }

    public boolean isExportExternalIds() {
        return exportExternalIds;
    }

    public void setExportExternalIds(boolean exportExternalIds) {
        this.exportExternalIds = exportExternalIds;
    }

    public Boolean getExportAllLines() {
        return exportAllLines;
    }

    public void setExportAllLines(Boolean exportAllLines) {
        this.exportAllLines = exportAllLines;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public boolean isIncludeFares() {
        return includeFares;
    }

    public void setIncludeFares(boolean includeFares) {
        this.includeFares = includeFares;
    }

    public boolean isIncludeFlex() {
        return includeFlex;
    }

    public void setIncludeFlex(boolean includeFlex) {
        this.includeFlex = includeFlex;
    }

    public boolean isServiceJourneyTripObjectName() {
        return serviceJourneyTripObjectName;
    }

    public void setServiceJourneyTripObjectName(boolean serviceJourneyTripObjectName) {
        this.serviceJourneyTripObjectName = serviceJourneyTripObjectName;
    }
}
