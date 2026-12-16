package no.rutebanken.marduk.services.exportdiff;

/**
 * Offer job ids come from chouette and stops job ids from tiamat: the same id may exist in both.
 */
public enum ExportDiffType {
    OFFER,
    STOPS;

    public String getCode() {
        return name().toLowerCase();
    }

    public String getFileName(long jobId) {
        return getFileNamePrefix() + jobId + ".csv";
    }

    String getFileNamePrefix() {
        return "diff-" + getCode() + "-";
    }
}
