package no.rutebanken.marduk.services.exportdiff;

/**
 * One line of the export diff : one field of one NeTEx object.
 */
public record ExportDifference(String file, NetexEntityType entityType, String identifier, ChangeType changeType,
                               String field, String before, String after) {

    public enum ChangeType {
        CREATED("Créé"),
        MODIFIED("Modifié"),
        DELETED("Supprimé");

        private final String label;

        ChangeType(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }
}
