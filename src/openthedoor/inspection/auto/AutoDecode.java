package openthedoor.inspection.auto;

import java.util.*;
import java.util.concurrent.CancellationException;

import openthedoor.detect.ProtocolDetector;
import openthedoor.discovery.decode.Decoder;
import openthedoor.inspection.binary.BinaryTools;
import openthedoor.inspection.binary.BinaryTools.Message;

import static java.nio.charset.StandardCharsets.ISO_8859_1;

/**
 * Interprets one contiguous byte window in one direction. No port heuristics,
 * storage, logging or lookup. Offsets and sizes always refer to the input,
 * including for dechunked, unmasked and inflated bodies.
 */
public final class AutoDecode {
    public record Part(int offset, int size, String format, String category,
                       String preview, String content, String note) {}
    private static final int PART_LIMIT = 512;
    private static final Set<String> OPAQUE = Set.of("TLS", "WSS", "HTTPS", "QUIC", "DTLS");
    private static final Set<String> WRAPPERS = Set.of("GZIP", "ZLIB", "DEFLATE");
    private static final Set<String> METHODS = Set.of(
            "GET ", "POST ", "PUT ", "DELETE ", "CONNECT ", "PATCH ", "OPTIONS ", "TRACE ", "HEAD ", "HTTP/1.");
    private final byte[] source;
    private final boolean sensitive;
    private final List<Part> parts = new ArrayList<>();
    private int expanded;

    private AutoDecode(byte[] source, boolean sensitive) {
        this.source = source;
        this.sensitive = sensitive;
    }

    /**
     * complete means that the caller has a known boundary (e.g. a datagram).
     * A socket read or the last available TCP byte does not establish one.
     * Text from details is private. Previews never contain arbitrary payload strings.
     */
    public static List<Part> decode(byte[] bytes, String hint, boolean complete, boolean sensitive) {
        Objects.requireNonNull(bytes);
        if (bytes.length == 0) return List.of();
        if (bytes.length > BinaryTools.MAX_BYTES)
            return List.of(new Part(0, bytes.length, "UNKNOWN", "UNKNOWN", "…", "", "TRUNCATED"));
        check();
        var run = new AutoDecode(bytes, sensitive);
        try {
            run.read(Objects.toString(hint, "").toUpperCase(Locale.ROOT), complete);
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (RuntimeException invalid) {
            // A failed convenience view must not replace the source or interrupt collection.
            return List.of(new Part(0, bytes.length, "UNKNOWN", "UNKNOWN", "…", "", "UNKNOWN"));
        }
        return List.copyOf(run.parts);
    }

    private static void check() {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
    }

    private boolean full() {
        check();
        // Keep a slot for a single explicit remainder when a limit is reached.
        return parts.size() >= PART_LIMIT - 1;
    }

    private void read(String hint, boolean complete) {
        if (OPAQUE.contains(hint) || tlsRecord()) {
            String type = hint.equals("QUIC") || hint.equals("DTLS") ? hint : "TLS";
            parts.add(new Part(0, source.length, type, "ENCRYPTED", "•••", "", "ENCRYPTED"));
            return;
        }
        if (WRAPPERS.contains(hint)) {
            add(0, source.length, body(source, hint, complete));
            return;
        }
        if (hint.equals("DNS_TCP")) {
            int cursor = 0;
            for (var hit : BinaryTools.frame(source, "U16_BE", 0, "").parts()) {
                if (full()) break;
                int end = hit.offset() + hit.length();
                if (!dns(cursor, end, true)) break;
                cursor = end;
            }
            remainder(cursor);
            return;
        }
        if (hint.equals("DNS") && dns(0, source.length, false)) return;
        String start = new String(source, 0, Math.min(12, source.length), ISO_8859_1);
        if (METHODS.stream().anyMatch(start::startsWith) && http(hint.equals("HTTP_WEBSOCKET_CLIENT"))) return;
        if (hint.equals("WS") || hint.startsWith("WEBSOCKET")) {
            websocket(0, hint);
            return;
        }
        if (terminatedDocuments() || jsonSequence()) return;
        add(0, source.length, body(source, hint, complete));
    }

    // A delimiter alone is only a hypothesis. Require the entire window to be
    // exhausted and every item to independently pass a structured decoder.
    private boolean terminatedDocuments() {
        int at = whitespace(0);
        if (source[source.length - 1] != 0 || at + 1 >= source.length || source[at + 1] == 0
                || !container(at) && source[at] != '<') return false;
        var frames = BinaryTools.frame(source, "DELIMITER", 0, "00");
        if (frames.consumed() != source.length || frames.parts().size() > 32) return false;
        var views = new ArrayList<View>();
        for (var hit : frames.parts()) {
            check();
            var value = slice(hit.offset(), hit.offset() + hit.length());
            View view = AutoView.render(value, "", true, sensitive);
            if (!view.format.equals("XML") && !view.format.equals("JSON")) return false;
            views.add(view);
        }
        for (int i = 0; i < views.size(); i++) {
            var hit = frames.parts().get(i);
            add(hit.offset(), hit.length() + 1, views.get(i));
        }
        return true;
    }

    // Only a contextual indication. A three-byte prefix alone is insufficient.
    private boolean tlsRecord() {
        if (source.length < 5 || source[1] != 3 || (source[2] & 255) > 3) return false;
        int n = (source[3] & 255) * 256 + (source[4] & 255);
        if (n == 0 || n > 18432 || n > source.length - 5) return false;
        if (source[0] == 22) return ProtocolDetector.detect(source).format().equals("TLS_HANDSHAKE");
        if (source[0] != 23) return false;
        // A trailing block of unrelated bytes invalidates an uncorroborated match.
        int pos = 5 + n;
        while (pos < source.length) {
            if (source.length - pos < 5 || source[pos] < 20 || source[pos] > 23
                    || source[pos + 1] != 3 || (source[pos + 2] & 255) > 3) return false;
            n = (source[pos + 3] & 255) * 256 + (source[pos + 4] & 255);
            if (n == 0 || n > 18432 || n > source.length - pos - 5) return false;
            pos += 5 + n;
        }
        return true;
    }

    private boolean dns(int start, int end, boolean tcp) {
        var result = Decoder.dnsPayload(slice(start, end), tcp);
        if (!result.status().equals("VALID") || result.dns().isEmpty()) return false;
        var view = new StringBuilder();
        var first = result.dns().getFirst();
        if (first.response()) view.append("RCODE ").append(first.rcode()).append('\n');
        for (var row : result.dns()) {
            view.append(row.type()).append("   ").append(AutoView.privateText(row.name(), sensitive));
            if (!row.value().isEmpty())
                view.append(" → ").append(AutoView.privateText(row.value(), sensitive)).append("   TTL ").append(row.ttl());
            view.append('\n');
        }
        add(start, end - start, new View("DNS", "READABLE", first.type() + "   …", view.toString(), "DECODED"));
        return true;
    }

    private boolean http(boolean confirmedPeerUpgrade) {
        var decoded = BinaryTools.decode(source, "HTTP");
        int cursor = 0;
        for (Message message : decoded.messages()) {
            if (full() || !message.status().equals("VALID") || message.offset() != cursor) break;
            int end = cursor + message.length();
            var first = message.fields().getFirst();
            String summary = first.name().equals("HTTP_STATUS") ? "HTTP " + first.value() : first.value() + " …";
            var header = new StringBuilder();
            String encoding = "";
            boolean upgrade = false;
            for (var field : message.fields()) {
                if (field.name().equals("HTTP_BODY") || field.name().startsWith("HTTP_CHUNK")
                        && !field.name().equals("HTTP_CHUNKED")) break;
                String line = new String(source, field.offset(), field.length(), ISO_8859_1);
                if (line.regionMatches(true, 0, "Content-Encoding:", 0, 17))
                    encoding = encoding.isEmpty() ? line.substring(17).strip().toUpperCase(Locale.ROOT) : "UNSUPPORTED";
                if (field.name().equals("HTTP_UPGRADE")) upgrade = true;
                if (sensitive) header.append(line).append('\n');
            }
            if (!sensitive) header.append(summary).append('\n');
            byte[] data = message.body();
            View detail = new View("HTTP", "READABLE", summary, header.toString(), "DECODED");
            if (data.length > 0) {
                if (encoding.equals("DEFLATE") && BinaryTools.decode(data, "AUTO").format().equals("ZLIB"))
                    encoding = "ZLIB";
                View nested = encoding.isEmpty() || encoding.equals("IDENTITY") || WRAPPERS.contains(encoding)
                        ? body(data, encoding, true) : AutoView.binary(data, sensitive, "UNKNOWN");
                detail = nested.wrap("HTTP", header + "\n", summary + " · ");
            }
            add(cursor, message.length(), detail);
            cursor = end;
            if (upgrade && end < source.length) {
                // A request alone cannot establish that the peer accepted the upgrade.
                boolean response = first.name().equals("HTTP_STATUS") && first.value().equals("101");
                boolean request = first.name().equals("HTTP_REQUEST") && first.value().equals("GET");
                var proof = ProtocolDetector.detect(slice(message.offset(), end));
                if ((response || request && confirmedPeerUpgrade) && proof.confidence().equals("HIGH")
                        && proof.format().equals("WEBSOCKET_HANDSHAKE")) {
                    websocket(cursor, response ? "WEBSOCKET_SERVER" : "WEBSOCKET_CLIENT");
                    return true;
                }
                break;
            }
        }
        if (cursor == 0) return false;
        remainder(cursor);
        return true;
    }

    private void websocket(int start, String hint) {
        var wire = BinaryTools.decode(slice(start, source.length), hint);
        int cursor = start;
        for (Message msg : wire.messages()) {
            if (full()) break;
            // Do not list frames again when the reader has assembled their payload.
            // A control frame inside a fragmented message is covered by its input span.
            if (start + msg.offset() != cursor) continue;
            if (msg.kind().startsWith("WS_MESSAGE_")) {
                add(cursor, msg.length(), body(msg.body(), "", true).wrap("WEBSOCKET", "", ""));
            } else if (Set.of("WS_FRAME_PING", "WS_FRAME_PONG", "WS_FRAME_CLOSE").contains(msg.kind())) {
                String type = msg.kind().substring("WS_FRAME_".length());
                add(cursor, msg.length(), new View("WEBSOCKET", "READABLE", type, type, "DECODED"));
            } else continue;
            cursor += msg.length();
        }
        remainder(cursor);
    }

    // Find candidate object/array boundaries only from the beginning of the region.
    // Each candidate still has to pass the inspector's strict complete grammar.
    private boolean jsonSequence() {
        int at = whitespace(0);
        if (!container(at)) return false;
        // Keep only recent candidate ends. A long-lived stream must not leave the
        // list stuck on its first messages. Never substitute a count for bytes.
        int[] ends = new int[PART_LIMIT - 1];
        int count = 0;
        while (container(at)) {
            if ((count & 255) == 0) check();
            int depth = 0;
            boolean quoted = false;
            do {
                byte c = source[at++];
                if (quoted && c == '\\' && at < source.length) at++;
                else if (c == '"') quoted = !quoted;
                else if (!quoted) {
                    if (c == '{' || c == '[') depth++;
                    if (c == '}' || c == ']') depth--;
                }
            } while (depth > 0 && at < source.length);
            if (depth != 0) break;
            int end = whitespace(at);
            if (end != source.length && !container(end)) break;
            ends[count++ % ends.length] = end;
            at = end;
        }
        int first = Math.max(0, count - (ends.length - 1));
        int begin = 0;
        if (first > 0) {
            begin = ends[(first - 1) % ends.length];
            parts.add(new Part(0, begin, "UNKNOWN", "UNKNOWN", "…", "", "TRUNCATED"));
        }
        for (int i = first; i < count; i++) {
            check();
            int end = ends[i % ends.length];
            byte[] value = slice(begin, end);
            if (!BinaryTools.decode(value, "JSON").status().equals("VALID")) break;
            add(begin, value.length, AutoView.json(value, sensitive));
            begin = end;
        }
        if (begin == 0) return false;
        if (begin < source.length) {
            byte[] tail = slice(begin, source.length);
            add(begin, tail.length, AutoView.render(tail, "", false, sensitive));
        }
        return true;
    }

    private int whitespace(int at) {
        while (at < source.length && (source[at] == ' ' || source[at] == '\r'
                || source[at] == '\n' || source[at] == '\t')) at++;
        return at;
    }

    private boolean container(int at) {
        return at < source.length && (source[at] == '{' || source[at] == '[');
    }

    private byte[] slice(int from, int to) {
        return from == 0 && to == source.length ? source : Arrays.copyOfRange(source, from, to);
    }

    private void remainder(int start) {
        if (start == source.length) return;
        byte[] tail = slice(start, source.length);
        var note = full() ? "TRUNCATED" : "FRAGMENT";
        add(start, tail.length, AutoView.binary(tail, sensitive, note));
    }

    /** At most two successful expansions. No blind probes for raw DEFLATE. */
    private View body(byte[] input, String hint, boolean complete) {
        byte[] bytes = input;
        var wrappers = new ArrayList<String>(2);
        while (bytes.length > 0 && wrappers.size() < 2 && expanded < BinaryTools.MAX_BYTES) {
            String compression = WRAPPERS.contains(hint) ? hint : "AUTO";
            // Avoid invoking the inflater for arbitrary uncompressed text.
            if (compression.equals("AUTO") && (bytes.length < 2 || bytes[0] != 31 && (bytes[0] & 15) != 8)) break;
            var result = BinaryTools.inflate(bytes, compression, wrappers.size(), () -> false);
            if (!result.status().equals("VALID")) {
                if (WRAPPERS.contains(hint)) return AutoView.binary(bytes, sensitive, "UNKNOWN");
                break;
            }
            var unpacked = result.bytes();
            if (unpacked.length > 128L * input.length || unpacked.length > BinaryTools.MAX_BYTES - expanded) break;
            expanded += unpacked.length;
            wrappers.add(result.format());
            bytes = unpacked;
            hint = "";
        }
        View view = AutoView.render(bytes, hint, complete || !wrappers.isEmpty(), sensitive);
        if (wrappers.isEmpty()) return view;
        return new View(String.join(" → ", wrappers) + " → " + view.format, view.category,
                view.preview, view.content, view.note.equals("TRUNCATED") ? "TRUNCATED" : "COMPRESSED");
    }

    record View(String format, String category, String preview, String content, String note) {
        View wrap(String label, String intro, String hint) {
            return new View(label + " → " + format, category, hint + preview, intro + content, note);
        }
    }

    private void add(int start, int count, View view) {
        final int chars = 16384;
        String content = AutoView.clean(view.content);
        boolean cut = content.length() > chars;
        if (cut) {
            int at = Character.isHighSurrogate(content.charAt(chars - 1)) ? chars - 1 : chars;
            content = content.substring(0, at) + "\n…";
        }
        parts.add(new Part(start, count, view.format, view.category, view.preview, content,
                cut ? "TRUNCATED" : view.note));
    }
}
