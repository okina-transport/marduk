package no.rutebanken.marduk.services.processors;

import no.rutebanken.marduk.routes.chouette.ExportJsonMapper;
import no.rutebanken.marduk.services.FileSystemService;
import no.rutebanken.marduk.services.exportdiff.ExportDiffCsvWriter;
import no.rutebanken.marduk.services.exportdiff.ExportDifference;
import no.rutebanken.marduk.services.exportdiff.NetexExportComparator;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.*;
import java.util.List;

import static no.rutebanken.marduk.Constants.*;

/**
 * When generateExportDiff is enabled on an export template, compares the export that has just ended with the previous export
 * of the same template, then keeps it for the next comparison. Manual exports are never compared.
 * A failure here must never fail the export itself.
 */
@Component
public class ExportDiffProcessor implements Processor {

    private static final Logger log = LoggerFactory.getLogger(ExportDiffProcessor.class);

    // FileSystemService.getOfferFile overwrites these headers, which are used later for job events
    private static final String[] HEADERS_TO_RESTORE = {FILE_NAME, EXPORT_FILE_NAME, FILE_HANDLE};

    public static final String DIFF_FILE_SUFFIX = "-diff.csv";

    private final ExportJsonMapper exportJsonMapper = new ExportJsonMapper();

    private final FileSystemService fileSystemService;

    private final NetexExportComparator netexExportComparator;

    private final ExportDiffCsvWriter exportDiffCsvWriter;

    public ExportDiffProcessor(FileSystemService fileSystemService, NetexExportComparator netexExportComparator, ExportDiffCsvWriter exportDiffCsvWriter) {
        this.fileSystemService = fileSystemService;
        this.netexExportComparator = netexExportComparator;
        this.exportDiffCsvWriter = exportDiffCsvWriter;
    }

    @Override
    public void process(Exchange exchange) {
        // Header may be a Boolean or a String, depending on whether it went through HTTP
        if (!Boolean.parseBoolean(exchange.getIn().getHeader(GENERATE_EXPORT_DIFF, String.class))) {
            return;
        }

        // Only exports of a template carry it: manual exports are not compared
        String jsonExport = exchange.getIn().getHeader(CURRENT_EXPORT, String.class);
        if (StringUtils.isBlank(jsonExport)) {
            return;
        }

        String referential = exchange.getIn().getHeader(CHOUETTE_REFERENTIAL, String.class);
        try {
            File currentExport = getCurrentExport(exchange);
            // FileSystemService.getOfferFile may also return a CSV file: it must never be kept as the previous export
            if (!currentExport.getName().toLowerCase().endsWith(".zip")) {
                log.warn("Export {} is not a ZIP file, no export diff for referential {}", currentExport, referential);
                return;
            }
            Path previousExport = fileSystemService.getPreviousExportPath(referential, exportJsonMapper.fromJson(jsonExport).getId());

            if (Files.exists(previousExport)) {
                if (Files.mismatch(previousExport, currentExport.toPath()) == -1) {
                    log.info("Export already compared for referential {}, diff kept", referential);
                    return;
                }
                generateDiff(previousExport, currentExport.toPath());
            } else {
                log.info("No previous export for referential {}, nothing to compare : {}", referential, previousExport);
            }

            keepForNextExport(currentExport.toPath(), previousExport);
        } catch (Exception e) {
            log.error("Export diff failed for referential {}, export continues", referential, e);
        }
    }

    private void generateDiff(Path previousExport, Path currentExport) {
        Path diffFile = previousExport.resolveSibling(getDiffFileName(currentExport));
        try {
            List<ExportDifference> differences = netexExportComparator.compare(previousExport, currentExport);
            exportDiffCsvWriter.write(differences, diffFile);
            log.info("Export diff generated with {} difference(s) : {}", differences.size(), diffFile);
        } catch (Exception e) {
            // The current export must still be kept: otherwise an unreadable previous export would block all next diffs
            log.error("Unable to compare {} with {}", currentExport, previousExport, e);
            // An older diff would be taken for the diff of the current export
            deleteDiffs(diffFile.getParent(), null);
            return;
        }
        deleteDiffs(diffFile.getParent(), diffFile);
    }

    /**
     * offre.zip gives offre-diff.csv
     */
    static String getDiffFileName(Path export) {
        return StringUtils.substringBeforeLast(export.getFileName().toString(), ".") + DIFF_FILE_SUFFIX;
    }

    /**
     * Only the last diff of a template is kept. The NeTEx file name, and so the diff file name, may change between exports.
     * A failure is only logged: the current export must still be kept.
     *
     * @param diffToKeep null to delete all diffs
     */
    private void deleteDiffs(Path directory, Path diffToKeep) {
        try (DirectoryStream<Path> diffs = Files.newDirectoryStream(directory, "*" + DIFF_FILE_SUFFIX)) {
            for (Path diff : diffs) {
                if (!diff.equals(diffToKeep)) {
                    Files.deleteIfExists(diff);
                }
            }
        } catch (IOException | DirectoryIteratorException e) {
            log.error("Unable to delete older export diffs in {}", directory, e);
        }
    }

    private File getCurrentExport(Exchange exchange) throws FileNotFoundException {
        if (isStopPlacesExport(exchange)) {
            return fileSystemService.getTiamatFile(exchange);
        }
        Object[] initialValues = new Object[HEADERS_TO_RESTORE.length];
        for (int i = 0; i < HEADERS_TO_RESTORE.length; i++) {
            initialValues[i] = exchange.getIn().getHeader(HEADERS_TO_RESTORE[i]);
        }
        File offerFile = fileSystemService.getOfferFile(exchange);
        for (int i = 0; i < HEADERS_TO_RESTORE.length; i++) {
            if (initialValues[i] == null) {
                exchange.getIn().removeHeader(HEADERS_TO_RESTORE[i]);
            } else {
                exchange.getIn().setHeader(HEADERS_TO_RESTORE[i], initialValues[i]);
            }
        }
        if (offerFile == null) {
            throw new FileNotFoundException("No export file for job " + exchange.getIn().getHeader(JOB_ID));
        }
        return offerFile;
    }

    private boolean isStopPlacesExport(Exchange exchange) {
        return Boolean.parseBoolean(exchange.getIn().getHeader(EXPORT_FROM_TIAMAT, String.class));
    }

    private void keepForNextExport(Path currentExport, Path previousExport) throws IOException {
        Files.createDirectories(previousExport.getParent());
        // Copy then move : an interrupted copy must not corrupt the export already kept
        Path tmp = Files.createTempFile(previousExport.getParent(), "current", ".tmp");
        try {
            Files.copy(currentExport, tmp, StandardCopyOption.REPLACE_EXISTING);
            Files.move(tmp, previousExport, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
