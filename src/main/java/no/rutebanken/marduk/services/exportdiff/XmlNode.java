package no.rutebanken.marduk.services.exportdiff;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Minimal in-memory XML element, ignoring namespaces. Used for one NeTEx object at a time, never for a whole file.
 */
class XmlNode {

    private final String name;
    private final Map<String, String> attributes = new HashMap<>();
    private final List<XmlNode> children = new ArrayList<>();
    private final StringBuilder text = new StringBuilder();

    private XmlNode(String name) {
        this.name = name;
    }

    /**
     * Reads the element the reader is positioned on, and leaves the reader on its end tag.
     */
    static XmlNode read(XMLStreamReader reader) throws XMLStreamException {
        XmlNode node = new XmlNode(reader.getLocalName());
        for (int i = 0; i < reader.getAttributeCount(); i++) {
            node.attributes.put(reader.getAttributeLocalName(i), reader.getAttributeValue(i));
        }
        while (reader.hasNext()) {
            switch (reader.next()) {
                case XMLStreamConstants.START_ELEMENT -> node.children.add(read(reader));
                case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA -> node.text.append(reader.getText());
                case XMLStreamConstants.END_ELEMENT -> {
                    return node;
                }
                default -> {
                    // comments and processing instructions are ignored
                }
            }
        }
        throw new XMLStreamException("Unexpected end of document in element " + node.name);
    }

    String name() {
        return name;
    }

    String attribute(String attributeName) {
        return attributes.get(attributeName);
    }

    /** Own text followed by the text of descendants, e.g. "localBus" for TransportSubmode/BusSubmode */
    String text() {
        return Stream.concat(Stream.of(text.toString().trim()), children.stream().map(XmlNode::text))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.joining(" "));
    }

    List<XmlNode> children() {
        return children;
    }

    Stream<XmlNode> children(String childName) {
        return children.stream().filter(child -> child.name.equals(childName));
    }

    /** First element matching the path, null if there is none */
    XmlNode find(String... path) {
        XmlNode current = this;
        for (String step : path) {
            current = current.children(step).findFirst().orElse(null);
            if (current == null) {
                return null;
            }
        }
        return current;
    }

    String textOf(String... path) {
        XmlNode node = find(path);
        return node == null ? null : node.text();
    }

    String refOf(String childName) {
        return children(childName).map(child -> child.attribute("ref")).filter(Objects::nonNull).findFirst().orElse(null);
    }
}
