package no.rutebanken.marduk.services.exportdiff;

import no.rutebanken.marduk.services.exportdiff.ExportDifference.ChangeType;
import no.rutebanken.marduk.services.exportdiff.NetexEntity.FieldValue;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Compares two NeTEx exports. Objects are matched by type and NeTEx id, whatever the file they are in.
 */
@Component
public class NetexExportComparator {

    // Value of a missing field, of the id of a created object before and of a deleted object after
    static final String MISSING = "";

    private final NetexEntityReader reader;

    public NetexExportComparator(NetexEntityReader reader) {
        this.reader = reader;
    }

    public List<ExportDifference> compare(Path previousExport, Path currentExport) throws IOException {
        Map<String, NetexEntity> previous = reader.read(previousExport);
        Map<String, NetexEntity> current = reader.read(currentExport);
        Function<NetexEntity, String> identifier = identifierFunction(previous.values(), current.values());

        List<ExportDifference> differences = new ArrayList<>();
        current.forEach((key, after) -> {
            NetexEntity before = previous.get(key);
            if (before == null) {
                differences.add(new ExportDifference(after.file(), after.type(), identifier.apply(after), ChangeType.CREATED, "id", MISSING, after.id()));
            } else {
                addModifiedFields(before, after, identifier.apply(after), differences);
            }
        });
        previous.forEach((key, before) -> {
            if (!current.containsKey(key)) {
                differences.add(new ExportDifference(before.file(), before.type(), identifier.apply(before), ChangeType.DELETED, "id", before.id(), MISSING));
            }
        });

        // Stable sort: fields of an object keep their order
        differences.sort(Comparator.comparing(ExportDifference::file)
                .thenComparing(ExportDifference::entityType)
                .thenComparing(ExportDifference::identifier));
        return differences;
    }

    private void addModifiedFields(NetexEntity before, NetexEntity after, String identifier, List<ExportDifference> differences) {
        Set<String> fieldNames = new LinkedHashSet<>(after.fields().keySet());
        fieldNames.addAll(before.fields().keySet());
        for (String fieldName : fieldNames) {
            FieldValue valueBefore = before.fields().getOrDefault(fieldName, FieldValue.of(MISSING));
            FieldValue valueAfter = after.fields().getOrDefault(fieldName, FieldValue.of(MISSING));
            if (!valueBefore.raw().equals(valueAfter.raw())) {
                // Short values may be the same when only codespaces differ
                boolean useRaw = valueBefore.display().equals(valueAfter.display());
                differences.add(new ExportDifference(after.file(), after.type(), identifier, ChangeType.MODIFIED, fieldName,
                        useRaw ? valueBefore.raw() : valueBefore.display(),
                        useRaw ? valueAfter.raw() : valueAfter.display()));
            }
        }
    }

    /**
     * Objects are identified by their external-ref, or by the short form of their id when there is no external-ref
     * or when several objects share it.
     */
    private Function<NetexEntity, String> identifierFunction(Collection<NetexEntity> previous, Collection<NetexEntity> current) {
        Map<String, Set<String>> idsByExternalRef = Stream.concat(previous.stream(), current.stream())
                .filter(entity -> Objects.nonNull(entity.externalRef()))
                .collect(Collectors.groupingBy(NetexExportComparator::externalRefKey, Collectors.mapping(NetexEntity::id, Collectors.toSet())));
        return entity -> entity.externalRef() != null && idsByExternalRef.get(externalRefKey(entity)).size() == 1
                ? entity.externalRef()
                : NetexEntityReader.localId(entity.id());
    }

    private static String externalRefKey(NetexEntity entity) {
        return entity.type() + "|" + entity.externalRef();
    }
}
