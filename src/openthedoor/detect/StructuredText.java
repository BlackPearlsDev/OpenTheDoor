package openthedoor.detect;

import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.IOException;
import java.io.StringReader;
import java.io.Writer;

/** Separate grammar validation from the optional, bounded presentation step. */
final class StructuredText {
    private static final int MAX_DEPTH = 32;

    private StructuredText() {}

    /** A null return means no valid view. Validation alone never produces payload text. */
    static String parse(String text, char first, boolean pretty) {
        try {
            return switch (first) {
                case '{', '[' -> json(text, pretty);
                case '<' -> xml(text, pretty);
                default -> null;
            };
        } catch (IOException | SAXException | ParserConfigurationException | TransformerException
                 | IllegalArgumentException | IllegalStateException e) {
            return null;
        }
    }

    private static String json(String text, boolean pretty) throws IOException {
        try (var in = new JsonReader(new StringReader(text))) {
            in.setStrictness(Strictness.STRICT);
            in.setNestingLimit(MAX_DEPTH);
            // skipValue() skips parts of string validation. Consume all tokens in both modes.
            var out = pretty ? new View() : null;
            var writer = new JsonWriter(pretty ? out : Writer.nullWriter());
            if (pretty) writer.setIndent("  ");
            while (true) {
                switch (in.peek()) {
                    case BEGIN_ARRAY -> { in.beginArray(); writer.beginArray(); }
                    case END_ARRAY -> { in.endArray(); writer.endArray(); }
                    case BEGIN_OBJECT -> { in.beginObject(); writer.beginObject(); }
                    case END_OBJECT -> { in.endObject(); writer.endObject(); }
                    case NAME -> writer.name(in.nextName());
                    case STRING -> writer.value(in.nextString());
                    case NUMBER -> writer.jsonValue(in.nextString());
                    case BOOLEAN -> writer.value(in.nextBoolean());
                    case NULL -> { in.nextNull(); writer.nullValue(); }
                    case END_DOCUMENT -> { writer.close(); return pretty ? out.text.toString() : ""; }
                }
            }
        }
    }

    private static String xml(String text, boolean pretty)
            throws ParserConfigurationException, IOException, SAXException, TransformerException {
        var factory = DocumentBuilderFactory.newDefaultNSInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        factory.setAttribute("jdk.xml.maxElementDepth", MAX_DEPTH);
        factory.setAttribute("jdk.xml.elementAttributeLimit", 128);
        factory.setAttribute("jdk.xml.maxXMLNameLimit", 256);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        var reader = factory.newDocumentBuilder();
        reader.setErrorHandler(new DefaultHandler());
        reader.setEntityResolver((id, url) -> { throw new SAXException(); });
        var document = reader.parse(new InputSource(new StringReader(text)));
        if (!pretty) return "";
        var transformers = TransformerFactory.newDefaultInstance();
        transformers.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        transformers.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        transformers.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
        var transformer = transformers.newTransformer();
        transformer.setOutputProperty(OutputKeys.METHOD, "xml");
        transformer.setOutputProperty(OutputKeys.INDENT, "yes");
        transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
        var out = new View();
        transformer.transform(new DOMSource(document), new StreamResult(out));
        return out.text.toString();
    }

    private static final class View extends Writer {
        private final StringBuilder text = new StringBuilder();

        @Override public void write(char[] chars, int start, int count) throws IOException {
            if (count > 256 * 1024 - text.length()) throw new IOException();
            text.append(chars, start, count);
        }

        @Override public void flush() {}
        @Override public void close() {}
    }
}
