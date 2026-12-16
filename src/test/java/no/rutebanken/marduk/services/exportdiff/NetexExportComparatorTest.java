package no.rutebanken.marduk.services.exportdiff;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NetexExportComparatorTest {

    private static final String HEADER = "\uFEFFfile;entity;id;diff;field;before;after";

    @TempDir
    Path directory;

    private final NetexExportComparator comparator = new NetexExportComparator(new NetexEntityReader());

    /** Example given in the specification */
    @Test
    void specificationExample() throws Exception {
        String before = network("Abu Dhabi Bus", "LN_7", "LN_5") + line("5", "0066A1", "");
        String after = network("Abu Dhabi Public Transport", "LN_5", "LN_7", "LN_8") + line("5A", "0057B8", "")
                + "<Quay id='LUMIPLAY:Quay:Q_340118:LOC'>" + keys("external-ref", "340118") + "</Quay>";

        assertThat(diff(Map.of("commun.xml", before), Map.of("commun.xml", after))).containsExactly(
                HEADER,
                "commun.xml;Network;PN0;update;Name;Abu Dhabi Bus;Abu Dhabi Public Transport",
                "commun.xml;Network;PN0;update;LineRef;LN_5, LN_7;LN_5, LN_7, LN_8",
                "commun.xml;Line;5;update;PublicCode;5;5A",
                "commun.xml;Line;5;update;Presentation.Colour;\"#0066A1\";\"#0057B8\"",
                "commun.xml;Quay;340118;create;id;;LUMIPLAY:Quay:Q_340118:LOC");
    }

    @Test
    void otherLineFields() throws Exception {
        String before = line("5", "0066A1", "<Name>A</Name><ShortName>a</ShortName><TransportMode>bus</TransportMode><TransportSubmode><BusSubmode>localBus</BusSubmode></TransportSubmode>");
        String after = line("5", "0066A1", "<Name>B</Name><ShortName>b</ShortName><TransportMode>tram</TransportMode><TransportSubmode><TramSubmode>cityTram</TramSubmode></TransportSubmode>")
                .replace("<Value>1</Value>", "<Value>2</Value>").replace("</Colour>", "</Colour><TextColour>ffffff</TextColour>");

        assertThat(diff(Map.of("commun.xml", before), Map.of("commun.xml", after))).containsExactly(
                HEADER,
                "commun.xml;Line;5;update;Name;A;B",
                "commun.xml;Line;5;update;ShortName;a;b",
                "commun.xml;Line;5;update;TransportMode;bus;tram",
                "commun.xml;Line;5;update;TransportSubmode;localBus;cityTram",
                "commun.xml;Line;5;update;Presentation.TextColour;;\"#FFFFFF\"",
                "commun.xml;Line;5;update;route_sort_order;1;2");
    }

    @Test
    void routesAndServiceJourneyPatterns() throws Exception {
        String before = "<Route id='A:Route:R1:LOC'><LineRef ref='A:Line:1:LOC'/><DirectionType>outbound</DirectionType><DirectionRef ref='A:Direction:R1:LOC'/>"
                + "<pointsInSequence><PointOnRoute order='1'><RoutePointRef ref='A:RoutePoint:1:LOC'/></PointOnRoute></pointsInSequence></Route>"
                + pattern("R1", "S1", "S2") + stopsAndDestination("Gare");
        String after = "<Route id='A:Route:R1:LOC'><LineRef ref='A:Line:2:LOC'/><DirectionType>inbound</DirectionType><DirectionRef ref='A:Direction:R2:LOC'/>"
                + "<pointsInSequence><PointOnRoute order='1'><RoutePointRef ref='A:RoutePoint:2:LOC'/></PointOnRoute></pointsInSequence></Route>"
                + pattern("R2", "S2", "S1") + stopsAndDestination("Mairie");

        assertThat(diff(Map.of("offre_1.xml", before), Map.of("offre_1.xml", after))).containsExactly(
                HEADER,
                "offre_1.xml;Route;R1;update;LineRef;1;2",
                "offre_1.xml;Route;R1;update;DirectionType;outbound;inbound",
                "offre_1.xml;Route;R1;update;DirectionRef;R1;R2",
                "offre_1.xml;Route;R1;update;pointsInSequence;1;2",
                "offre_1.xml;ServiceJourneyPattern;JP1;update;RouteRef;R1;R2",
                "offre_1.xml;ServiceJourneyPattern;JP1;update;DestinationDisplay.FrontText;Gare;Mairie",
                "offre_1.xml;ServiceJourneyPattern;JP1;update;pointsInSequence;Q1, Q2;Q2, Q1");
    }

    @Test
    void stopExport() throws Exception {
        String before = "<StopPlace id='MOBIITI:StopPlace:1' version='1'>" + keys("imported-id", "A:StopPlace:2,A:StopPlace:1") + "<Name>Gare</Name></StopPlace>"
                + "<Quay id='MOBIITI:Quay:1'><Name>Quai</Name><PublicCode>A</PublicCode></Quay><Quay id='MOBIITI:Quay:2'/>";
        // Only version, dates and order of imported ids change on the stop place
        String after = "<StopPlace id='MOBIITI:StopPlace:1' version='2' changed='2026-01-01'>" + keys("imported-id", "A:StopPlace:1,A:StopPlace:2") + "<Name>Gare</Name></StopPlace>"
                + "<Quay id='MOBIITI:Quay:1'>" + keys("imported-id", "A:Quay:1") + "<Name>Quai</Name><PublicCode>B</PublicCode></Quay>";

        // File name contains the export date: objects must still be matched
        assertThat(diff(Map.of("ARRET_1.xml", before), Map.of("ARRET_2.xml", after))).containsExactly(
                HEADER,
                "ARRET_1.xml;Quay;2;delete;id;MOBIITI:Quay:2;",
                "ARRET_2.xml;Quay;1;update;imported-id;;A:Quay:1",
                "ARRET_2.xml;Quay;1;update;PublicCode;A;B");
    }

    @Test
    void sharedExternalRefIsNotUsedAsIdentifier() throws Exception {
        String before = "<StopPlace id='M:StopPlace:1'>" + keys("external-ref", "X") + "<Name>a</Name></StopPlace>"
                + "<StopPlace id='M:StopPlace:2'>" + keys("external-ref", "X") + "<Name>a</Name></StopPlace>";

        assertThat(diff(Map.of("a.xml", before), Map.of("a.xml", before.replace("<Name>a", "<Name>b")))).containsExactly(
                HEADER,
                "a.xml;StopPlace;1;update;Name;a;b",
                "a.xml;StopPlace;2;update;Name;a;b");
    }

    @Test
    void codespaceChangeIsShownWithFullReferences() throws Exception {
        String before = "<Route id='A:Route:1:LOC'><LineRef ref='A:Line:1:LOC'/></Route>";

        assertThat(diff(Map.of("a.xml", before), Map.of("a.xml", before.replace("A:Line", "B:Line")))).containsExactly(
                HEADER,
                "a.xml;Route;1;update;LineRef;A:Line:1:LOC;B:Line:1:LOC");
    }

    @Test
    void valuesContainingDelimiterOrQuotesAreQuoted() throws Exception {
        String before = "<Route id='A:Route:1:LOC'><DirectionType>a;b</DirectionType></Route>";

        assertThat(diff(Map.of("a.xml", before), Map.of("a.xml", before.replace("a;b", "c \"d\"")))).containsExactly(
                HEADER,
                "a.xml;Route;1;update;DirectionType;\"a;b\";\"c \"\"d\"\"\"");
    }

    @Test
    void failedWriteKeepsExistingFileAndLeavesNoTemporaryFile() throws Exception {
        Path csv = Files.writeString(directory.resolve("diff.csv"), "existing");
        List<ExportDifference> differences = Arrays.asList(
                new ExportDifference("a.xml", NetexEntityType.LINE, "1", ExportDifference.ChangeType.MODIFIED, "Name", "a", "b"), null);
        ExportDiffCsvWriter writer = new ExportDiffCsvWriter();

        assertThatThrownBy(() -> writer.write(differences, csv)).isInstanceOf(NullPointerException.class);

        assertThat(csv).hasContent("existing");
        assertThat(directory.toFile().list()).containsExactly("diff.csv");
    }

    private List<String> diff(Map<String, String> before, Map<String, String> after) throws IOException {
        Path csv = directory.resolve("diff.csv");
        new ExportDiffCsvWriter().write(comparator.compare(zip("before.zip", before), zip("after.zip", after)), csv);
        return Files.readAllLines(csv);
    }

    private Path zip(String name, Map<String, String> files) throws IOException {
        Path zip = directory.resolve(name);
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            for (Map.Entry<String, String> file : files.entrySet()) {
                out.putNextEntry(new ZipEntry(file.getKey()));
                out.write(("<PublicationDelivery xmlns='http://www.netex.org.uk/netex'><members>" + file.getValue() + "</members></PublicationDelivery>").getBytes(StandardCharsets.UTF_8));
            }
        }
        return zip;
    }

    private static String network(String name, String... lines) {
        StringBuilder refs = new StringBuilder();
        for (String line : lines) {
            refs.append("<LineRef ref='LUMIPLAY:Line:").append(line).append(":LOC'/>");
        }
        return "<Network id='LUMIPLAY:Network:PN0:LOC'><Name>" + name + "</Name><members>" + refs + "</members></Network>";
    }

    private static String line(String publicCode, String colour, String otherFields) {
        return "<Line id='LUMIPLAY:Line:LN_5:LOC'><keyList><KeyValue><Key>external-ref</Key><Value>5</Value></KeyValue>"
                + "<KeyValue><Key>route_sort_order</Key><Value>1</Value></KeyValue></keyList>" + otherFields
                + "<PublicCode>" + publicCode + "</PublicCode><Presentation><Colour>" + colour + "</Colour></Presentation></Line>";
    }

    private static String keys(String key, String value) {
        return "<keyList><KeyValue><Key>" + key + "</Key><Value>" + value + "</Value></KeyValue></keyList>";
    }

    private static String pattern(String route, String firstStop, String secondStop) {
        // Points are not in document order on purpose
        return "<ServiceJourneyPattern id='A:ServiceJourneyPattern:JP1:LOC'><RouteRef ref='A:Route:" + route + ":LOC'/><DestinationDisplayRef ref='A:DestinationDisplay:D1:LOC'/><pointsInSequence>"
                + "<StopPointInJourneyPattern order='2'><ScheduledStopPointRef ref='A:ScheduledStopPoint:" + secondStop + ":LOC'/></StopPointInJourneyPattern>"
                + "<StopPointInJourneyPattern order='1'><ScheduledStopPointRef ref='A:ScheduledStopPoint:" + firstStop + ":LOC'/></StopPointInJourneyPattern>"
                + "</pointsInSequence></ServiceJourneyPattern>";
    }

    private static String stopsAndDestination(String destination) {
        return "<DestinationDisplay id='A:DestinationDisplay:D1:LOC'><FrontText>" + destination + "</FrontText></DestinationDisplay>"
                + "<PassengerStopAssignment id='1'><ScheduledStopPointRef ref='A:ScheduledStopPoint:S1:LOC'/><QuayRef ref='M:Quay:Q1'/></PassengerStopAssignment>"
                + "<PassengerStopAssignment id='2'><ScheduledStopPointRef ref='A:ScheduledStopPoint:S2:LOC'/><QuayRef ref='M:Quay:Q2'/></PassengerStopAssignment>";
    }
}
