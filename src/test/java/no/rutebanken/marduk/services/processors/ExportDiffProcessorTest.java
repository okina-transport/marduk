package no.rutebanken.marduk.services.processors;

import no.rutebanken.marduk.services.FileSystemService;
import no.rutebanken.marduk.services.exportdiff.ExportDiffCsvWriter;
import no.rutebanken.marduk.services.exportdiff.NetexEntityReader;
import no.rutebanken.marduk.services.exportdiff.NetexExportComparator;
import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static no.rutebanken.marduk.Constants.*;
import static org.assertj.core.api.Assertions.assertThat;

class ExportDiffProcessorTest {

    private static final String REFERENTIAL = "mobiiti_test";

    @TempDir
    Path chouetteStorage;

    @TempDir
    Path tiamatStorage;

    @TempDir
    Path exportDiffStorage;

    private FileSystemService fileSystemService;
    private ExportDiffProcessor processor;

    @BeforeEach
    void setUp() {
        fileSystemService = new FileSystemService();
        ReflectionTestUtils.setField(fileSystemService, "chouetteStoragePath", chouetteStorage.toString());
        ReflectionTestUtils.setField(fileSystemService, "tiamatStoragePath", tiamatStorage.toString());
        ReflectionTestUtils.setField(fileSystemService, "exportDiffStoragePath", exportDiffStorage.toString());
        ReflectionTestUtils.setField(fileSystemService, "superspaceName", "mobiiti");
        ReflectionTestUtils.setField(fileSystemService, "simulationName", "simulation");
        processor = new ExportDiffProcessor(fileSystemService, new NetexExportComparator(new NetexEntityReader()), new ExportDiffCsvWriter());
    }

    @Test
    void lastExportOfTemplateReplacesThePreviousOne() throws Exception {
        processor.process(offerExchange("1", "first", true, "{\"id\": 12}"));
        assertThat(kept(12)).hasContent("first");

        processor.process(offerExchange("2", "second", true, "{\"id\": 12}"));
        assertThat(kept(12)).hasContent("second");
        try (var files = Files.list(kept(12).getParent())) {
            assertThat(files).hasSize(1);
        }
    }

    @Test
    void diffIsGeneratedFromSecondExport() throws Exception {
        Exchange first = offerExchange("1", "", true, "{\"id\": 12}");
        writeNetexZip("1", "Abu Dhabi Bus");
        processor.process(first);
        assertThat(kept(12).resolveSibling("offre-diff.csv")).doesNotExist();

        Exchange second = offerExchange("2", "", true, "{\"id\": 12}");
        writeNetexZip("2", "Abu Dhabi Public Transport");
        processor.process(second);
        assertThat(kept(12).resolveSibling("offre-diff.csv")).content()
                .contains("commun.xml;Network;PN0;update;Name;Abu Dhabi Bus;Abu Dhabi Public Transport");
    }

    @Test
    void onlyLastDiffIsKept() throws Exception {
        // NeTEx file name changes from one export to the other
        for (int jobId = 1; jobId <= 3; jobId++) {
            Files.createDirectories(chouetteStorage.resolve(REFERENTIAL).resolve("data").resolve(String.valueOf(jobId)));
            writeNetexZip(String.valueOf(jobId), "offre_" + jobId + ".zip", "Network " + jobId);
            Exchange exchange = exchange(true, "{\"id\": 12}");
            exchange.getIn().setHeader(JOB_ID, String.valueOf(jobId));
            processor.process(exchange);
        }

        try (var files = Files.list(kept(12).getParent())) {
            assertThat(files.map(file -> file.getFileName().toString())).containsExactlyInAnyOrder("previous.zip", "offre_3-diff.csv");
        }
    }

    @Test
    void olderDiffIsDeletedWhenComparisonFails() throws Exception {
        for (int jobId = 1; jobId <= 2; jobId++) {
            Exchange exchange = offerExchange(String.valueOf(jobId), "", true, "{\"id\": 12}");
            writeNetexZip(String.valueOf(jobId), "Network " + jobId);
            processor.process(exchange);
        }
        assertThat(kept(12).resolveSibling("offre-diff.csv")).exists();

        processor.process(offerExchange("3", "not a zip", true, "{\"id\": 12}"));

        assertThat(kept(12).resolveSibling("offre-diff.csv")).doesNotExist();
        assertThat(kept(12)).hasContent("not a zip");
    }

    private void writeNetexZip(String jobId, String networkName) throws IOException {
        writeNetexZip(jobId, "offre.zip", networkName);
    }

    private void writeNetexZip(String jobId, String fileName, String networkName) throws IOException {
        Path zip = chouetteStorage.resolve(REFERENTIAL).resolve("data").resolve(jobId).resolve(fileName);
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            out.putNextEntry(new ZipEntry("commun.xml"));
            out.write(("<members><Network id=\"A:Network:PN0:LOC\"><Name>" + networkName + "</Name></Network></members>").getBytes(StandardCharsets.UTF_8));
        }
    }

    @Test
    void templatesAreKeptSeparately() throws Exception {
        processor.process(offerExchange("1", "template 12", true, "{\"id\": 12}"));
        processor.process(offerExchange("2", "template 13", "true", "{\"id\": 13}"));

        assertThat(kept(12)).hasContent("template 12");
        assertThat(kept(13)).hasContent("template 13");
    }

    @Test
    void manualExportsAreNeverCompared() throws Exception {
        processor.process(offerExchange("1", "manual", "true", null));
        processor.process(offerExchange("2", "manual", true, ""));
        Files.writeString(Files.createDirectories(tiamatStorage.resolve("test")).resolve("stops.zip"), "stops");
        Exchange stops = stopsExchange(null);
        processor.process(stops);

        assertThat(exportDiffStorage.resolve(REFERENTIAL)).doesNotExist();
    }

    @Test
    void stopPlacesExportIsKept() throws Exception {
        Files.writeString(Files.createDirectories(tiamatStorage.resolve("test")).resolve("stops.zip"), "stops");

        processor.process(stopsExchange("{\"id\": 20}"));

        assertThat(kept(20)).hasContent("stops");
    }

    private Exchange stopsExchange(String template) {
        Exchange exchange = exchange("true", template);
        exchange.getIn().setHeader(EXPORT_FROM_TIAMAT, "true");
        exchange.getIn().setHeader(SUB_FOLDER, "test");
        exchange.getIn().setHeader(FILE_NAME, "stops.zip");
        return exchange;
    }

    @Test
    void nothingIsKeptWhenDisabled() throws Exception {
        processor.process(offerExchange("1", "a", false, "{\"id\": 12}"));
        processor.process(offerExchange("2", "b", null, "{\"id\": 12}"));
        processor.process(offerExchange("3", "c", "null", "{\"id\": 12}"));

        assertThat(exportDiffStorage.resolve(REFERENTIAL)).doesNotExist();
    }

    @Test
    void headersUsedByJobEventsAreUnchanged() throws Exception {
        Exchange exchange = offerExchange("1", "a", true, "{\"id\": 12}");
        exchange.getIn().setHeader(FILE_NAME, "offre");

        processor.process(exchange);

        assertThat(exchange.getIn().getHeader(FILE_NAME)).isEqualTo("offre");
        assertThat(exchange.getIn().getHeader(FILE_HANDLE)).isNull();
    }

    @Test
    void nonZipExportIsIgnored() throws Exception {
        Path jobDirectory = Files.createDirectories(chouetteStorage.resolve(REFERENTIAL).resolve("data").resolve("1"));
        Files.writeString(jobDirectory.resolve("offre.csv"), "csv");
        Exchange exchange = exchange(true, "{\"id\": 12}");
        exchange.getIn().setHeader(JOB_ID, "1");

        processor.process(exchange);

        assertThat(kept(12)).doesNotExist();
    }

    @Test
    void missingExportFileDoesNotFailTheExport() {
        Exchange exchange = exchange(true, "{\"id\": 12}");
        exchange.getIn().setHeader(JOB_ID, "404");

        processor.process(exchange);

        assertThat(kept(12)).doesNotExist();
    }

    private Path kept(long templateId) {
        return fileSystemService.getPreviousExportPath(REFERENTIAL, templateId);
    }

    private Exchange offerExchange(String jobId, String content, Object generateExportDiff, String template) throws IOException {
        Path jobDirectory = Files.createDirectories(chouetteStorage.resolve(REFERENTIAL).resolve("data").resolve(jobId));
        Files.writeString(jobDirectory.resolve("offre.zip"), content);
        Exchange exchange = exchange(generateExportDiff, template);
        exchange.getIn().setHeader(JOB_ID, jobId);
        return exchange;
    }

    private Exchange exchange(Object generateExportDiff, String template) {
        Exchange exchange = new DefaultExchange(new DefaultCamelContext());
        exchange.getIn().setHeader(CHOUETTE_REFERENTIAL, REFERENTIAL);
        exchange.getIn().setHeader(OKINA_REFERENTIAL, REFERENTIAL);
        exchange.getIn().setHeader(GENERATE_EXPORT_DIFF, generateExportDiff);
        exchange.getIn().setHeader(CURRENT_EXPORT, template);
        return exchange;
    }
}
