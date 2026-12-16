package no.rutebanken.marduk.services.exportdiff;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Writes export differences as a CSV file that opens directly in a French Excel (semicolons, UTF-8 with BOM).
 */
@Component
public class ExportDiffCsvWriter {

    private static final char BOM = '\uFEFF';

    private static final CSVFormat FORMAT = CSVFormat.DEFAULT.builder()
            .setDelimiter(';')
            .setHeader("Fichier impacté", "Entité", "Identifiant", "Écart", "Champ", "Avant", "Après")
            .build();

    public void write(List<ExportDifference> differences, Path csvFile) throws IOException {
        Files.createDirectories(csvFile.getParent());
        try (Writer writer = Files.newBufferedWriter(csvFile, StandardCharsets.UTF_8)) {
            writer.write(BOM);
            try (CSVPrinter printer = new CSVPrinter(writer, FORMAT)) {
                for (ExportDifference difference : differences) {
                    printer.printRecord(difference.file(), difference.entityType().getLabel(), difference.identifier(),
                            difference.changeType().getLabel(), difference.field(), difference.before(), difference.after());
                }
            }
        }
    }
}
