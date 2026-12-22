package no.rutebanken.marduk.services.exportdiff;

import no.rutebanken.marduk.services.exportdiff.NetexEntity.FieldValue;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Reads, in a NeTEx export ZIP, the objects and fields compared in export diffs.
 */
@Component
public class NetexEntityReader {

    private static final String SEPARATOR = ", ";
    private static final String EXTERNAL_REF = "external-ref";

    private final XMLInputFactory xmlInputFactory;

    public NetexEntityReader() {
        xmlInputFactory = XMLInputFactory.newInstance();
        xmlInputFactory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        xmlInputFactory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
    }

    /**
     * @return objects by key (type and id)
     */
    Map<String, NetexEntity> read(Path netexZip) throws IOException {
        Map<String, NetexEntity> entities = new LinkedHashMap<>();
        try (ZipFile zipFile = new ZipFile(netexZip.toFile())) {
            Enumeration<? extends ZipEntry> entries = zipFile.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (!entry.isDirectory() && entry.getName().toLowerCase().endsWith(".xml")) {
                    try (InputStream inputStream = zipFile.getInputStream(entry)) {
                        readFile(entry.getName(), inputStream, entities);
                    } catch (XMLStreamException e) {
                        throw new IOException("Invalid XML file " + entry.getName() + " in " + netexZip, e);
                    }
                }
            }
        }
        return entities;
    }

    private void readFile(String file, InputStream inputStream, Map<String, NetexEntity> entities) throws XMLStreamException {
        List<XmlNode> nodes = new ArrayList<>();
        FileReferences references = new FileReferences(new HashMap<>(), new HashMap<>());

        XMLStreamReader reader = xmlInputFactory.createXMLStreamReader(inputStream);
        try {
            while (reader.hasNext()) {
                if (reader.next() != XMLStreamConstants.START_ELEMENT) {
                    continue;
                }
                String name = reader.getLocalName();
                if ("PassengerStopAssignment".equals(name)) {
                    references.addStopAssignment(XmlNode.read(reader));
                } else if ("DestinationDisplay".equals(name)) {
                    references.addDestinationDisplay(XmlNode.read(reader));
                } else if (NetexEntityType.fromElementName(name).isPresent() && reader.getAttributeValue(null, "id") != null) {
                    nodes.add(XmlNode.read(reader));
                }
            }
        } finally {
            reader.close();
        }

        // Once the whole file is read: stop assignments and destinations may be declared after the objects using them
        nodes.forEach(node -> addEntity(file, node, references, entities));
    }

    private void addEntity(String file, XmlNode node, FileReferences references, Map<String, NetexEntity> entities) {
        NetexEntityType type = NetexEntityType.fromElementName(node.name()).orElseThrow();
        Map<String, FieldValue> fields = new LinkedHashMap<>();

        put(fields, "internal-identifier", keyValue(node, "internal-identifier"));
        // Order of imported ids has no meaning
        put(fields, "imported-id", sortedList(keyValue(node, "imported-id")));
        put(fields, EXTERNAL_REF, keyValue(node, EXTERNAL_REF));

        switch (type) {
            case NETWORK -> {
                put(fields, "Name", node.textOf("Name"));
                // Order of lines in a network has no meaning
                putRefs(fields, "LineRef", childRefs(node.find("members"), "LineRef", "FlexibleLineRef").stream().sorted().toList());
            }
            case LINE -> {
                put(fields, "Name", node.textOf("Name"));
                put(fields, "ShortName", node.textOf("ShortName"));
                put(fields, "PublicCode", node.textOf("PublicCode"));
                put(fields, "TransportMode", node.textOf("TransportMode"));
                put(fields, "TransportSubmode", node.textOf("TransportSubmode"));
                put(fields, "Presentation.Colour", colour(node.textOf("Presentation", "Colour")));
                put(fields, "Presentation.TextColour", colour(node.textOf("Presentation", "TextColour")));
                put(fields, "route_sort_order", keyValue(node, "route_sort_order"));
            }
            case ROUTE -> {
                putRefs(fields, "LineRef", childRefs(node, "LineRef", "FlexibleLineRef"));
                put(fields, "DirectionType", node.textOf("DirectionType"));
                putRefs(fields, "DirectionRef", childRefs(node, "DirectionRef"));
                putRefs(fields, "pointsInSequence", orderedPoints(node).stream()
                        .map(point -> point.refOf("RoutePointRef"))
                        .filter(Objects::nonNull)
                        .toList());
            }
            case SERVICE_JOURNEY_PATTERN -> {
                putRefs(fields, "RouteRef", childRefs(node, "RouteRef"));
                String destinationRef = node.refOf("DestinationDisplayRef");
                putRefs(fields, "DestinationDisplayRef", childRefs(node, "DestinationDisplayRef"));
                put(fields, "DestinationDisplay.FrontText", references.destinations().get(destinationRef));
                putRefs(fields, "pointsInSequence", orderedPoints(node).stream()
                        .map(point -> point.refOf("ScheduledStopPointRef"))
                        .filter(Objects::nonNull)
                        .map(stopPointRef -> references.stops().getOrDefault(stopPointRef, stopPointRef))
                        .toList());
            }
            case STOP_PLACE -> {
                put(fields, "Name", node.textOf("Name"));
                // Quays are usually exported beside stop places, but NeTEx also allows them inside
                Optional.ofNullable(node.find("quays")).stream()
                        .flatMap(quays -> quays.children("Quay"))
                        .filter(quay -> quay.attribute("id") != null)
                        .forEach(quay -> addEntity(file, quay, references, entities));
            }
            case QUAY -> {
                put(fields, "Name", node.textOf("Name"));
                put(fields, "PublicCode", node.textOf("PublicCode"));
            }
        }

        NetexEntity entity = new NetexEntity(file, type, node.attribute("id"), StringUtils.trimToNull(keyValue(node, EXTERNAL_REF)), fields);
        entities.put(entity.key(), entity);
    }

    private static List<XmlNode> orderedPoints(XmlNode node) {
        XmlNode points = node.find("pointsInSequence");
        if (points == null) {
            return List.of();
        }
        // Stable sort: points without order stay in document order
        return points.children().stream()
                .sorted(Comparator.comparingInt(point -> {
                    String order = point.attribute("order");
                    return StringUtils.isNumeric(order) ? Integer.parseInt(order) : 0;
                }))
                .toList();
    }

    private static List<String> childRefs(XmlNode node, String... names) {
        if (node == null) {
            return List.of();
        }
        return node.children().stream()
                .filter(child -> Arrays.asList(names).contains(child.name()))
                .map(child -> child.attribute("ref"))
                .filter(Objects::nonNull)
                .toList();
    }

    private static String keyValue(XmlNode node, String key) {
        XmlNode keyList = node.find("keyList");
        if (keyList == null) {
            return null;
        }
        return keyList.children("KeyValue")
                .filter(keyValue -> key.equals(keyValue.textOf("Key")))
                .map(keyValue -> keyValue.textOf("Value"))
                .filter(StringUtils::isNotBlank)
                .collect(Collectors.joining(SEPARATOR));
    }

    private static String sortedList(String commaSeparatedValues) {
        return commaSeparatedValues == null ? null :
                Arrays.stream(commaSeparatedValues.split(",")).map(String::trim).sorted().collect(Collectors.joining(SEPARATOR));
    }

    private static String colour(String hexValue) {
        return StringUtils.isBlank(hexValue) ? null : "#" + StringUtils.removeStart(hexValue, "#").toUpperCase();
    }

    private static void put(Map<String, FieldValue> fields, String name, String value) {
        if (StringUtils.isNotBlank(value)) {
            fields.put(name, FieldValue.of(value));
        }
    }

    private static void putRefs(Map<String, FieldValue> fields, String name, List<String> refs) {
        if (!refs.isEmpty()) {
            fields.put(name, new FieldValue(String.join(SEPARATOR, refs),
                    refs.stream().map(NetexEntityReader::localId).collect(Collectors.joining(SEPARATOR))));
        }
    }

    /**
     * Part of a NeTEx id that follows the object type: LN_5 for LUMIPLAY:Line:LN_5:LOC, 30 for FR:01004:Quay:30:TAM
     */
    static String localId(String netexId) {
        String[] parts = netexId.split(":");
        for (int i = 1; i < parts.length - 1; i++) {
            // Object type is the first part made of letters only and starting with an uppercase then a lowercase letter
            if (parts[i].matches("[A-Z][a-z][A-Za-z]*")) {
                return parts[i + 1];
            }
        }
        return netexId;
    }

    /**
     * @param stops        quay (or stop place) by scheduled stop point
     * @param destinations destination text by destination display id
     */
    private record FileReferences(Map<String, String> stops, Map<String, String> destinations) {

        void addStopAssignment(XmlNode assignment) {
            String stopPointRef = assignment.refOf("ScheduledStopPointRef");
            String stopRef = Optional.ofNullable(assignment.refOf("QuayRef")).orElseGet(() -> assignment.refOf("StopPlaceRef"));
            if (stopPointRef != null && stopRef != null) {
                stops.put(stopPointRef, stopRef);
            }
        }

        void addDestinationDisplay(XmlNode destinationDisplay) {
            String id = destinationDisplay.attribute("id");
            String frontText = destinationDisplay.textOf("FrontText");
            if (id != null && frontText != null) {
                destinations.put(id, frontText);
            }
        }
    }
}
