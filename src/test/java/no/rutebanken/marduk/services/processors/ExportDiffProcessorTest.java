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

    private FileSystemService fileSystemService;
    private ExportDiffProcessor processor;

    @BeforeEach
    void setUp() {
        fileSystemService = new FileSystemService();
        ReflectionTestUtils.setField(fileSystemService, "chouetteStoragePath", chouetteStorage.toString());
        ReflectionTestUtils.setField(fileSystemService, "tiamatStoragePath", tiamatStorage.toString());
        ReflectionTestUtils.setField(fileSystemService, "superspaceName", "mobiiti");
        ReflectionTestUtils.setField(fileSystemService, "simulationName", "simulation");
        processor = new ExportDiffProcessor(fileSystemService, new NetexExportComparator(new NetexEntityReader()), new ExportDiffCsvWriter());
    }

    @Test
    void lastExportOfTemplateReplacesThePreviousOne() throws Exception {
        processor.process(offerExchange("1", "first", true, "{\"id\": 12}"));
        assertThat(kept("template-12")).hasContent("first");

        processor.process(offerExchange("2", "second", true, "{\"id\": 12}"));
        assertThat(kept("template-12")).hasContent("second");
        try (var files = Files.list(kept("template-12").getParent())) {
            assertThat(files).hasSize(1);
        }
    }

    @Test
    void diffIsGeneratedFromSecondExport() throws Exception {
        Exchange first = offerExchange("1", "", true, "{\"id\": 12}");
        writeNetexZip("1", "Abu Dhabi Bus");
        processor.process(first);
        assertThat(kept("template-12").resolveSibling("diff-offer-1.csv")).doesNotExist();

        Exchange second = offerExchange("2", "", true, "{\"id\": 12}");
        writeNetexZip("2", "Abu Dhabi Public Transport");
        processor.process(second);
        assertThat(kept("template-12").resolveSibling("diff-offer-2.csv")).content()
                .contains("commun.xml;Network;PN0;Modifié;Name;Abu Dhabi Bus;Abu Dhabi Public Transport");
    }

    private void writeNetexZip(String jobId, String networkName) throws IOException {
        Path zip = chouetteStorage.resolve(REFERENTIAL).resolve("data").resolve(jobId).resolve("offre.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            out.putNextEntry(new ZipEntry("commun.xml"));
            out.write(("<members><Network id=\"A:Network:PN0:LOC\"><Name>" + networkName + "</Name></Network></members>").getBytes(StandardCharsets.UTF_8));
        }
    }

    @Test
    void templatesAndManualExportsAreKeptSeparately() throws Exception {
        processor.process(offerExchange("1", "template 12", true, "{\"id\": 12}"));
        processor.process(offerExchange("2", "template 13", true, "{\"id\": 13}"));
        processor.process(offerExchange("3", "manual", "true", null));

        assertThat(kept("template-12")).hasContent("template 12");
        assertThat(kept("template-13")).hasContent("template 13");
        assertThat(kept("manual-offer")).hasContent("manual");
    }

    @Test
    void stopPlacesExportIsKept() throws Exception {
        Files.writeString(Files.createDirectories(tiamatStorage.resolve("test")).resolve("stops.zip"), "stops");
        Exchange exchange = exchange("true", null);
        exchange.getIn().setHeader(EXPORT_FROM_TIAMAT, "true");
        exchange.getIn().setHeader(SUB_FOLDER, "test");
        exchange.getIn().setHeader(FILE_NAME, "stops.zip");

        processor.process(exchange);

        assertThat(kept("manual-stops")).hasContent("stops");
    }

    @Test
    void nothingIsKeptWhenDisabled() throws Exception {
        processor.process(offerExchange("1", "a", false, "{\"id\": 12}"));
        processor.process(offerExchange("2", "b", null, null));
        processor.process(offerExchange("3", "c", "null", null));

        assertThat(chouetteStorage.resolve(REFERENTIAL).resolve("export-diff")).doesNotExist();
    }

    @Test
    void headersUsedByJobEventsAreUnchanged() throws Exception {
        Exchange exchange = offerExchange("1", "a", true, null);
        exchange.getIn().setHeader(FILE_NAME, "offre");

        processor.process(exchange);

        assertThat(exchange.getIn().getHeader(FILE_NAME)).isEqualTo("offre");
        assertThat(exchange.getIn().getHeader(FILE_HANDLE)).isNull();
    }

    @Test
    void missingExportFileDoesNotFailTheExport() {
        Exchange exchange = exchange(true, "{\"id\": 12}");
        exchange.getIn().setHeader(JOB_ID, "404");

        processor.process(exchange);

        assertThat(kept("template-12")).doesNotExist();
    }

    private Path kept(String exportKey) {
        return fileSystemService.getPreviousExportPath(REFERENTIAL, exportKey);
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
