package openthedoor.lab;

import static openthedoor.lab.Protocol.*;
import static org.junit.jupiter.api.Assertions.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class LabCodecTest {
    private static final String ID = "155a9639-3360-46fe-997f-823f28f92343";
    private static final HexFormat HEX = HexFormat.of();

    private static Profile profile(Field... fields) {
        return messages(new Message("Test", "", "BOTH", List.of(fields)));
    }

    private static Profile messages(Message... messages) {
        return new Profile(FORMAT, ID, "Essai", "", "", 1, "ANY", Framing.single(), List.of(messages), List.of());
    }

    private static Field field(String name, String type, int offset, int size, String order) {
        return new Field(name, type, offset, size, order, "", "", 1, "", "", "", "", "", 0, Map.of(), "", List.of());
    }

    private static Field variable(String name, String type, String from, String delimiter, int prefix, String order) {
        return new Field(name, type, -1, -1, order, from, "", 1, "", "", "", "", delimiter, prefix,
                Map.of(), "", List.of());
    }

    private static Field array(String name, String count, int fixed, Field... children) {
        return new Field(name, "STRUCT", -1, -1, "BE", "", count, fixed, "", "", "", "", "", 0, Map.of(), "",
                List.of(children));
    }

    private static Field conditional(String name, String expression) {
        return new Field(name, "UINT8", -1, -1, "BE", "", "", 1, expression, "", "", "", "", 0,
                Map.of(), "", List.of());
    }

    private static Field range(String type, String constant, String min, String max) {
        return new Field("n", type, -1, -1, "BE", "", "", 1, "", constant, min, max, "", 0,
                Map.of(), "", List.of());
    }

    private static Field labelled(String type, int size, Map<String, String> labels) {
        return new Field("n", type, -1, size, "BE", "", "", 1, "", "", "", "", "", 0, labels, "", List.of());
    }

    private static Decoded read(Profile p, String hex) {
        return LabCodec.decode(p, "", "BOTH", HEX.parseHex(hex), () -> false);
    }

    private static String write(Profile p, Map<String, String> values) {
        return HEX.formatHex(LabCodec.encode(p, "Test", values, () -> false));
    }

    private static Decoded roundTrip(Profile p, String hex) {
        Decoded d = read(p, hex);
        assertEquals("SUCCESS", d.status(), () -> d.issues().toString());
        assertEquals(hex.length() / 2, d.consumed());
        assertEquals(0, d.remaining());
        assertEquals(hex, write(p, LabCodec.values(d)));
        return d;
    }

    @Test void integerLimitsUseLiteralByteOracleInBothOrders() {
        for (String[] row : new String[][]{
                {"INT8", "80", "-128"}, {"UINT8", "ff", "255"}, {"INT16", "8000", "-32768"},
                {"UINT16", "ffff", "65535"}, {"INT32", "80000000", "-2147483648"},
                {"UINT32", "ffffffff", "4294967295"}, {"INT64", "8000000000000000", "-9223372036854775808"},
                {"UINT64", "ffffffffffffffff", "18446744073709551615"}, {"UINT64", "0102030405060708", "72623859790382856"},
                {"FLOAT32", "3fc00000", "1.5"}, {"FLOAT64", "c004000000000000", "-2.5"},
                {"FLOAT32", "80000000", "-0.0"}, {"BOOLEAN", "01", "true"}, {"BOOLEAN", "00", "false"}}) {
            for (String order : List.of("BE", "LE")) {
                String hex = row[1];
                if (order.equals("LE")) {
                    String reverse = "";
                    for (int i = 0; i < hex.length(); i += 2) reverse = hex.substring(i, i + 2) + reverse;
                    hex = reverse;
                }
                Profile p = profile(field("n", row[0], -1, -1, order));
                assertEquals(List.of(new Value("n", row[0], 0, hex.length() / 2, row[2], "")),
                        roundTrip(p, hex).fields());
            }
        }
    }

    @Test void randomSignedIntegersAndFloatingPointAgreeWithIndependentJdkReader() {
        Random random = new Random(0x20c);
        Profile p = profile(field("a", "INT64", -1, -1, "LE"), Field.of("b", "FLOAT64"));
        byte[] source = new byte[16];
        for (int i = 0; i < 512; i++) {
            random.nextBytes(source);
            ByteBuffer bb = ByteBuffer.wrap(source);
            long a = bb.order(ByteOrder.LITTLE_ENDIAN).getLong();
            double b = bb.order(ByteOrder.BIG_ENDIAN).getDouble();
            if (!Double.isFinite(b)) continue;
            String hex = HEX.formatHex(source);
            assertEquals(Map.of("a", String.valueOf(a), "b", String.valueOf(b)), LabCodec.values(roundTrip(p, hex)));
        }
    }

    @Test void neverTruncateNumericInputsOrParseBooleanByTruthiness() {
        for (String[] item : new String[][]{
                {"UINT8", "-1"}, {"UINT16", "65536"}, {"INT8", "-129"}, {"INT8", "128"},
                {"INT64", "-9223372036854775809"}, {"UINT64", "18446744073709551616"},
                {"VARINT", "-1"}, {"FLOAT32", "1e90"}, {"FLOAT64", "NaN"}, {"BOOLEAN", "yes"}}) {
            assertThrows(IllegalArgumentException.class, () -> write(profile(Field.of("n", item[0])), Map.of("n", item[1])));
        }
        assertEquals("INVALID", read(profile(Field.of("n", "BOOLEAN")), "02").status());
        assertEquals("INVALID", read(profile(Field.of("n", "FLOAT32")), "7f800000").status());
    }

    @Test void unsignedVarIntCanonicalityOverflowAndTruncation() {
        Profile p = profile(Field.of("n", "VARINT"));
        assertEquals("300", roundTrip(p, "ac02").fields().getFirst().value());
        assertEquals("18446744073709551615", roundTrip(p, "ffffffffffffffffff01").fields().getFirst().value());
        assertEquals("INVALID", read(p, "ffffffffffffffffff02").status());
        assertEquals("INVALID", read(p, "8000").status());
        assertEquals("INCOMPLETE", read(p, "ff").status());
    }

    @Test void enumAndFlagsRejectUnknownCodesAndMasks() {
        Profile p = profile(labelled("ENUM", 2, Map.of("257", "open", "0", "close")));
        assertEquals("257", roundTrip(p, "0101").fields().getFirst().value());
        assertEquals("INVALID", read(p, "ffff").status());
        Profile bits = profile(labelled("FLAGS", 1, Map.of("1", "red", "128", "blue")));
        assertEquals("129", roundTrip(bits, "81").fields().getFirst().value());
        assertEquals("INVALID", read(bits, "02").status());
        assertThrows(IllegalArgumentException.class, () -> ProfileJson.validate(
                profile(labelled("FLAGS", 1, Map.of("3", "combined")))));
    }

    @Test void lengthsUseBytesAndIncludePrefixesAndDelimitersInFieldSpans() {
        Profile p = profile(field("tag", "ASCII", -1, 2, "BE"),
                variable("city", "UTF8", "", "", 2, "LE"),
                variable("name", "UTF16LE", "", "0000", 0, "BE"),
                variable("item", "UTF16BE", "", "", 1, "BE"),
                field("pad", "RESERVED", -1, 1, "BE"), Field.of("tail", "BYTES"));
        String hex = "41420200c3a9410042000000024e2dff00ab";
        Decoded decoded = roundTrip(p, hex);
        assertEquals(List.of(new Value("tag", "ASCII", 0, 2, "AB", ""),
                new Value("city", "UTF8", 2, 4, "é", ""),
                new Value("name", "UTF16LE", 6, 6, "AB", ""),
                new Value("item", "UTF16BE", 12, 3, "中", ""),
                new Value("pad", "RESERVED", 15, 1, "ff", ""),
                new Value("tail", "BYTES", 16, 2, "00ab", "")), decoded.fields());
    }

    @Test void strictTextNeverSubstitutesOrPads() {
        for (String[] sample : new String[][]{{"UTF8", "c0af"}, {"ASCII", "80"}, {"UTF16LE", "00d8"},
                {"UTF16BE", "00"}}) {
            assertEquals("INVALID", read(profile(Field.of("n", sample[0])), sample[1]).status());
        }
        assertThrows(IllegalArgumentException.class, () -> write(profile(Field.of("n", "ASCII")), Map.of("n", "é")));
        assertThrows(IllegalArgumentException.class, () -> write(
                profile(field("n", "UTF8", -1, 4, "LE")), Map.of("n", "a")));
        assertThrows(IllegalArgumentException.class, () -> write(
                profile(variable("n", "ASCII", "", "4141", 0, "BE")), Map.of("n", "BA")));
        assertEquals("INCOMPLETE", read(profile(variable("n", "BYTES", "", "ff", 0, "BE")), "0102").status());
    }

    @Test void automaticLengthUsesEncodedBytesAndRejectsMismatches() {
        Profile p = profile(Field.of("n", "UINT8"), variable("text", "UTF8", "n", "", 0, "BE"));
        assertEquals("02c3a9", write(p, Map.of("text", "é")));
        assertThrows(IllegalArgumentException.class, () -> write(p, Map.of("n", "1", "text", "é")));
        assertEquals("00", write(p, Map.of("text", "")));
        assertThrows(IllegalArgumentException.class, () -> write(p, Map.of("text", "a".repeat(256))));
    }

    @Test void optionalFieldsAndArraysUseLocalPriorValuesOnly() {
        Profile p = profile(Field.of("n", "UINT8"), array("players", "n", 1, Field.of("flag", "BOOLEAN"),
                conditional("value", "flag=true"), field("score", "INT16", -1, -1, "LE")));
        Decoded d = roundTrip(p, "020103ffff003412");
        assertEquals("3", LabCodec.values(d).get("players[0].value"));
        assertFalse(LabCodec.values(d).containsKey("players[1].value"));
        assertEquals(new Value("players[1].score", "INT16", 6, 2, "4660", ""), d.fields().getLast());
        roundTrip(p, "00");
        roundTrip(p, "01003412");
        assertThrows(IllegalArgumentException.class, () -> write(p, Map.of("n", "0", "players[0].flag", "true")));
    }

    @Test void fixedAndVariableScalarArrays() {
        Field arr = new Field("nums", "INT8", -1, -1, "BE", "", "", 2, "", "", "", "", "", 0,
                Map.of(), "", List.of());
        assertEquals(Map.of("nums[0]", "1", "nums[1]", "-1"),
                LabCodec.values(roundTrip(profile(arr), "01ff")));
        Field dynamic = new Field("nums", "INT8", -1, -1, "BE", "", "n", 1, "", "", "", "", "", 0,
                Map.of(), "", List.of());
        assertEquals(Map.of("n", "1", "nums[0]", "-128"),
                LabCodec.values(roundTrip(profile(Field.of("n", "UINT8"), dynamic), "0180")));
    }

    @Test void repeatedStructOffsetsAreRelativeToEachInstance() {
        Profile p = profile(Field.of("id", "UINT8"), array("items", "", 2,
                field("x", "UINT8", 0, -1, "LE"), field("y", "UINT16", 1, -1, "BE")));
        Decoded d = roundTrip(p, "01020304050607");
        assertEquals(new Value("items[1].y", "UINT16", 5, 2, "1543", ""), d.fields().getLast());
    }

    @Test void neverManufactureBytesForGaps() {
        Profile p = profile(Field.of("a", "UINT8"), field("b", "INT8", 2, -1, "BE"));
        Decoded d = read(p, "01020304");
        assertEquals("PARTIAL", d.status());
        assertEquals(2, d.remaining());
        assertEquals(2, d.consumed());
        assertEquals(2, d.fields().getLast().offset());
        assertThrows(IllegalArgumentException.class, () -> LabCodec.values(d));
        assertThrows(IllegalArgumentException.class, () -> write(p, Map.of("a", "1", "b", "3")));
        assertEquals("INCOMPLETE", read(p, "01").status());
    }

    @Test void incompatibleConstantsUnexplainedTailAndBoundsAreSeparate() {
        Profile p = profile(range("UINT8", "7", "3", "12"));
        assertEquals("07", write(p, Map.of()));
        assertEquals("PARTIAL", read(p, "070809").status());
        Decoded wrong = read(p, "06");
        assertEquals("INVALID", wrong.status());
        assertEquals("CONSTANT", wrong.fields().getFirst().issue());
        assertEquals(1, wrong.remaining());
        assertThrows(IllegalArgumentException.class, () -> write(p, Map.of("n", "9")));
        assertEquals("MIN", read(profile(range("UINT64", "", "18446744073709551615", "")),
                "fffffffffffffffe").fields().getFirst().issue());
        assertEquals("MAX", read(profile(range("INT8", "", "", "-2")), "ff").fields().getFirst().issue());
    }

    @Test void automaticRecognitionReportsAmbiguityAndDirection() {
        var fields = List.of(range("UINT8", "7", "", ""));
        Profile p = messages(new Message("First", "7", "A", fields), new Message("Second", "7", "B", fields));
        Decoded d = read(p, "07");
        assertEquals("AMBIGUOUS", d.status());
        assertEquals(List.of("First", "Second"), d.candidates());
        assertTrue(d.fields().isEmpty());
        assertEquals(1, d.remaining());
        assertEquals("First", LabCodec.decode(p, "", "A", new byte[]{7}, () -> false).message());
        assertEquals("UNSUPPORTED", LabCodec.decode(p, "First", "B", new byte[]{7}, () -> false).status());
        assertEquals("INVALID", read(p, "08").status());
        assertEquals("", read(p, "08").message());
        assertEquals("INCOMPLETE", read(p, "").status());
    }

    @Test void incompleteLiteralReadsCannotBecomeSuccessfulMessages() {
        Profile p = profile(Field.of("n", "UINT32"), variable("s", "UTF8", "n", "", 0, "BE"));
        String full = "00000003414243";
        for (int end = 0; end < full.length(); end += 2) {
            Decoded d = read(p, full.substring(0, end));
            assertEquals("INCOMPLETE", d.status());
            assertEquals(end / 2, d.consumed() + d.remaining());
        }
        roundTrip(p, full);
        assertEquals("INVALID", read(p, "ffffffff").status());
        assertEquals("INVALID", read(profile(variable("s", "UTF8", "", "", 4, "LE")), "ffffffff").status());
    }

    @Test void rejectCircularForwardConditionalAndUndefinedReferences() {
        for (Profile p : List.of(
                profile(conditional("a", "b=1"), conditional("b", "a=1")),
                profile(conditional("a", "a=1")),
                profile(variable("n", "BYTES", "future", "", 0, "BE"), Field.of("future", "INT8")),
                profile(Field.of("flag", "BOOLEAN"), conditional("a", "flag=true"), conditional("b", "a=1")),
                profile(Field.of("x", "UINT8"), conditional("a", "x=1 || 2")),
                profile(Field.of("x", "UINT8"), conditional("x", "x=1")),
                profile(array("x", "unknown", 1, Field.of("value", "UINT8"))))) {
            assertThrows(IllegalArgumentException.class, () -> ProfileJson.validate(p));
        }
    }

    @Test void rejectConflictingOrStructurallyInvalidFields() {
        for (Field f : List.of(Field.of("n", "SCRIPT"), Field.of("a.b", "INT8"), Field.of("n", "STRUCT"),
                variable("n", "UTF8", "", "00", 1, "BE"), range("UINT16", "2", "3", "4"),
                range("INT64", "", "3", "2"), field("n", "UINT8", -2, -1, "BE"),
                field("n", "INT32", 0, 8, "BE"), field("n", "INT16", 0, -1, "UNKNOWN"),
                field("n", "UINT16", Integer.MAX_VALUE, -1, "BE"))) {
            assertThrows(IllegalArgumentException.class, () -> ProfileJson.validate(profile(f)), f.toString());
        }
    }

    @Test void strictJsonRoundTripAndHostileInputs() {
        Profile p = profile(Field.of("café", "UINT8"));
        String json = ProfileJson.write(p);
        assertEquals(p, ProfileJson.parse(json));
        for (String invalid : List.of(
                json.replaceFirst("\\{", "{\"format\":\"0\","),
                json.replaceFirst("\\{", "\"bad\""),
                json.replaceFirst("\\{", "{\"run\":\"shell\","),
                json.replace("\"UINT8\"", "true"), json.replace("\"UINT8\"", "null"),
                json.replace("\"UINT8\"", "\"UINT8\", \"type\":\"INT8\""),
                json.replace("\"UINT8\"", "\"COMMAND\""), json.replace("otd.protocol/1", "otd.protocol/2"),
                json.replace("\"version\": 1", "\"version\": \"1\""),
                json.replace("\"version\": 1", "\"version\": 1e0"),
                json.replace("\"version\": 1", "\"version\": 2147483648"),
                json.replace("\"version\": 1,", ""), json.replace("café", "\\ud800"),
                json.replace("café", "fn()"), json + "{}", "/* bad */" + json, json + " ".repeat(1 << 20))) {
            assertThrows(IllegalArgumentException.class, () -> ProfileJson.parse(invalid));
        }
    }

    @Test void jsonDuplicateLabelAndUnknownPipelineRejected() {
        String json = ProfileJson.write(profile(labelled("ENUM", 1, Map.of("0", "zero"))));
        assertThrows(IllegalArgumentException.class, () -> ProfileJson.parse(json.replace("\"zero\"", "\"zero\", \"0\":\"x\"")));
        assertThrows(IllegalArgumentException.class, () -> ProfileJson.parse(json.replace(
                "\"pipeline\": []", "\"pipeline\": [{\"kind\":\"RUN\",\"offset\":0,\"size\":-1,\"parameter\":\"\"}]")));
    }

    @Test void depthAndExpandedWorkAreBounded() {
        Field deep = Field.of("n", "UINT8");
        for (int i = 0; i < 8; i++) deep = array("nest", "", 1, deep);
        Profile invalid = profile(deep);
        assertThrows(IllegalArgumentException.class, () -> ProfileJson.validate(invalid));
        Profile allowed = profile(deep.children().getFirst());
        assertEquals(allowed, ProfileJson.parse(ProfileJson.write(allowed)));
        Profile bomb = profile(array("a", "", 4096, array("b", "", 4096,
                field("empty", "BYTES", -1, 0, "BE"))));
        assertEquals("UNSUPPORTED", read(bomb, "").status());
        assertEquals("UNSUPPORTED", LabCodec.decode(profile(Field.of("n", "BYTES")), "", "A",
                new byte[(1 << 20) + 1], () -> false).status());
    }

    @Test void cooperativeCancellationDuringDelimiterScanAndEncoding() {
        Profile p = profile(variable("large", "BYTES", "", "ff", 0, "BE"));
        byte[] data = new byte[1 << 20];
        AtomicInteger polls = new AtomicInteger();
        assertThrows(CancellationException.class,
                () -> LabCodec.decode(p, "", "A", data, () -> polls.incrementAndGet() == 5));
        assertThrows(CancellationException.class, () -> LabCodec.encode(p, "Test", Map.of(), () -> true));
    }

    @Test void malformedCorpusPreservesSourceAndByteAccounting() {
        Random random = new Random(1977);
        ArrayList<Profile> cases = new ArrayList<>();
        cases.add(profile(Field.of("x", "VARINT"), variable("s", "UTF16BE", "x", "", 0, "BE")));
        cases.add(profile(variable("a", "UTF8", "", "", 1, "BE"), Field.of("b", "FLOAT32")));
        cases.add(profile(Field.of("n", "INT8"), array("points", "n", 1, Field.of("x", "INT32"))));
        for (int i = 0; i < 4096; i++) {
            byte[] data = new byte[random.nextInt(65)];
            random.nextBytes(data);
            byte[] original = data.clone();
            Profile p = cases.get(i % cases.size());
            Decoded d = LabCodec.decode(p, "", "A", data, () -> false);
            assertEquals(data.length, d.consumed() + d.remaining());
            for (Value v : d.fields()) assertTrue(v.offset() >= 0 && v.offset() + v.length() <= data.length);
            assertArrayEquals(original, data);
            if (d.status().equals("SUCCESS")) assertEquals(HEX.formatHex(data), write(p, LabCodec.values(d)));
        }
    }

    @Test void unicodeCodeUnitsBomAndCombiningMarksRoundTripExactly() {
        String literal = "\ufeffA\u0301🤖\u0000";
        for (String[] row : new String[][]{
                {"UTF8", "000befbbbf41cc81f09fa49600"},
                {"UTF16LE", "000cfffe410001033ed816dd0000"},
                {"UTF16BE", "000cfeff00410301d83edd160000"}}) {
            Profile p = profile(variable("été", row[0], "", "", 2, "BE"));
            assertEquals(row[1], write(p, Map.of("été", literal)));
            assertEquals(literal, roundTrip(p, row[1]).fields().getFirst().value());
            assertThrows(IllegalArgumentException.class, () -> write(p, Map.of("été", "\ud800")));
        }
    }

    @Test void minimalPositiveFloatsRemainRepresentableAndSilentUnderflowIsRejected() {
        for (String[] row : new String[][]{{"FLOAT32", "00000001"}, {"FLOAT64", "0000000000000001"}}) {
            Profile p = profile(Field.of("n", row[0]));
            roundTrip(p, row[1]);
            assertThrows(IllegalArgumentException.class, () -> write(p, Map.of("n", "1e-900")));
            assertEquals("00".repeat(row[1].length() / 2), write(p, Map.of("n", "0e+999")));
        }
    }

    @Test void unknownAutomaticMessageCanStillBeInvestigatedExplicitly() {
        Profile p = profile(range("UINT8", "7", "", ""));
        Decoded auto = read(p, "08");
        assertEquals("", auto.message());
        assertEquals("CONSTANT", auto.fields().getFirst().issue());
        assertEquals("Test", LabCodec.decode(p, "Test", "BOTH", new byte[]{8}, () -> false).message());
    }

    @Test void unsupportedCandidatePreventsAFalseUniqueChoice() {
        Profile p = messages(new Message("Opaque", "", "BOTH", List.of(Field.of("raw", "BYTES"))),
                new Message("Large", "", "BOTH", List.of(array("x", "", 4096,
                        field("empty", "UTF8", -1, 0, "BE")))));
        assertEquals("UNSUPPORTED", read(p, "ff").status());
        assertEquals("SUCCESS", LabCodec.decode(p, "Opaque", "A", new byte[]{-1}, () -> false).status());
    }

    @Test void twoPartialMatchesAreAmbiguousAndAnExactMatchHasPriority() {
        Message a = new Message("One", "", "BOTH", List.of(Field.of("n", "INT8")));
        Message b = new Message("Other", "", "BOTH", List.of(Field.of("n", "UINT8")));
        Message c = new Message("Pair", "", "BOTH", List.of(Field.of("n", "INT16")));
        assertEquals("AMBIGUOUS", read(messages(a, b), "0001").status());
        assertEquals("Pair", read(messages(a, b, c), "0001").message());
        assertEquals("Pair", read(messages(c, b, a), "0001").message());
    }

    @Test void impossibleMandatoryOffsetsRejectedBeforeUseAndDynamicOnesAtUse() {
        assertThrows(IllegalArgumentException.class, () -> ProfileJson.validate(profile(
                Field.of("a", "INT16"), field("b", "INT8", 1, -1, "BE"))));
        assertThrows(IllegalArgumentException.class, () -> ProfileJson.validate(profile(
                field("a", "INT32", 1048575, -1, "BE"))));
        Profile p = profile(variable("a", "BYTES", "", "", 1, "BE"), field("b", "INT8", 2, -1, "BE"));
        roundTrip(p, "01ff00");
        assertEquals("INVALID", read(p, "02ff00").status());
    }

    @Test void maximalBodySurvivesBothConversionsAndRemainsUnchanged() {
        Profile p = profile(Field.of("body", "BYTES"));
        byte[] source = new byte[1 << 20];
        new Random(11).nextBytes(source);
        byte[] expected = source.clone();
        Decoded d = LabCodec.decode(p, "", "BOTH", source, () -> false);
        assertEquals(1 << 20, d.consumed());
        assertArrayEquals(expected, LabCodec.encode(p, "Test", LabCodec.values(d), () -> false));
        assertArrayEquals(expected, source);
    }
}
