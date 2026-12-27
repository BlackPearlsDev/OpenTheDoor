package openthedoor.lab;

import org.junit.jupiter.api.Test;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.GZIPOutputStream;

import static java.nio.charset.StandardCharsets.*;
import static org.junit.jupiter.api.Assertions.*;
import static openthedoor.lab.Protocol.*;
import static openthedoor.lab.LabPipeline.*;

class LabPipelineTest {
    private static Step step(String kind) { return new Step(kind,0,-1,""); }
    private static Derived apply(byte[] data, String... steps) {
        return run(Arrays.stream(steps).map(LabPipelineTest::step).toList(),data,() -> false);
    }
    private static byte[] compressed(String kind, byte[] input) throws IOException {
        var bytes = new ByteArrayOutputStream();
        var encoder = new Deflater(6,kind.equals("DEFLATE"));
        try (var stream = kind.equals("GZIP") ? new GZIPOutputStream(bytes)
                : new DeflaterOutputStream(bytes,encoder)) {
            stream.write(input);
        } finally { encoder.end(); }
        return bytes.toByteArray();
    }

    @Test void pipelineKeepsImmutableInputsAndOutputsAndExactParameters() throws Exception {
        byte[] source = "{\"clé\":[1,null,true]}".getBytes(UTF_8);
        byte[] gzip = compressed("GZIP",source);
        byte[] encoded = Base64.getEncoder().encode(gzip);
        byte[] envelope = new byte[encoded.length + 3];
        System.arraycopy(encoded,0,envelope,2,encoded.length);
        var steps = List.of(new Step("RANGE",2,encoded.length,""),step("BASE64"),step("GZIP"),step("JSON"));
        var result = run(steps,envelope,() -> false);
        assertEquals("SUCCESS",result.status());
        assertEquals(steps,result.stages().stream().map(Stage::step).toList());
        assertTrue(result.stages().stream().allMatch(s -> VERSION.equals(s.version())));
        var chain = new byte[][]{envelope, encoded, gzip, source, source};
        for (int i = 0; i < steps.size(); i++) {
            assertArrayEquals(chain[i],result.stages().get(i).input());
            assertArrayEquals(chain[i + 1],result.stages().get(i).output());
        }
        envelope[0] = 77;
        result.stages().getLast().output()[0] = 0;
        result.bytes()[0] = 0;
        assertEquals(0,result.stages().getFirst().input()[0]);
        assertArrayEquals(source,result.stages().getLast().output());
        assertArrayEquals(source,result.bytes());
    }

    @Test void compressedStreamsAreFullyConsumedAndTruncationIsVisible() throws Exception {
        byte[] data = new byte[10000];
        new Random(40008).nextBytes(data);
        for (String kind : List.of("GZIP","ZLIB","DEFLATE")) {
            byte[] compressed = compressed(kind,data);
            assertArrayEquals(data,apply(compressed,kind).bytes());
            var partial = apply(Arrays.copyOf(compressed,compressed.length - 1), kind);
            assertEquals("INCOMPLETE",partial.status());
            assertEquals(0,partial.bytes().length);
            var trailing = apply(Arrays.copyOf(compressed,compressed.length + 1),kind);
            assertEquals("TRAILING_DATA",trailing.stages().getFirst().note());
            if (!kind.equals("DEFLATE")) {
                var inspection = inspect(compressed,() -> false);
                assertEquals(List.of("SIGNATURE","RECOGNIZED","SUCCESS"),inspection.stream().map(Stage::status).toList());
                compressed[compressed.length - 1] ^= 1;
                assertEquals("INVALID",apply(compressed,kind).status());
            }
        }
        assertEquals(List.of("SIGNATURE","INCOMPLETE"),
                inspect(new byte[]{31,-117},() -> false).stream().map(Stage::status).toList());
    }

    @Test void signaturesNeitherTriggerUnverifiedOutputNorInterpretOpaqueTls() {
        assertEquals("INVALID",inspect(new byte[]{31,-117,2}, () -> false).getLast().status());
        assertEquals("OPAQUE", inspect(new byte[]{22,3,3,0,1,1}, () -> false).getFirst().note());
        assertEquals("SIGNATURE",inspect(new byte[]{4,34,77,24},() -> false).getFirst().status());
        assertEquals("SIGNATURE",inspect(new byte[]{40,-75,47,-3},() -> false).getFirst().status());
        assertEquals("UNKNOWN",inspect(new byte[]{-1},() -> false).getFirst().status());
        assertEquals("UTF16BE",inspect(new byte[]{-2,-1,0,65},() -> false).getFirst().step().kind());
        assertEquals("ASCII",inspect("text".getBytes(UTF_8),() -> false).getFirst().step().kind());
    }

    @Test void utfAndAsciiAreStrictAndTextOutputsUseUtf8() {
        String text = "é 🌍";
        assertArrayEquals(text.getBytes(UTF_8),apply(text.getBytes(UTF_16BE),"UTF16BE").bytes());
        assertArrayEquals(text.getBytes(UTF_8),apply(text.getBytes(UTF_16LE),"UTF16LE").bytes());
        assertEquals("INVALID",apply(text.getBytes(UTF_8),"ASCII").status());
        assertEquals("INVALID",apply(new byte[]{-1},"UTF8").status());
        assertEquals("INVALID",apply(new byte[]{1,0,0},"UTF16LE").status());
        assertArrayEquals(new byte[]{-1,0},apply("fF \n00".getBytes(US_ASCII),"HEX").bytes());
        assertEquals("INVALID",apply("F".getBytes(US_ASCII),"HEX").status());
        assertEquals("INVALID",apply("AB==".getBytes(US_ASCII),"BASE64").status());
    }

    @Test void rejectsExternalEntitiesAndMalformedStructuredData() {
        assertEquals("SUCCESS",apply("<r><a/></r>".getBytes(UTF_8),"XML").status());
        String dtd = "<!DOCTYPE a [<!ENTITY x SYSTEM 'urn:blocked'>]><a>&x;</a>";
        assertEquals("INVALID",apply(dtd.getBytes(UTF_8),"XML").status());
        assertEquals("INVALID",apply("{\"a\":1,\"a\":2}".getBytes(UTF_8),"JSON").status());
        var stopped = apply("{a:0}".getBytes(UTF_8),"UTF8","JSON","HEX");
        assertEquals(2,stopped.stages().size());
        assertEquals("INVALID",stopped.status());
        assertEquals(0,stopped.bytes().length);
        assertEquals("UNSUPPORTED",apply(new byte[262145],"XML").status());
    }

    @Test void resourceLimitsAndCooperativeCancellation() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> apply(new byte[1048577],"ASCII"));
        assertThrows(IllegalArgumentException.class, () -> validate(Collections.nCopies(9,step("ASCII"))));
        assertThrows(IllegalArgumentException.class, () -> validate(List.of(step("JAVA"))));
        assertThrows(IllegalArgumentException.class, () -> validate(List.of(new Step("XML",0,-1,"command"))));
        assertThrows(IllegalArgumentException.class, () -> validate(List.of(step("GZIP"),step("ZLIB"),step("DEFLATE"))));
        assertThrows(IllegalArgumentException.class,
                () -> validate(List.of(new Step("RANGE",1,Integer.MAX_VALUE,""))));
        assertEquals("INCOMPLETE",run(List.of(new Step("RANGE",4,4,"")),new byte[7],() -> false).status());
        assertEquals("RATIO_LIMIT",apply(compressed("GZIP",new byte[500000]),"GZIP").stages().getFirst().note());
        byte[] blocks = new byte[128 * 1024];
        byte[] random = new byte[64];
        new Random(40008).nextBytes(random);
        for (int i = 0; i < blocks.length; i += 1024) {
            System.arraycopy(random, 0, blocks, i, 64);
            for (int j = 64; j < 1024; j++) blocks[i+j] = (byte)(j % 255);
        }
        byte[] inner = compressed("GZIP", blocks);
        byte[] outer = compressed("GZIP", inner);
        assertEquals("SUCCESS",apply(inner,"GZIP").status());
        assertEquals("SUCCESS",apply(outer,"GZIP").status());
        assertEquals("RATIO_LIMIT",apply(outer,"GZIP","GZIP").stages().getLast().note());
        byte[] text = new byte[1048576];
        Arrays.fill(text,(byte)0x31);
        assertEquals("OUTPUT_LIMIT",apply(text,"UTF16BE").stages().getFirst().note());
        byte[] data = new byte[500000];
        new Random(40008).nextBytes(data);
        byte[] packed = compressed("ZLIB",data);
        var count = new AtomicInteger();
        assertThrows(CancellationException.class,
                () -> run(List.of(step("ZLIB")),packed,() -> count.incrementAndGet() == 9));
    }

    @Test void mutationCorpusNeverChangesTheSourceOrLeaksFailedOutputs() {
        var random = new Random(40008);
        for (int i = 0; i < 1024; i++) {
            byte[] data = new byte[random.nextInt(256)];
            random.nextBytes(data);
            byte[] expected = data.clone();
            for (String kind : List.of("HEX","BASE64","GZIP","ZLIB","DEFLATE","JSON")) {
                var result = apply(data,kind);
                if (!result.status().equals("SUCCESS")) assertEquals(0,result.bytes().length);
            }
            inspect(data, () -> false);
            assertArrayEquals(expected,data);
        }
    }
}
