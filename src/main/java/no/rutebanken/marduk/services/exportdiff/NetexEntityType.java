package no.rutebanken.marduk.services.exportdiff;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * NeTEx objects compared in export diffs. Declaration order is the order of the lines in the diff.
 */
public enum NetexEntityType {
    NETWORK("Network"),
    LINE("Line", "FlexibleLine"),
    ROUTE("Route"),
    SERVICE_JOURNEY_PATTERN("ServiceJourneyPattern"),
    STOP_PLACE("StopPlace"),
    QUAY("Quay");

    private final List<String> elementNames;

    NetexEntityType(String... elementNames) {
        this.elementNames = List.of(elementNames);
    }

    public String getLabel() {
        return elementNames.getFirst();
    }

    static Optional<NetexEntityType> fromElementName(String elementName) {
        return Arrays.stream(values()).filter(type -> type.elementNames.contains(elementName)).findFirst();
    }
}
