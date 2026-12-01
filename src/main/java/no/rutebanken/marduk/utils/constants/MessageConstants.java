package no.rutebanken.marduk.utils.constants;

public class MessageConstants {

    private MessageConstants() {
        throw new IllegalArgumentException();
    }

    public static final String INVALID_PROVIDER = "Invalid providerId";
    public static final String COMMAND_ACCEPTED = "Command accepted";
    public static final String INTERNAL_ERROR = "Internal error";

    public static final String FARES_GTFS_IMPORT_NOT_LAUNCHED = "Import des fichiers tarifaires non lancé";
    public static final String FARES_REFERENTIAL_UNREACHABLE = "Référentiel tarifaire injoignable : l'import des fichiers tarifaires n'a pas pu être suivi";
    public static final String UTTU_UNREACHABLE = "Service d'import GTFS Flex (Uttu) injoignable : l'import GTFS Flex n'a pas pu être effectué";

}
