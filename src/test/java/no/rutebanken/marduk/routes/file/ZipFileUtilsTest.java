package no.rutebanken.marduk.routes.file;

import no.rutebanken.marduk.config.MardukPropertiesConfig;
import no.rutebanken.marduk.routes.file.gtfs.StopTimesParser;
import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static no.rutebanken.marduk.Constants.FARES_GTFS_IMPORT_EXPECTED;
import static no.rutebanken.marduk.Constants.FILE_NAME;
import static no.rutebanken.marduk.Constants.IMPORT_FARE_FILES;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class ZipFileUtilsTest {

    private static final String RULES_HEADER = "fare_id,route_id\n";

    private final ZipFileUtils tested = new ZipFileUtils(mock(MardukPropertiesConfig.class), null, new StopTimesParser(), null);

    @Test
    void transformGtfsFile_keepsFareRulesWithoutData_whenTheFileIsTransformedTwice() throws Exception {
        Exchange analysis = exchange(true);
        File analysed = tested.transformGtfsFile(gtfs(RULES_HEADER), analysis);
        Exchange importation = exchange(true);
        File imported = tested.transformGtfsFile(Files.readAllBytes(analysed.toPath()), importation);

        assertEquals(RULES_HEADER, contentOf(imported, "fare_rules.txt"));
        assertTrue(ZipFileUtils.listFilesInZip(imported).contains("fare_attributes.txt"));
        assertEquals(true, importation.getIn().getHeader(FARES_GTFS_IMPORT_EXPECTED));
    }

    @Test
    void transformGtfsFile_removesFareFiles_whenTheyAreNotImported() throws Exception {
        Set<String> files = ZipFileUtils.listFilesInZip(tested.transformGtfsFile(gtfs(RULES_HEADER), exchange(false)));

        assertFalse(files.contains("fare_rules.txt"));
        assertFalse(files.contains("fare_attributes.txt"));
    }

    @Test
    void transformGtfsFile_doesNotRestoreTheRulesOfTheFilteredRoutes() throws Exception {
        Exchange exchange = exchange(true);
        exchange.getIn().setHeader("importtargetroutes", "R2");

        File transformed = tested.transformGtfsFile(gtfs(RULES_HEADER + "F1,R1\n"), exchange);

        assertNull(contentOf(transformed, "fare_rules.txt"));
    }

    private static Exchange exchange(boolean importFareFiles) {
        Exchange exchange = new DefaultExchange(new DefaultCamelContext());
        exchange.getIn().setHeader(IMPORT_FARE_FILES, importFareFiles);
        exchange.getIn().setHeader(FILE_NAME, "gtfs.zip");
        return exchange;
    }

    private static String contentOf(File zip, String fileName) throws IOException {
        try (FileInputStream input = new FileInputStream(zip)) {
            ByteArrayOutputStream content = ZipFileUtils.extractFileFromZipFile(input, fileName);
            return content == null ? null : content.toString(StandardCharsets.UTF_8);
        }
    }

    private static byte[] gtfs(String fareRules) throws IOException {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("agency.txt", "agency_id,agency_name,agency_url,agency_timezone\nA,Agency,https://example.com/,Europe/Paris\n");
        files.put("stops.txt", "stop_id,stop_name,stop_lat,stop_lon\nS1,One,46.1,-0.4\nS2,Two,46.2,-0.5\n");
        files.put("routes.txt", "route_id,agency_id,route_short_name,route_long_name,route_type\nR1,A,1,Line 1,3\nR2,A,2,Line 2,3\n");
        files.put("calendar.txt", "service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date\nC,1,1,1,1,1,0,0,20260101,20261231\n");
        files.put("trips.txt", "route_id,service_id,trip_id\nR1,C,T1\nR2,C,T2\n");
        files.put("stop_times.txt", "trip_id,arrival_time,departure_time,stop_id,stop_sequence\n"
                + "T1,08:00:00,08:00:00,S1,1\nT1,08:10:00,08:10:00,S2,2\nT2,09:00:00,09:00:00,S1,1\nT2,09:10:00,09:10:00,S2,2\n");
        files.put("fare_attributes.txt", "fare_id,price,currency_type,payment_method,transfers\nF1,2.00,EUR,0,0\n");
        files.put("fare_rules.txt", fareRules);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, String> file : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(file.getKey()));
                zip.write(file.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }
}
