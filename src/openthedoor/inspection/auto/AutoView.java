package openthedoor.inspection.auto;

import com.google.gson.*;
import com.google.re2j.Pattern;
import java.nio.charset.Charset;
import java.util.*;

import openthedoor.detect.ProtocolDetector;
import openthedoor.inspection.auto.AutoDecode.View;
import openthedoor.inspection.binary.BinaryTools;
import openthedoor.util.HexDump;

import static java.nio.charset.StandardCharsets.*;

/** Private local rendering. Only fixed labels and shapes go into list previews. */
final class AutoView {
    private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().serializeNulls().disableHtmlEscaping().create();
    private static final String MASK = "•••";
    private static final Set<String> PREVIEW_KEYS = Set.of("action", "type", "event", "message", "status",
            "ok", "success", "data", "items", "score", "level", "position", "x", "y", "name", "count", "result",
            "move", "round", "kind", "value", "state", "delta", "stage", "text", "op", "opcode", "time");
    private static final Set<String> SIGNALS = Set.of("PING", "PONG", "HELLO", "READY", "OK", "ACK",
            "CONNECT", "START", "STOP", "JOIN", "LEAVE", "MOVE", "GET", "POST", "ERROR", "SUCCESS");
    private static final Pattern PRIVATE = Pattern.compile("(?i)pass(word|phrase|wd)?|mot.?de.?passe|secret|"
            + "auth|bearer|cookie|session|credential|token|key|csrf|jwt|login|password|pwd|e[.-]?mail|"
            + "signature|private|access[_. -]?id|nonce|[a-z0-9._%+-]+@[a-z0-9.-]+|[a-z0-9_+/=-]{24,}");
    private static final int DUMP_LIMIT = 2048;

    private AutoView() {}

    static String clean(String value) {
        var safe = new StringBuilder(Math.min(value.length(), 16386));
        for (int i = 0; i < value.length() && safe.length() <= 16384; ) {
            int c = value.codePointAt(i);
            i += Character.charCount(c);
            if ((Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t')
                    || Character.getType(c) == Character.FORMAT || Character.getType(c) == Character.SURROGATE)
                c = 0xfffd;
            safe.appendCodePoint(c);
        }
        return safe.toString();
    }

    private static boolean secret(String value) { return PRIVATE.matcher(value).find(); }

    static String privateText(String value, boolean sensitive) {
        // Inspect beyond the visible prefix to catch credentials straddling its last line.
        // Never run the display redactor over a multi-megabyte string for a short view.
        String visible = value.length() > 16640 ? value.substring(0, 16640) : value;
        return !sensitive && secret(visible) ? MASK : visible;
    }

    static View binary(byte[] data, boolean sensitive, String note) {
        int n = Math.min(data.length, DUMP_LIMIT);
        String content;
        if (!sensitive && secret(new String(data, 0, n, ISO_8859_1).replace("\u0000", ""))) {
            // Do not leak a masked ASCII credential through the adjacent hex column.
            content = MASK;
        } else {
            content = HexDump.pretty(n == data.length ? data : Arrays.copyOf(data, n), n);
            if (n < data.length) content += "…";
        }
        return new View("UNKNOWN", "BINARY", "HEX · …", content, data.length > n ? "PREVIEW_LIMIT" : note);
    }

    static View render(byte[] data, String hint, boolean complete, boolean sensitive) {
        if (data.length == 0) return new View("UNKNOWN", "UNKNOWN", "∅", "∅", "UNKNOWN");
        String utf16 = encoding(data, hint);
        if (!utf16.isEmpty() && BinaryTools.decode(data, utf16).status().equals("VALID")) {
            String text = new String(data, Charset.forName(utf16));
            if (text.startsWith("\ufeff")) text = text.substring(1);
            if (readable(text)) {
                boolean guessed = !hint.startsWith("UTF") && !utf16.equals("UTF-16");
                return structuredOrPlain(text.getBytes(UTF_8), utf16, guessed ? "UNKNOWN" :
                        complete ? "DECODED" : "FRAGMENT", sensitive);
            }
        }
        return structuredOrPlain(data, "", complete ? "DECODED" : "FRAGMENT", sensitive);
    }

    private static String encoding(byte[] data, String hint) {
        if (data.length < 2 || (data.length & 1) != 0) return "";
        if (data[0] == -1 && data[1] == -2 || data[0] == -2 && data[1] == -1) return "UTF-16";
        if (hint.equals("UTF-16LE") || hint.equals("UTF16LE")) return "UTF-16LE";
        if (hint.equals("UTF-16BE") || hint.equals("UTF16BE")) return "UTF-16BE";
        // Require at least four printable ASCII code units in a consistent byte order.
        if (data.length < 8) return "";
        int low = data[0] == 0 ? 1 : 0;
        for (int i = 0; i < data.length; i += 2)
            if (data[i + 1 - low] != 0 || data[i + low] < 32 || data[i + low] > 126) return "";
        return low == 0 ? "UTF-16LE" : "UTF-16BE";
    }

    private static boolean readable(String text) {
        return !text.isBlank() && text.codePoints().noneMatch(c -> Character.isISOControl(c)
                && c != '\n' && c != '\r' && c != '\t');
    }

    private static View structuredOrPlain(byte[] data, String textFormat, String note, boolean sensitive) {
        int at = data.length >= 3 && data[0] == -17 && data[1] == -69 && data[2] == -65 ? 3 : 0;
        while (at < data.length && (data[at] == ' ' || data[at] == '\r' || data[at] == '\n' || data[at] == '\t')) at++;
        if (at < data.length && (data[at] == '{' || data[at] == '[')
                && BinaryTools.decode(data, "JSON").status().equals("VALID"))
            return json(data, sensitive);
        if (at < data.length && data[at] == '<' && BinaryTools.decode(data, "XML").status().equals("VALID")) {
            var pretty = ProtocolDetector.pretty(data);
            if (pretty.isEmpty()) pretty = new String(data, UTF_8);
            return new View("XML", "READABLE", "<…>", privateText(pretty, sensitive), "DECODED");
        }
        var plain = BinaryTools.decode(data, "UTF8");
        if (plain.status().equals("VALID")) {
            String value = new String(data, UTF_8);
            if (value.startsWith("\ufeff")) value = value.substring(1);
            if (readable(value)) {
                var preview = value.length() <= 16 && SIGNALS.contains(value.strip()) ? value.strip() : "« … »";
                return new View(textFormat.isEmpty() ? plain.format() : textFormat, "READABLE", preview,
                        privateText(value, sensitive), note);
            }
        }
        return binary(data, sensitive, note.equals("FRAGMENT") ? "FRAGMENT" : "BINARY");
    }

    /** Called only after BinaryTools has checked strict grammar, depth, keys and numeric limits. */
    static View json(byte[] data, boolean sensitive) {
        var value = JsonParser.parseString(new String(data, UTF_8));
        return document(value,"JSON",sensitive,"DECODED");
    }

    static View document(JsonElement value, String format, boolean sensitive, String note) {
        String preview = "[ … ]";
        if (value.isJsonObject()) {
            var keys = value.getAsJsonObject().keySet();
            var shown = new StringJoiner(", ", "{ ", " }");
            keys.stream().filter(PREVIEW_KEYS::contains).limit(3).forEach(key -> shown.add(key + ": …"));
            if (shown.length() == 4 && !keys.isEmpty()) shown.add("…");
            preview = shown.toString();
        }
        if (!sensitive) value = masked(value);
        return new View(format, "READABLE", preview, PRETTY.toJson(value), note);
    }

    private static JsonElement masked(JsonElement source) {
        if (source.isJsonObject()) {
            var object = new JsonObject();
            for (var entry : source.getAsJsonObject().entrySet()) {
                String name = entry.getKey();
                object.add(name, secret(name) ? new JsonPrimitive(MASK) : masked(entry.getValue()));
            }
            return object;
        }
        if (source.isJsonArray()) {
            var array = new JsonArray();
            for (var item : source.getAsJsonArray()) array.add(masked(item));
            return array;
        }
        if (source.isJsonPrimitive() && secret(source.getAsString())) return new JsonPrimitive(MASK);
        return source;
    }
}
