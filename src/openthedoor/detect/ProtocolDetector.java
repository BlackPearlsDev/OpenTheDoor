package openthedoor.detect;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.regex.Pattern;

import static openthedoor.detect.ProtocolGuess.*;

/** Evidence for one read. No listener configuration, transport inference or stream state. */
public final class ProtocolDetector {
    private static final int DETECT_MAX = 16 * 1024;
    private static final int VIEW_MAX = 64 * 1024;
    private static final Pattern START = Pattern.compile(
            "(?:(?:GET|POST|PUT|DELETE|PATCH|OPTIONS|HEAD|TRACE|CONNECT) [!-~]+ HTTP/1\\.[01]"
                    + "|HTTP/1\\.[01] [1-5][0-9]{2}(?: [ -~]*)?)");
    private static final Pattern FIELD = Pattern.compile("[!#$%&'*+.^_|~0-9A-Za-z\\x60-]+");

    /** A probe borrows one bounded event. Never modify, retain or log the input.
     * Return null to let the next probe inspect the same bytes. */
    @FunctionalInterface
    interface Probe {
        Result inspect(byte[] data);
    }

    private static final List<Probe> PROBES = List.of(BinaryFrames::detect, ProtocolDetector::http,
            ProtocolDetector::structuredOrPlainText);

    private ProtocolDetector() {}

    /** Stable codes only. No raw fields or exception messages go into the event log. */
    public record Result(String format, String confidence, String reason, List<String> alternatives) {
        public Result {
            alternatives = List.copyOf(alternatives);
        }
    }

    static Result result(ProtocolGuess format, String confidence, String reason, ProtocolGuess... alternatives) {
        return new Result(format.name(), confidence, reason,
                alternatives.length == 0 ? List.of() : java.util.Arrays.stream(alternatives).map(Enum::name).toList());
    }

    public static Result detect(byte[] data) {
        if (data == null || data.length == 0) return result(EMPTY, "UNKNOWN", "INSUFFICIENT");
        if (data.length == 1) return result(BINARY, "UNKNOWN", "INSUFFICIENT");
        if (data.length > DETECT_MAX) return result(BINARY, "UNKNOWN", "LIMIT");
        for (Probe probe : PROBES) {
            Result match = probe.inspect(data);
            if (match != null) return match;
        }
        return result(BINARY, "UNKNOWN", "UNKNOWN");
    }

    private static Result structuredOrPlainText(byte[] data) {
        String text = text(data);
        if (text.isBlank()) return null;
        boolean terminated = data[data.length - 1] == 0;
        ProtocolGuess plain = terminated ? NULL_TERMINATED_TEXT : TEXT;
        char first = text.stripLeading().charAt(0);
        if (first == '{' || first == '[' || first == '<') {
            ProtocolGuess format = first == '<' ? (terminated ? XMLSOCKET : XML) : JSON;
            if (StructuredText.parse(text, first, false) != null) {
                return result(format, format == XMLSOCKET ? "MEDIUM" : "HIGH", "STRUCTURE", plain);
            }
            String trimmed = text.stripTrailing();
            if (!trimmed.endsWith(first == '<' ? ">" : first == '[' ? "]" : "}")) {
                return result(plain, "LOW", "INSUFFICIENT", format);
            }
        }
        return result(plain, text.length() < 4 ? "LOW" : "MEDIUM", "UTF8");
    }

    /** Presentation only. Invoke on a worker, using the complete original payload. */
    public static String pretty(byte[] data) {
        if (data == null || data.length == 0 || data.length > VIEW_MAX) return "";
        String text = text(data);
        if (text.isBlank()) return "";
        String view = StructuredText.parse(text, text.stripLeading().charAt(0), true);
        return view == null ? "" : view;
    }

    private static String text(byte[] data) {
        int size = data.length - (data[data.length - 1] == 0 ? 1 : 0);
        for (int i = 0; i < size; i++) {
            int b = data[i] & 255;
            if ((b < 32 && b != '\t' && b != '\n' && b != '\r') || b == 127) return "";
        }
        try {
            String s = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data, 0, size)).toString();
            for (int i = 0; i < s.length(); i++) {
                if (s.charAt(i) >= 128 && s.charAt(i) <= 159) return "";
            }
            return s.startsWith("\ufeff") ? s.substring(1) : s;
        } catch (CharacterCodingException e) {
            return "";
        }
    }

    private static Result http(byte[] data) {
        if (data[0] < 'A' || data[0] > 'Z') return null;
        int end = 0;
        while (end < data.length && data[end] != '\r' && data[end] != '\n') end++;
        if (end == data.length || data[end] != '\r') return null;
        String line = new String(data, 0, end, StandardCharsets.ISO_8859_1);
        if (!START.matcher(line).matches()) return null;
        String headers = new String(data, end, data.length - end, StandardCharsets.ISO_8859_1);
        int last = headers.indexOf("\r\n\r\n");
        if (last < 0) return result(TEXT, "LOW", "INSUFFICIENT", HTTP);
        boolean upgrade = false, connection = false, version = false, host = false, proof = false;
        boolean invalidUpgrade = false;
        boolean request = line.startsWith("GET ") && line.endsWith(" HTTP/1.1");
        boolean response = line.startsWith("HTTP/1.1 101");
        int fields = 0;
        for (int start = 2; start < last; ) {
            if (++fields > 128) return result(BINARY, "UNKNOWN", "LIMIT", HTTP);
            int next = headers.indexOf("\r\n", start);
            String field = headers.substring(start, next);
            start = next + 2;
            int colon = field.indexOf(':');
            if (colon < 1 || !FIELD.matcher(field.substring(0, colon)).matches()) return null;
            for (int i = colon + 1; i < field.length(); i++) {
                char ch = field.charAt(i);
                if ((ch < 32 && ch != '\t') || ch == 127) return null;
            }
            String name = field.substring(0, colon);
            String value = field.substring(colon + 1).trim();
            if (name.equalsIgnoreCase("Host")) host |= !value.isBlank();
            if (name.equalsIgnoreCase("Upgrade")) upgrade |= value.equalsIgnoreCase("websocket");
            if (name.equalsIgnoreCase("Connection")) {
                for (String token : value.split(",")) connection |= token.trim().equalsIgnoreCase("upgrade");
            }
            if (request && name.equalsIgnoreCase("Sec-WebSocket-Version")) {
                invalidUpgrade |= version || !value.equals("13");
                version = true;
            }
            if ((request && name.equalsIgnoreCase("Sec-WebSocket-Key"))
                    || (response && name.equalsIgnoreCase("Sec-WebSocket-Accept"))) {
                invalidUpgrade |= proof || !validProof(value, request ? 16 : 20);
                proof = true;
            }
        }
        if (upgrade && connection && proof && !invalidUpgrade) {
            return result(WEBSOCKET_HANDSHAKE, response || (version && host) ? "HIGH" : "MEDIUM", "HEADER", HTTP);
        }
        return result(HTTP, line.endsWith(" HTTP/1.1") && !host ? "MEDIUM" : "HIGH", "HEADER");
    }

    private static boolean validProof(String value, int size) {
        try {
            return value.length() == (size == 16 ? 24 : 28) && Base64.getDecoder().decode(value).length == size;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
