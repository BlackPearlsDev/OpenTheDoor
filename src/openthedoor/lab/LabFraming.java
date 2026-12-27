package openthedoor.lab;

import java.io.ByteArrayOutputStream;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import openthedoor.inspection.binary.BinaryTools;

import static openthedoor.lab.Protocol.*;

/** Direction-local framing. A prefix is never evidence for resynchronising across missing bytes. */
public final class LabFraming {
    private static final int FRAME = BinaryTools.MAX_BYTES, WINDOW = 16 * FRAME, PARTS = 65536;
    private static final List<String> KINDS =
            List.of("SINGLE", "FIXED", "LENGTH", "VARINT", "DELIMITER", "CRLF", "NUL", "JSON");

    private LabFraming() {}

    public static List<String> kinds() { return KINDS; }

    public static void validate(Framing f) {
        require(f != null && f.kind() != null && KINDS.contains(f.kind()), "FRAMING_KIND");
        require(f.min() >= 1 && f.min() <= f.max() && f.max() <= FRAME, "FRAME_BOUNDS");
        require("BE".equals(f.order()) || "LE".equals(f.order()), "FRAME_ORDER");
        require(f.width() == 1 || f.width() == 2 || f.width() == 4, "FRAME_WIDTH");
        require(f.offset() >= 0 && f.offset() < f.max() && f.header() >= 0 && f.header() <= f.max(),
                "FRAME_HEADER");
        require(f.size() >= 0 && f.size() <= FRAME, "FRAME_SIZE");
        require(f.delimiter() != null && f.delimiter().length() <= 192, "FRAME_DELIMITER");
        if (f.kind().equals("FIXED")) require(f.size() >= f.min() && f.size() <= f.max(), "FRAME_SIZE");
        if (prefix(f)) {
            int need = f.offset() + (f.kind().equals("LENGTH") ? f.width() : 1);
            require(need <= f.max() && (f.header() == 0 || f.header() >= need), "FRAME_HEADER");
            boolean fixed = f.kind().equals("LENGTH");
            int capacity = (f.header() == 0 ? f.max() : f.header()) - f.offset();
            int width = fixed ? f.width() : Math.min(3, capacity);
            int header = f.header() == 0 ? f.offset() + width : f.header();
            long highest = (1L << (width * (fixed ? 8 : 7))) - 1;
            require(highest + (f.inclusive() ? 0 : header) >= Math.max(f.min(), header), "FRAME_BOUNDS");
        }
        require(delimiter(f).length <= f.max(), "FRAME_DELIMITER");
    }

    private static void require(boolean valid, String code) {
        if (!valid) throw new IllegalArgumentException(code);
    }

    private static boolean prefix(Framing f) {
        return f.kind().equals("LENGTH") || f.kind().equals("VARINT");
    }

    private static byte[] delimiter(Framing f) {
        return switch (f.kind()) {
            case "CRLF" -> new byte[]{13, 10};
            case "NUL" -> new byte[]{0};
            case "DELIMITER" -> {
                String s = f.delimiter().strip().replace(" ", "");
                require(!s.isEmpty() && s.length() <= 128 && (s.length() & 1) == 0
                        && s.matches("[a-fA-F0-9]+"), "FRAME_DELIMITER");
                yield HexFormat.of().parseHex(s);
            }
            default -> new byte[0];
        };
    }

    public record Fragment(int offset, byte[] bytes, boolean conflicting) {}

    public static Split split(Framing f, byte[] bytes, BooleanSupplier cancel) {
        return splitFragments(f, List.of(new Fragment(0, bytes, false)), cancel);
    }

    /** Remaining is the count of supplied bytes not assigned to complete frames, including after a gap. */
    public static Split splitFragments(Framing f, List<Fragment> fragments, BooleanSupplier cancel) {
        require(fragments.size() <= PARTS, "FRAGMENT_LIMIT");
        int total = 0, conflict = Integer.MAX_VALUE;
        long extent = 0;
        for (Fragment fragment : fragments) {
            if (fragment.conflicting() || fragment.offset() < extent)
                conflict = Math.min(conflict, fragment.offset());
            extent = (long)fragment.offset() + fragment.bytes().length;
            require(fragment.bytes().length <= WINDOW - total, "WINDOW_LIMIT");
            total += fragment.bytes().length;
        }
        var parts = new ArrayList<Part>();
        var cursor = new Cursor(f, parts::add, cancel, PARTS);
        for (Fragment fragment : fragments) {
            cursor.accept(fragment.offset(), fragment.bytes(), fragment.conflicting());
            if (cursor.failed()) break;
        }
        String status = cursor.finish();
        int consumed = cursor.consumed();
        if (conflict < Integer.MAX_VALUE) {
            // A late conflicting observation can invalidate a previously complete frame.
            while (!parts.isEmpty() && consumed > conflict) consumed = parts.removeLast().offset();
            status = "CONFLICTING";
        }
        return new Split(parts, total - consumed, status);
    }

    /**
     * Streaming interface for verified contiguous fragments from one direction. Coordinates are relative
     * to the selected origin. Supply ordered, de-duplicated bytes, call finish once at end of input.
     * Retain original data independently. Discard provisional observations on a late conflict.
     * No buffering of bodies except for strict JSON verification.
     */
    public static final class Cursor {
        private final Framing f;
        private final BooleanSupplier cancel;
        private final Consumer<Part> sink;
        private final byte[] delimiter;
        private final int[] fallback;
        private final ByteArrayOutputStream json;
        private final int limit;
        private final byte[] stack = new byte[32];
        private int start, position, header, target, matched, depth, frames;
        private long value;
        private boolean quoted, escaped, closed, ended;
        private String error;
        private long since;

        public Cursor(Framing f, Consumer<Part> sink, BooleanSupplier cancel) {
            this(f, sink, cancel, Integer.MAX_VALUE);
        }

        private Cursor(Framing f, Consumer<Part> sink, BooleanSupplier cancel, int limit) {
            validate(f);
            this.f = f;
            this.limit = limit;
            this.sink = Objects.requireNonNull(sink);
            this.cancel = Objects.requireNonNull(cancel);
            delimiter = delimiter(f);
            fallback = new int[delimiter.length];
            for (int i = 1, n = 0; i < delimiter.length; i++) {
                while (n > 0 && delimiter[i] != delimiter[n]) n = fallback[n - 1];
                fallback[i] = delimiter[i] == delimiter[n] ? ++n : 0;
            }
            json = f.kind().equals("JSON") ? new ByteArrayOutputStream() : null;
            reset();
        }

        public int consumed() { return start; }
        public boolean failed() { return error != null; }

        private void reset() {
            if (json != null) json.reset();
            closed = quoted = escaped = false;
            depth = header = matched = 0;
            value = 0;
            target = f.kind().equals("FIXED") ? f.size() : 0;
        }

        private void check() {
            LabFraming.check(cancel);
            if (System.nanoTime() - since > 5_000_000_000L) error = "TIME_LIMIT";
        }

        public void accept(int offset, byte[] bytes, boolean conflicting) {
            if (ended || failed()) throw new IllegalStateException("FRAMING_ENDED");
            since = System.nanoTime();
            check();
            if (conflicting || offset < position) error = "CONFLICTING";
            else if (offset > position) error = "GAPPED";
            else if (bytes.length > Integer.MAX_VALUE - position) error = "OFFSET_LIMIT";
            for (int i = 0; i < bytes.length && !failed(); i++) {
                if ((i & 4095) == 0) check();
                if (failed()) break;
                if (closed && !white(bytes[i])) emit();
                if (frames >= limit) error = "PART_LIMIT";
                if (failed()) break;
                int size = ++position - start;
                if (size > f.max()) { error = "INVALID"; break; }
                if (json != null) jsonByte(bytes[i]);
                else if (delimiter.length > 0) delimiterByte(bytes[i], size);
                else if (target == 0 && size > f.offset() && prefix(f)) lengthByte(bytes[i] & 255, size);
                if (target == size && !failed()) emit();
            }
        }

        /** Live streams can commit a closed JSON value immediately. Any subsequent whitespace
         * belongs to the next value. The same grammar and size checks still apply. */
        public void flushJson() {
            if (ended || failed()) throw new IllegalStateException("FRAMING_ENDED");
            if (closed) emit();
        }

        public String finish() {
            if (ended) throw new IllegalStateException("FRAMING_ENDED");
            ended = true;
            LabFraming.check(cancel);
            if (!failed() && position > start && (closed || f.kind().equals("SINGLE"))) emit();
            if (failed()) return error;
            return start == position && frames > 0 ? "SUCCESS" : "INCOMPLETE";
        }

        private void emit() {
            int length = position - start;
            if (length < f.min() || length > f.max()) { error = "INVALID"; return; }
            if (json != null) {
                var parsed = BinaryTools.decode(json.toByteArray(), "JSON");
                if (!parsed.status().equals("VALID")) {
                    error = parsed.issue().equals("FIELD_LIMIT") ? "UNSUPPORTED" : "INVALID";
                    return;
                }
            }
            sink.accept(new Part(start, length, start + header, length - header - delimiter.length, "SUCCESS"));
            frames++;
            start = position;
            reset();
        }

        private void lengthByte(int b, int size) {
            int index = size - 1 - f.offset();
            if (f.kind().equals("VARINT")) {
                value |= (long)(b & 127) << (7 * index);
                if (b >= 128) {
                    if (index >= 2 || size == f.max() || size == f.header()) error = "INVALID";
                    return;
                }
                if (index > 0 && b == 0) { error = "INVALID"; return; }
            } else {
                if (f.order().equals("BE")) value = (value << 8) | b;
                else value |= (long)b << (8 * index);
                if (index + 1 < f.width()) return;
            }
            header = f.header() == 0 ? size : f.header();
            long length = value + (f.inclusive() ? 0 : header);
            if (length < header || length < f.min() || length > f.max()) error = "INVALID";
            else target = (int)length;
        }

        private void delimiterByte(byte b, int size) {
            while (matched > 0 && delimiter[matched] != b) matched = fallback[matched - 1];
            if (delimiter[matched] == b) matched++;
            if (matched == delimiter.length) target = size;
            else if (size >= f.max()) error = "INVALID";
        }

        private static boolean white(int b) { return b == ' ' || b == '\r' || b == '\n' || b == '\t'; }

        // Brackets delimit candidates only. emit() independently checks UTF-8 and the full grammar.
        private void jsonByte(byte b) {
            if (json.size() >= 262144) { error = "UNSUPPORTED"; return; }
            json.write(b);
            if (quoted) {
                if (escaped) escaped = false;
                else if (b == '\\') escaped = true;
                else if (b == '"') quoted = false;
            } else if (b == '{' || b == '[') {
                if (depth == stack.length) error = "UNSUPPORTED";
                else stack[depth++] = (byte)(b == '{' ? '}' : ']');
            } else if (depth == 0) {
                if (!white(b)) error = "INVALID";
            } else if (b == '"') quoted = true;
            else if (b == '}' || b == ']') {
                if (stack[--depth] != b) error = "INVALID";
                else closed = depth == 0;
            }
        }
    }

    private static void check(BooleanSupplier cancel) {
        if (Thread.currentThread().isInterrupted() || cancel.getAsBoolean()) throw new CancellationException();
    }

    /** Build exactly one synthetic frame. Extra header bytes must be explicitly supplied. */
    public static byte[] wrap(Framing f, byte[] body) { return wrap(f, body, new byte[0]); }

    /** headerTemplate contains the whole header. The length slot is overwritten. */
    public static byte[] wrap(Framing f, byte[] body, byte[] headerTemplate) {
        validate(f);
        require(body.length <= f.max(), "FRAME_SIZE");
        byte[] suffix = delimiter(f);
        int width = f.kind().equals("LENGTH") ? f.width() : 1;
        int header = 0, length = 0;
        if (prefix(f)) {
            while (true) {
                header = f.header() == 0 ? f.offset() + width : f.header();
                length = body.length + (f.inclusive() ? header : 0);
                if (f.kind().equals("LENGTH") || length < 1L << (7 * width)) break;
                width++;
            }
            require(f.offset() + width <= header && length < 1L << (8 * width), "FRAME_PREFIX");
        }
        require(headerTemplate.length == header
                || (headerTemplate.length == 0 && f.offset() == 0 && header == width), "FRAME_HEADER_REQUIRED");
        require(header + body.length + suffix.length <= f.max(), "FRAME_SIZE");
        byte[] bytes = Arrays.copyOf(headerTemplate, header + body.length + suffix.length);
        for (int i = 0; i < width && header > 0; i++) {
            if (f.kind().equals("VARINT"))
                bytes[f.offset() + i] = (byte)(((length >>> (7 * i)) & 127) | (i + 1 < width ? 128 : 0));
            else bytes[f.offset() + i] = (byte)(length >>> (8 * (f.order().equals("BE") ? width - 1 - i : i)));
        }
        System.arraycopy(body, 0, bytes, header, body.length);
        System.arraycopy(suffix, 0, bytes, header + body.length, suffix.length);
        Split result = split(f, bytes, () -> false);
        require(result.status().equals("SUCCESS") && result.parts().size() == 1, "NOT_ONE_FRAME");
        return bytes;
    }

    /** Independent sample boundaries. A supporting sample must end exactly at a frame boundary. */
    public static List<Guess> compare(List<Framing> rules, List<byte[]> samples, BooleanSupplier cancel) {
        check(cancel);
        require(rules.size() <= 32 && samples.size() <= 256, "ASSISTANT_LIMIT");
        long supplied = samples.stream().mapToLong(a -> a.length).sum();
        require(supplied <= WINDOW, "ASSISTANT_LIMIT");
        var guesses = new ArrayList<Guess>();
        long since = System.nanoTime();
        for (Framing rule : rules) {
            validate(rule);
            int complete = 0, partial = 0;
            long unexplained = 0;
            var failures = new ArrayList<Integer>();
            String limitation = samples.size() <= 1 ? "ONE_SAMPLE" : "CORPUS_ONLY";
            for (int i = 0; i < samples.size(); i++) {
                if (System.nanoTime() - since > 10_000_000_000L) throw new IllegalArgumentException("TIME_LIMIT");
                byte[] sample = samples.get(i);
                Cursor cursor = new Cursor(rule, ignored -> {}, cancel, PARTS);
                cursor.accept(0, sample, false);
                String status = cursor.finish();
                if (!status.equals("SUCCESS")) failures.add(i);
                if (status.endsWith("LIMIT") || status.equals("UNSUPPORTED")) limitation = status;
                if (status.equals("INCOMPLETE")) partial++;
                complete += cursor.frames;
                unexplained += sample.length - cursor.consumed();
            }
            guesses.add(new Guess(rule, samples.size() - failures.size(), failures.size(), unexplained,
                    complete, partial, failures, limitation));
        }
        return List.copyOf(guesses);
    }

    /** Test common hypotheses, excluding SINGLE and arbitrary divisors that explain every input. */
    public static List<Guess> suggest(List<byte[]> samples, BooleanSupplier cancel) {
        require(samples.size() <= 256, "ASSISTANT_LIMIT");
        var candidates = new ArrayList<Framing>();
        for (String kind : List.of("NUL", "CRLF", "JSON"))
            candidates.add(new Framing(kind, 0, 0, 2, "BE", 0, false, 1, FRAME, ""));
        for (boolean inclusive : List.of(false, true)) {
            candidates.add(new Framing("VARINT", 0, 0, 2, "BE", 0, inclusive, 1, FRAME, ""));
            for (int width : List.of(1, 2, 4))
                for (String order : width == 1 ? List.of("BE") : List.of("BE", "LE"))
                    candidates.add(new Framing("LENGTH", 0, 0, width, order, 0, inclusive, 1, FRAME, ""));
        }
        var counts = new TreeMap<Integer, Integer>();
        for (byte[] bytes : samples)
            if (bytes.length > 0 && bytes.length <= FRAME) counts.merge(bytes.length, 1, Integer::sum);
        counts.entrySet().stream().filter(e -> e.getValue() > 1)
                .sorted(Map.Entry.<Integer,Integer>comparingByValue().reversed()).limit(8)
                .forEach(e -> candidates.add(new Framing("FIXED", e.getKey(), 0, 2, "BE", 0, false, 1, FRAME, "")));
        return compare(candidates, samples, cancel).stream()
                .filter(g -> g.compatible() > 0 && (samples.size() == 1
                        || g.compatible() >= 2 && g.compatible() > g.incompatible()))
                .sorted(Comparator.comparingInt(Guess::compatible).reversed().thenComparingLong(Guess::unexplained))
                .toList();
    }
}
