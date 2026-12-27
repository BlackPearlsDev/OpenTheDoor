package openthedoor.lab;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import openthedoor.inspection.binary.BinaryTools;

import static java.nio.charset.StandardCharsets.*;
import static openthedoor.lab.Protocol.*;

/** No external codecs, expressions, lookups or filesystem writes. The caller owns the source coordinates. */
public final class LabPipeline {
    public static final String VERSION = "otd.pipeline/1";
    private static final List<String> KINDS = List.of("RANGE", "HEX", "BASE64", "GZIP", "ZLIB", "DEFLATE",
            "ASCII", "UTF8", "UTF16LE", "UTF16BE", "JSON", "XML");
    private static final Set<String> COMPRESSED = Set.of("GZIP", "ZLIB", "DEFLATE");
    private static final int MAX = BinaryTools.MAX_BYTES;

    private LabPipeline() {}
    public static List<String> kinds() { return KINDS; }

    public static void validate(List<Step> steps) {
        if (steps == null || steps.size() > 8) throw new IllegalArgumentException("PIPELINE_DEPTH");
        int compressed = 0;
        for (Step step : steps) {
            if (step == null || step.kind() == null || !KINDS.contains(step.kind()))
                throw new IllegalArgumentException("PIPELINE_KIND");
            if (!"".equals(step.parameter())) throw new IllegalArgumentException("PIPELINE_PARAMETER");
            if (step.kind().equals("RANGE")) {
                if (step.offset() < 0 || step.offset() >= MAX
                        || step.size() != -1 && (step.size() <= 0 || step.size() > MAX - step.offset()))
                    throw new IllegalArgumentException("PIPELINE_RANGE");
            } else if (step.offset() != 0 || step.size() != -1)
                throw new IllegalArgumentException("PIPELINE_PARAMETER");
            if (COMPRESSED.contains(step.kind()) && ++compressed > 2)
                throw new IllegalArgumentException("PIPELINE_COMPRESSION_DEPTH");
        }
    }

    private static void check(byte[] input, BooleanSupplier cancel) {
        if (input.length > MAX) throw new IllegalArgumentException("WINDOW_LIMIT");
        if (Thread.currentThread().isInterrupted() || cancel.getAsBoolean()) throw new CancellationException();
    }

    public static Derived run(List<Step> steps, byte[] input, BooleanSupplier cancel) {
        validate(steps);
        check(input, cancel);
        long since = System.nanoTime();
        var stages = new ArrayList<Stage>();
        byte[] current = input;
        int depth = 0, firstPacked = -1;
        for (Step step : steps) {
            check(current, cancel);
            Stage stage = apply(step, current, depth, cancel);
            check(current, cancel);
            if (System.nanoTime() - since > 5_000_000_000L)
                stage = error(step, current, "UNSUPPORTED", "TIME_LIMIT");
            if (COMPRESSED.contains(step.kind())) {
                if (depth++ == 0) firstPacked = current.length;
                else if (stage.output().length > 128L * firstPacked)
                    stage = error(step, current, "UNSUPPORTED", "RATIO_LIMIT");
            }
            stages.add(stage);
            if (!stage.status().equals("SUCCESS"))
                return new Derived(new byte[0], stages, stage.status());
            current = stage.output();
        }
        return new Derived(current, stages, "SUCCESS");
    }

    private static Stage error(Step step, byte[] bytes, String status, String issue) {
        return new Stage(step, bytes, new byte[0], status, issue, VERSION);
    }

    private static Stage ok(Step step, byte[] input, byte[] output, String note) {
        if (output.length > MAX) return error(step, input, "UNSUPPORTED", "OUTPUT_LIMIT");
        return new Stage(step, input, output, "SUCCESS", note, VERSION);
    }

    private static Stage apply(Step step, byte[] input, int depth, BooleanSupplier cancel) {
        String kind = step.kind();
        switch (kind) {
            case "RANGE" -> {
                int end = step.size() == -1 ? input.length : step.offset() + step.size();
                if (step.offset() >= input.length || end > input.length)
                    return error(step, input, "INCOMPLETE", "OUT_OF_RANGE");
                return ok(step, input, Arrays.copyOfRange(input, step.offset(), end), "SLICE");
            }
            case "GZIP", "ZLIB", "DEFLATE" -> {
                if (kind.equals("GZIP") && input.length >= 3 && input[0] == 31 && input[1] == -117
                        && (input[2] != 8 || input.length >= 4 && (input[3] & 224) != 0))
                    return error(step, input, "INVALID", "HEADER");
                return inflation(step, input, BinaryTools.inflate(input, kind, depth, cancel));
            }
            case "HEX", "BASE64" -> {
                try {
                    byte[] output;
                    if (kind.equals("HEX")) {
                        String digits = new String(input, ISO_8859_1).replace(" ", "").replace("\t", "")
                                .replace("\n", "").replace("\r", "");
                        if (digits.isEmpty()) return error(step, input, "INVALID", "EMPTY");
                        output = HexFormat.of().parseHex(digits);
                    } else {
                        output = Base64.getDecoder().decode(input);
                        if (input.length == 0 || !Arrays.equals(input, Base64.getEncoder().encode(output)))
                            return error(step, input, "INVALID", "NON_CANONICAL");
                    }
                    return ok(step, input, output, "BINARY");
                } catch (IllegalArgumentException ex) {
                    return error(step, input, "INVALID", "ENCODING");
                }
            }
            case "JSON", "XML" -> {
                var decoded = BinaryTools.decode(input, kind);
                if (decoded.status().equals("VALID"))
                    return ok(step, input, input, decoded.fields().getFirst().value().isEmpty()
                            ? "TOKENS_" + decoded.fields().size() : decoded.fields().getFirst().value());
                return error(step, input, switch (decoded.status()) {
                    case "INSUFFICIENT" -> "INCOMPLETE";
                    case "PARTIAL" -> decoded.issue().equals("FIELD_LIMIT") ? "UNSUPPORTED" : "INCOMPLETE";
                    default -> decoded.status();
                }, decoded.issue());
            }
            default -> {
                Charset from = switch (kind) {
                    case "ASCII" -> US_ASCII;
                    case "UTF8" -> UTF_8;
                    case "UTF16LE" -> UTF_16LE;
                    case "UTF16BE" -> UTF_16BE;
                    default -> throw new IllegalArgumentException("PIPELINE_KIND");
                };
                try {
                    var chars = from.newDecoder().decode(ByteBuffer.wrap(input));
                    return ok(step, input, from == UTF_8 || from == US_ASCII ? input : chars.toString().getBytes(UTF_8),
                            "UTF8");
                } catch (CharacterCodingException ex) {
                    return error(step, input, "INVALID", "ENCODING");
                }
            }
        }
    }

    private static Stage inflation(Step step, byte[] input, BinaryTools.Inflation result) {
        if (result.status().equals("VALID")) return ok(step, input, result.bytes(), "INFLATED");
        return error(step, input, switch (result.status()) {
            case "PARTIAL", "INSUFFICIENT" -> "INCOMPLETE";
            default -> result.status();
        }, result.issue());
    }

    /**
     * Independent observations, never a sequence of instructions to run. Stage.step() may refer
     * to a signature-only format. Unmarked DEFLATE and unmarked UTF-16 require explicit choices.
     */
    public static List<Stage> inspect(byte[] input, BooleanSupplier cancel) {
        check(input, cancel);
        var probe = BinaryTools.decode(input, "AUTO");
        String format = probe.format();
        if (probe.issue().equals("SIGNATURE_ONLY")) {
            Step step = new Step(format, 0, -1, "");
            Stage signature = error(step, input, "SIGNATURE", "SIGNATURE_ONLY");
            if (!COMPRESSED.contains(format)) return List.of(signature);
            Stage decoded = apply(step, input, 0, cancel);
            if (decoded.note().equals("HEADER")) return List.of(signature, decoded);
            Stage header = error(step, input, "RECOGNIZED", "HEADER");
            return List.of(signature, header, decoded);
        }
        if (probe.issue().equals("OPAQUE"))
            return List.of(error(new Step(format, 0, -1, ""), input, "UNSUPPORTED", "OPAQUE"));
        String kind = switch (format) {
            case "US-ASCII" -> "ASCII";
            case "UTF-8" -> "UTF8";
            case "UTF-16" -> input[0] == -1 ? "UTF16LE" : "UTF16BE";
            default -> format;
        };
        Step step = new Step(kind, 0, -1, "");
        if (!KINDS.contains(kind))
            return List.of(error(step, input, probe.status().equals("VALID") ? "RECOGNIZED" : "UNKNOWN", probe.issue()));
        check(input, cancel);
        return List.of(apply(step, input, 0, cancel));
    }
}
