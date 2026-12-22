package no.rutebanken.marduk.services.exportdiff;

import java.util.Map;

/**
 * NeTEx object reduced to the fields compared in export diffs.
 *
 * @param externalRef external-ref of the object, null if not exported
 * @param fields      non-empty fields by name
 */
record NetexEntity(String file, NetexEntityType type, String id, String externalRef, Map<String, FieldValue> fields) {

    /**
     * @param raw     value compared
     * @param display short value shown to users (references without their codespace)
     */
    record FieldValue(String raw, String display) {
        static FieldValue of(String value) {
            return new FieldValue(value, value);
        }
    }

    String key() {
        return type + "|" + id;
    }
}
