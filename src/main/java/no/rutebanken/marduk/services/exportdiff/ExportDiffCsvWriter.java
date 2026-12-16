package no.rutebanken.marduk.services.exportdiff;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * Writes export differences as a CSV file (semicolons, fields quoted only when needed, UTF-8 with BOM).
 */
@Component
public class ExportDiffCsvWriter {

    private static final char BOM = '\uFEFF';

    private static final CSVFormat FORMAT = CSVFormat.DEFAULT.builder()
            .setDelimiter(';')
            .setHeader("file", "entity", "id", "diff", "field", "before", "after")
            .build();

    public void write(List<ExportDifference> differences, Path csvFile) throws IOException {
        Files.createDirectories(csvFile.getParent());
        // Write then move : an interrupted write must not leave a truncated diff, nor a download read a partial one
        Path tmp = Files.createTempFile(csvFile.getParent(), "diff", ".tmp");
        try {
            writeContent(differences, tmp);
            Files.move(tmp, csvFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private void writeContent(List<ExportDifference> differences, Path file) throws IOException {
        try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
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
