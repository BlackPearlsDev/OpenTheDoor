package openthedoor.lab;

import org.junit.jupiter.api.Test;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;
import java.util.concurrent.CancellationException;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static openthedoor.lab.Protocol.*;
import static openthedoor.lab.LabFraming.*;

class LabFramingTest {
    private static Framing rule(String kind) {
        return new Framing(kind, 3, 0, 2, "BE", 0, false, 1, 1048576, "41 42 41 43");
    }
    private static Split read(Framing rule, byte[] input) {
        return split(rule, input, () -> false);
    }
    private static byte[] hex(String s) { return HexFormat.of().parseHex(s); }
    private static byte[] text(String s) { return s.getBytes(UTF_8); }

    @Test void allLengthSizesAndOrdersAgainstIndependentNioCorpus() {
        var random = new Random(40008);
        for (boolean include : List.of(true, false))
            for (int width : List.of(1,2,4))
                for (String order : List.of("BE","LE")) {
                    int header = width + 3;
                    var f = new Framing("LENGTH", 0, 2, width, order, header, include, 1, 65536, "");
                    var bytes = new ByteArrayOutputStream();
                    var parts = new ArrayList<Part>();
                    for (int i = 0; i < 80; i++) {
                        int n = random.nextInt(width == 1 ? 249 : 600);
                        byte[] payload = new byte[n];
                        random.nextBytes(payload);
                        var expected = ByteBuffer.allocate(header + n).order(order.equals("BE")
                                ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN);
                        expected.put((byte)6).put((byte)7);
                        int prefix = include ? n + header : n;
                        switch (width) {
                            case 1 -> expected.put((byte)prefix);
                            case 2 -> expected.putShort((short)prefix);
                            case 4 -> expected.putInt(prefix);
                        }
                        expected.put((byte)9).put(payload);
                        var template = new byte[header];
                        template[0] = 6;
                        template[1] = 7;
                        template[header - 1] = 9;
                        assertArrayEquals(expected.array(), wrap(f, payload, template));
                        parts.add(new Part(bytes.size(), header + n, bytes.size() + header, n, "SUCCESS"));
                        bytes.writeBytes(expected.array());
                    }
                    assertEquals(new Split(parts, 0, "SUCCESS"), read(f, bytes.toByteArray()));
                    assertThrows(IllegalArgumentException.class, () -> wrap(f, new byte[0]));
                }
    }

    @Test void fragmentsRetainExactHeaderAndBodyPositionsAcrossEveryBoundary() {
        var data = hex("000241420001430003444546");
        var f = rule("LENGTH");
        var expected = new Split(List.of(new Part(0,4,2,2,"SUCCESS"), new Part(4,3,6,1,"SUCCESS"),
                new Part(7,5,9,3,"SUCCESS")), 0, "SUCCESS");
        for (int i = 0; i <= data.length; i++) {
            var a = new Fragment(0, Arrays.copyOf(data, i), false);
            var b = new Fragment(i, Arrays.copyOfRange(data, i, data.length), false);
            assertEquals(expected, splitFragments(f, List.of(a, b), () -> false));
        }
    }

    @Test void integrityStopsBeforeUnknownBytesAndPreservesEarlierCompleteMessages() {
        Fragment a = new Fragment(0, hex("000241420001"), false);
        Fragment gap = new Fragment(7, hex("43000144"), false);
        Fragment conflict = new Fragment(6, hex("43000144"), true);
        Fragment overlap = new Fragment(5, hex("43000144"), false);
        for (var b : List.of(gap, conflict, overlap)) {
            var result = splitFragments(rule("LENGTH"), List.of(a,b), () -> false);
            assertEquals(List.of(new Part(0,4,2,2,"SUCCESS")), result.parts());
            assertEquals(6, result.remaining());
            assertEquals(b == gap ? "GAPPED" : "CONFLICTING", result.status());
        }
        Fragment late = new Fragment(2,hex("ff"),true);
        assertEquals(new Split(List.of(),7,"CONFLICTING"),
                splitFragments(rule("LENGTH"), List.of(a,late), () -> false));
    }

    @Test void noFinalPartialOrInvalidMessageIsReturnedAsComplete() {
        assertEquals(new Split(List.of(new Part(0,3,0,3,"SUCCESS")), 2, "INCOMPLETE"),
                read(rule("FIXED"), text("abcde")));
        assertEquals(new Split(List.of(), 0, "INCOMPLETE"), read(Framing.single(), new byte[0]));
        var unsigned = new Framing("LENGTH",0,0,4,"BE",0,true,4,4096,"");
        for (String bad : List.of("ffffffff", "80000000", "00000003", "00001001")) {
            assertEquals(new Split(List.of(), 4, "INVALID"), read(unsigned, hex(bad)));
        }
        assertEquals("INCOMPLETE", read(unsigned, hex("000010")).status());
        assertEquals("INCOMPLETE", read(unsigned, hex("00001000")).status());
        assertEquals("SUCCESS", read(unsigned, hex("00000004")).status());
        var shortField = new Framing("LENGTH",0,0,1,"LE",0,false,1,4096,"");
        assertThrows(IllegalArgumentException.class, () -> wrap(shortField, new byte[256]));
    }

    @Test void unsignedVarIntCanonicalityAndHeaderFixedPoint() {
        for (int size : List.of(0, 1, 125, 126, 127, 128, 16381, 16382, 16383, 16384, 1048573)) {
            var f = new Framing("VARINT", 0,0,1,"BE",0,true,1,1048576,"");
            var bytes = wrap(f, new byte[size]);
            int width = size < 127 ? 1 : size < 16382 ? 2 : 3;
            assertEquals(width + size, bytes.length);
            int length = 0;
            for (int i = 0; i < width; i++) {
                length += (bytes[i] & 127) * (1 << (7 * i));
                assertEquals(i < width - 1, bytes[i] < 0);
            }
            assertEquals(bytes.length, length);
            assertEquals(width, read(f, bytes).parts().getFirst().bodyOffset());
        }
        for (String invalid : List.of("808000", "8000", "808080", "ffffffffffffffffffff"))
            assertEquals("INVALID", read(rule("VARINT"), hex(invalid)).status());
        assertEquals("INCOMPLETE", read(rule("VARINT"), hex("8080")).status());
    }

    @Test void delimiterOverlapCrLfNulAndCollision() {
        var d = rule("DELIMITER");
        assertEquals(List.of(new Part(0,6,0,2,"SUCCESS")), read(d, text("ABABAC")).parts());
        assertArrayEquals(text("ABABAC"), wrap(d,text("AB")));
        assertThrows(IllegalArgumentException.class, () -> wrap(d,text("ABAC")));
        assertEquals(new Split(List.of(new Part(0,4,0,2,"SUCCESS")),2,"INCOMPLETE"),
                read(rule("CRLF"), text("AB\r\nC\r")));
        assertEquals(List.of(new Part(0,1,0,0,"SUCCESS"),new Part(1,2,1,1,"SUCCESS")),
                read(rule("NUL"), hex("004100")).parts());
        assertEquals("INVALID", read(new Framing("CRLF",0,0,1,"BE",0,false,1,3,""),text("abc")).status());
    }

    @Test void jsonCandidatesRequireActualGrammarAndRespectEscapedBrackets() {
        var json = rule("JSON");
        byte[] first = text(" {\"é\":[\"\\\"}\"]} \n");
        byte[] rest = text("[true] {");
        var split = splitFragments(json, List.of(new Fragment(0,first,false),
                new Fragment(first.length,rest,false)), () -> false);
        assertEquals("INCOMPLETE",split.status());
        assertEquals(List.of(new Part(0,first.length,0,first.length,"SUCCESS"),
                new Part(first.length,7,first.length,7,"SUCCESS")), split.parts());
        assertEquals(1, split.remaining());
        for (String invalid : List.of("{]", "{[}", "{x}", "{\"x\":0,\"x\":1}", "undefined", "[1,]"))
            assertEquals("INVALID", read(json,text(invalid)).status());
    }

    @Test void assistantCountsEveryCounterexampleWithoutCertifyingAnyRule() {
        byte[] first = hex("0003414243");
        byte[] second = hex("00014400024546");
        var samples = List.of(first, second, hex("000147000248"));
        var result = compare(List.of(rule("LENGTH"),rule("FIXED")),samples,() -> false);
        assertEquals(new Guess(rule("LENGTH"),2,1,3,4,1,List.of(2),"CORPUS_ONLY"),result.getFirst());
        assertEquals(1,result.getLast().compatible());
        var guesses = suggest(samples, () -> false);
        assertTrue(guesses.stream().anyMatch(g -> g.framing().kind().equals("LENGTH")
                && g.framing().width() == 2 && g.framing().order().equals("BE") && g.compatible() == 2));
        assertTrue(suggest(List.of(hex("ff"),hex("ffff")), () -> false).isEmpty());
        assertTrue(suggest(List.of(first), () -> false).stream().allMatch(g -> g.limit().equals("ONE_SAMPLE")));
    }

    @Test void boundsCancellationAndStreamingWithoutRetainingWholeBodies() {
        assertThrows(IllegalArgumentException.class,
                () -> validate(new Framing("LENGTH",0,Integer.MAX_VALUE,4,"BE",0,false,1,1048576,"")));
        assertThrows(IllegalArgumentException.class,
                () -> validate(new Framing("DELIMITER",0,0,1,"BE",0,false,1,1048576,"ff!")));
        assertThrows(IllegalArgumentException.class,
                () -> validate(new Framing("LENGTH",0,0,4,"BE",3,false,1,1048576,"")));
        assertThrows(IllegalArgumentException.class,
                () -> validate(new Framing("LENGTH",0,0,1,"BE",0,true,256,1048576,"")));
        assertThrows(CancellationException.class, () -> split(rule("FIXED"),new byte[8], () -> true));
        var limited = read(rule("NUL"),new byte[65537]);
        assertEquals("PART_LIMIT",limited.status());
        assertEquals(1,limited.remaining());
        var streaming = new Cursor(rule("FIXED"), p -> assertEquals(3,p.length()), () -> false);
        byte[] block = new byte[10000];
        for (int i = 0; i < 30; i++) streaming.accept(i * block.length,block,false);
        assertEquals("SUCCESS",streaming.finish());
        assertEquals(300000,streaming.consumed());
        assertThrows(IllegalStateException.class, () -> streaming.accept(0,block,false));
    }
}
