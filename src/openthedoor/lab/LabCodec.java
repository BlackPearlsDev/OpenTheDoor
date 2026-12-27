package openthedoor.lab;

import static openthedoor.lab.Protocol.*;
import static openthedoor.lab.WireTypes.*;

import java.io.ByteArrayOutputStream;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** One body per invocation. No framing, transport, persistence or implicit retries. */
public final class LabCodec {
    private LabCodec() {}

    public static Decoded decode(Profile profile, String message, String direction, byte[] body,
                                 BooleanSupplier cancel) {
        Budget budget = new Budget(cancel);
        ProfileJson.validate(profile);
        require(message != null && ("A".equals(direction) || "B".equals(direction) || "BOTH".equals(direction)),
                "DIRECTION");
        if (body.length > LIMIT) return failure("UNSUPPORTED", body.length, "SIZE");
        Decoded best = null;
        List<String> candidates = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        int tried = 0;
        for (Message definition : profile.messages()) {
            if (!message.isEmpty() && !definition.name().equals(message)) continue;
            if (!direction.equals("BOTH") && !definition.direction().equals("BOTH")
                    && !definition.direction().equals(direction)) continue;
            tried++;
            Decoded current;
            try {
                current = new Reader(body, budget).decode(definition);
            } catch (Limit ex) {
                // Incomplete enumeration could hide a second compatible interpretation.
                return failure("UNSUPPORTED", body.length, ex.getMessage());
            }
            if (!current.issues().isEmpty()) failures.add(definition.name() + " " + current.issues().getFirst());
            if (best == null || rank(current) > rank(best)) {
                best = current;
                candidates.clear();
            }
            if (rank(current) == rank(best)) candidates.add(definition.name());
        }
        if (best == null) return failure("UNSUPPORTED", body.length, "NO_DEFINITION");
        if (tried == 1 && message.isEmpty() && best.status().equals("INVALID"))
            return new Decoded("INVALID", "", best.fields(), best.consumed(), best.remaining(), failures, List.of());
        if (tried == 1 || best.status().equals("SUCCESS") && candidates.size() == 1) return best;
        if (best.status().equals("INVALID"))
            return new Decoded("INVALID", "", List.of(), 0, body.length, failures, List.of());
        if (candidates.size() > 1) {
            if (best.status().equals("INCOMPLETE"))
                return new Decoded("INCOMPLETE", "", List.of(), 0, body.length, failures, candidates);
            return new Decoded("AMBIGUOUS", "", List.of(), 0, body.length, List.of("MULTIPLE"), candidates);
        }
        return best;
    }

    private static int rank(Decoded result) {
        return switch (result.status()) {
            case "SUCCESS" -> 3;
            case "PARTIAL" -> 2;
            case "INCOMPLETE" -> 1;
            default -> 0;
        };
    }

    private static Decoded failure(String status, int length, String issue) {
        return new Decoded(status, "", List.of(), 0, length, List.of(issue), List.of());
    }

    /** Lossless values are only available for a complete, unambiguous body. */
    public static Map<String, String> values(Decoded decoded) {
        require(decoded.status().equals("SUCCESS") && decoded.remaining() == 0, "INCOMPLETE");
        Map<String, String> fields = new LinkedHashMap<>();
        for (Value v : decoded.fields()) fields.put(v.path(), v.value());
        return Collections.unmodifiableMap(fields);
    }

    public static byte[] encode(Profile profile, String message, Map<String, String> values,
                                BooleanSupplier cancel) {
        Budget budget = new Budget(cancel);
        ProfileJson.validate(profile);
        require(values.size() <= MAX_ELEMENTS, "COUNT");
        Message definition = profile.messages().stream().filter(m -> m.name().equals(message))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("NO_DEFINITION"));
        Writer writer = new Writer(values, budget);
        try { writer.fields(definition.fields(), ""); }
        catch (Limit ex) { throw new IllegalArgumentException(ex.getMessage()); }
        require(writer.supplied.isEmpty(), "UNUSED");
        byte[] body = writer.out.toByteArray();
        // Reject delimiter overlap, ambiguous spans and every other non-invertible encoding.
        Decoded readBack = decode(profile, message, definition.direction(), body, cancel);
        require(readBack.status().equals("SUCCESS") && values(readBack).equals(writer.expected), "ROUND_TRIP");
        return body;
    }

    private static final class Limit extends RuntimeException {
        Limit(String reason) { super(reason); }
    }

    private static final class Budget {
        private final BooleanSupplier cancel;
        private final long start = System.nanoTime();
        private int attempts;

        Budget(BooleanSupplier cancel) { this.cancel = cancel; check(); }

        void check() {
            if (cancel.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new CancellationException();
            if (System.nanoTime() - start > 2_000_000_000L) throw new Limit("TIME");
        }

        void visit() {
            check();
            if (++attempts > 32768) throw new Limit("WORK");
        }
    }

    /** Structure offsets are local. Values are flattened into unambiguous, absolute body paths. */
    private abstract static class Walker {
        final Budget budget;
        String path;
        Field field;
        int elements;
        int begin;

        Walker(Budget budget) { this.budget = budget; }
        abstract int position();
        abstract void move(int offset);
        abstract String scalar(List<Field> siblings, String parent, Map<String, String> prior);

        void fields(List<Field> fields, String parent) {
            int base = position();
            Map<String, String> prior = new HashMap<>();
            for (Field f : fields) {
                path = parent + f.name();
                field = f;
                begin = position();
                budget.visit();
                if (!f.condition().isEmpty()) {
                    int eq = f.condition().indexOf('=');
                    if (!f.condition().substring(eq + 1).equals(prior.get(f.condition().substring(0, eq)))) continue;
                }
                boolean array = f.count() != 1 || !f.countFrom().isEmpty();
                int count = f.countFrom().isEmpty() ? f.count() : bounded(prior.get(f.countFrom()), MAX_ELEMENTS);
                if (count == 0) continue;
                if (f.offset() != -1) move(base + f.offset());
                for (int i = 0; i < count; i++) {
                    if (array) {
                        budget.visit();
                        path = parent + f.name() + "[" + i + "]";
                    }
                    if (++elements > MAX_ELEMENTS) throw new Limit("COUNT");
                    field = f;
                    begin = position();
                    if (f.type().equals("STRUCT")) fields(f.children(), path + ".");
                    else {
                        String value = scalar(fields, parent, prior);
                        if (!array && f.condition().isEmpty()) prior.put(f.name(), value);
                    }
                }
            }
        }

        static int bounded(String text, int max) {
            try {
                int n = Integer.parseInt(text);
                require(n >= 0 && n <= max, "REFERENCE_RANGE");
                return n;
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("REFERENCE_RANGE");
            }
        }

        int length(Map<String, String> prior) {
            return field.lengthFrom().isEmpty() ? field.size() : bounded(prior.get(field.lengthFrom()), LIMIT);
        }
    }

    private static final class Reader extends Walker {
        private final ByteBuffer in;
        private final List<Value> fields = new ArrayList<>();
        private int consumed;

        Reader(byte[] body, Budget budget) {
            super(budget);
            in = ByteBuffer.wrap(body);
        }

        @Override int position() { return in.position(); }

        @Override void move(int offset) {
            require(offset >= position(), "OVERLAP");
            if (offset > in.limit()) throw new BufferUnderflowException();
            in.position(offset);
        }

        Decoded decode(Message definition) {
            String status;
            List<String> issues;
            try {
                fields(definition.fields(), "");
                status = consumed == in.limit() ? "SUCCESS" : "PARTIAL";
                issues = consumed == in.limit() ? List.of() : List.of("UNEXPLAINED");
            } catch (BufferUnderflowException ex) {
                status = "INCOMPLETE";
                issues = List.of(path + " INCOMPLETE");
            } catch (IllegalArgumentException ex) {
                status = "INVALID";
                issues = List.of(path + " " + ex.getMessage());
            }
            return new Decoded(status, definition.name(), fields, consumed, in.limit() - consumed, issues,
                    status.equals("SUCCESS") || status.equals("PARTIAL") ? List.of(definition.name()) : List.of());
        }

        @Override String scalar(List<Field> siblings, String parent, Map<String, String> prior) {
            String value = "";
            try {
                in.order(order(field));
                value = switch (field.type()) {
                    case "FLOAT32" -> real(field, Float.toString(in.getFloat()));
                    case "FLOAT64" -> real(field, Double.toString(in.getDouble()));
                    case "BOOLEAN" -> switch (in.get()) {
                        case 0 -> "false";
                        case 1 -> "true";
                        default -> throw new IllegalArgumentException("BOOLEAN");
                    };
                    case "VARINT" -> Long.toUnsignedString(varint());
                    default -> width(field) < 0 ? variable(prior) : decimal(field, get(in, width(field)));
                };
                constrain(field, value);
            } catch (IllegalArgumentException ex) {
                fields.add(new Value(path, field.type(), begin, position() - begin, value, ex.getMessage()));
                throw ex;
            }
            consumed += position() - begin;
            fields.add(new Value(path, field.type(), begin, position() - begin, value, ""));
            return value;
        }

        private long varint() {
            long value = 0;
            for (int shift = 0; shift <= 63; shift += 7) {
                int octet = in.get() & 255;
                require(shift < 63 || octet <= 1, "VARINT_OVERFLOW");
                value |= (long) (octet & 127) << shift;
                if (octet < 128) {
                    require(shift == 0 || octet != 0, "VARINT_CANONICAL");
                    return value;
                }
            }
            throw new IllegalArgumentException("VARINT_OVERFLOW");
        }

        private String variable(Map<String, String> prior) {
            long size = field.prefix() > 0 ? get(in, field.prefix()) : length(prior);
            int start = position();
            int end;
            if (!field.delimiter().isEmpty()) {
                byte[] delimiter = hex(field.delimiter());
                end = start;
                while (true) {
                    if (((end - start) & 4095) == 0) budget.check();
                    if (end > in.limit() - delimiter.length) throw new BufferUnderflowException();
                    if (Arrays.equals(in.array(), end, end + delimiter.length, delimiter, 0, delimiter.length)) break;
                    end += alignment(field);
                }
                in.position(end + delimiter.length);
            } else {
                require(size <= LIMIT, "LENGTH");
                if (size > in.remaining()) throw new BufferUnderflowException();
                end = size < 0 ? in.limit() : start + (int) size;
                in.position(end);
            }
            return content(field, in.array(), start, end);
        }
    }

    private static final class Writer extends Walker {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private final ByteBuffer scratch = ByteBuffer.allocate(8);
        private final Map<String, String> supplied;
        private final Map<String, String> expected = new HashMap<>();

        Writer(Map<String, String> values, Budget budget) {
            super(budget);
            supplied = new HashMap<>(values);
            require(!supplied.containsKey(null) && !supplied.containsValue(null), "MISSING");
        }

        @Override int position() { return out.size(); }

        @Override void move(int offset) {
            require(offset == position(), path + " OFFSET");
        }

        @Override String scalar(List<Field> siblings, String parent, Map<String, String> prior) {
            try {
                String raw = supplied.remove(path);
                if (raw == null && !field.constant().isEmpty()) raw = field.constant();
                if (raw == null && integer(field)) raw = inferLength(siblings, parent);
                require(raw != null, "MISSING");
                scratch.clear().order(order(field));
                String value;
                if (VARIABLE.contains(field.type())) {
                    byte[] data = content(field, raw);
                    value = content(field, data, 0, data.length);
                    int size = length(prior);
                    require(size == -1 || size == data.length, "LENGTH");
                    byte[] delimiter = hex(field.delimiter());
                    require(position() + field.prefix() + data.length + delimiter.length <= LIMIT, "SIZE");
                    if (field.prefix() != 0) {
                        require(data.length < (1L << (8 * field.prefix())), "PREFIX");
                        put(scratch, field.prefix(), data.length);
                        out.write(scratch.array(), 0, scratch.position());
                    }
                    out.writeBytes(data);
                    out.writeBytes(delimiter);
                } else {
                    value = canonical(field, raw);
                    switch (field.type()) {
                        case "FLOAT32" -> scratch.putFloat(Float.parseFloat(value));
                        case "FLOAT64" -> scratch.putDouble(Double.parseDouble(value));
                        case "BOOLEAN" -> scratch.put((byte) (value.equals("true") ? 1 : 0));
                        case "VARINT" -> {
                            long n = Long.parseUnsignedLong(value);
                            do {
                                int b = (int) n & 127;
                                n >>>= 7;
                                out.write(n == 0 ? b : b | 128);
                            } while (n != 0);
                        }
                        default -> put(scratch, width(field), number(field, value));
                    }
                    out.write(scratch.array(), 0, scratch.position());
                    require(position() <= LIMIT, "SIZE");
                }
                constrain(field, value);
                expected.put(path, value);
                return value;
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException(path + " " + ex.getMessage());
            }
        }

        private String inferLength(List<Field> siblings, String parent) {
            for (Field target : siblings) {
                if (target.lengthFrom().equals(field.name()) && target.count() == 1
                        && target.countFrom().isEmpty() && target.condition().isEmpty()) {
                    String source = supplied.get(parent + target.name());
                    if (source == null && !target.constant().isEmpty()) source = target.constant();
                    if (source != null) return Integer.toString(content(target, source).length);
                }
            }
            return null;
        }
    }
}
