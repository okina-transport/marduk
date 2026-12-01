package no.rutebanken.marduk.services;

import java.util.Optional;
import java.util.Set;

public enum FaresGtfsVersion {
    V1("/import/gtfs"), V2("/v2/import/gtfs");

    private static final String FARE_ATTRIBUTES = "fare_attributes.txt";
    private static final String FARE_RULES = "fare_rules.txt";
    private static final String FARE_PRODUCTS = "fare_products.txt";

    private final String importPath;

    FaresGtfsVersion(String importPath) {
        this.importPath = importPath;
    }

    public String getImportPath() {
        return importPath;
    }

    public static Optional<FaresGtfsVersion> of(Set<String> gtfsFileNames) {
        if (gtfsFileNames.contains(FARE_PRODUCTS)) {
            return Optional.of(V2);
        }
        if (gtfsFileNames.contains(FARE_ATTRIBUTES) && gtfsFileNames.contains(FARE_RULES)) {
            return Optional.of(V1);
        }
        return Optional.empty();
    }
}
