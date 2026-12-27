package openthedoor.inspection.auto;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.*;
import java.util.zip.*;

import static java.nio.charset.StandardCharsets.*;
import static org.junit.jupiter.api.Assertions.*;
import static openthedoor.inspection.auto.AutoDecode.decode;

class AutoDecodeTest {
    private static byte[] bytes(String value) { return value.getBytes(UTF_8); }
    private static byte[] hex(String value) { return HexFormat.of().parseHex(value); }
    private static byte[] join(byte[]... parts) {
        var stream = new ByteArrayOutputStream();
        for (byte[] part : parts) stream.writeBytes(part);
        return stream.toByteArray();
    }
    private static AutoDecode.Part one(byte[] data, String hint) {
        var parts = decode(data, hint, false, false);
        assertEquals(1, parts.size());
        assertEquals(data.length, parts.getFirst().size());
        assertEquals(0, parts.getFirst().offset());
        return parts.getFirst();
    }

    @Test void strictDocumentsAcrossOneDirectionalByteRange() {
        var a = bytes("{\"type\":\"été\\\"{}[]\",\"count\":15}\n");
        var b = bytes("[true,null]");
        var c = bytes("{\"tail\":");
        var parts = decode(join(a,b,c), "TCP", false, false);
        assertEquals(3, parts.size());
        assertEquals("JSON", parts.getFirst().format());
        assertTrue(parts.getFirst().content().contains("\n  \"count\": 15\n"));
        assertEquals(a.length, parts.get(1).offset());
        assertEquals("JSON", parts.get(1).format());
        assertEquals(a.length + b.length, parts.getLast().offset());
        assertEquals("FRAGMENT", parts.getLast().note());
        assertEquals("FRAGMENT", one(c,"TCP").note());
        assertNotEquals("JSON", one(bytes("{\"x\":1,\"x\":2}"),"JSON").format());
        assertNotEquals("JSON", one(bytes("[1]garbage"),"TCP").format());
        assertNotEquals("JSON", one(bytes("{a:0}"),"JSON").format());
        assertNotEquals("JSON", one(bytes("true"),"TCP").format());
        assertEquals("ASCII", one(bytes("PING"),"TCP").format());
        assertEquals("FRAGMENT", one(bytes("PING"),"TCP").note());
        assertEquals("DECODED", decode(bytes("PING"),"UDP",true,false).getFirst().note());
    }

    @Test void utfAndXml() {
        assertEquals("UTF-8", one(bytes("ゲーム"), "TCP").format());
        assertEquals("UTF-16", one("Bonjour à tous".getBytes(UTF_16), "TCP").format());
        assertEquals("UTF-16LE", one("Bonjour".getBytes(UTF_16LE), "TCP").format());
        assertEquals("UNKNOWN", one("Bonjour".getBytes(UTF_16BE), "TCP").note());
        assertEquals("JSON", one("[\"été\"]".getBytes(UTF_16), "TCP").format());
        assertEquals("XML", one(bytes("<root><x>hello</x></root>"), "TCP").format());
        assertNotEquals("XML", one(bytes("<!DOCTYPE x><x/>"),"TCP").format());
        assertNotEquals("XML", one(bytes("<x>"),"TCP").format());
        assertEquals("BINARY", one(hex("c0af"),"TCP").category());
        assertEquals("BINARY", one(hex("fffe00d8"),"TCP").category());
        assertFalse(one(bytes("abc\u202eok"),"TCP").content().contains("\u202e"));
    }

    @Test void nulDelimiterRequiresAnEntireSeriesOfStructuredDocuments() {
        var a = bytes("<hello/>\0");
        var b = bytes("{\"type\":1}\0");
        var result = decode(join(a,b),"TCP",false,false);
        assertEquals(2,result.size());
        assertEquals("XML",result.getFirst().format());
        assertEquals(a.length,result.getFirst().size());
        assertEquals("JSON",result.getLast().format());
        assertEquals(a.length,result.getLast().offset());
        assertEquals(b.length,result.getLast().size());
        assertEquals("UNKNOWN",one(join(a,hex("ff00")),"TCP").format());
        assertEquals("BINARY",one(join(a,bytes("unstructured\0")),"TCP").category());
    }

    @Test void defaultDetailsAndAllPreviewsHidePrivateValues() {
        var data = bytes("{\"type\":\"Cherry\",\"access_token\":\"Sesame\",\"nested\":{\"password\":[\"Sesame\"]}}");
        var safe = one(data,"TCP");
        var local = decode(data,"TCP",false,true).getFirst();
        assertTrue(safe.content().contains("Cherry"));
        assertFalse(safe.content().contains("Sesame"));
        assertTrue(local.content().contains("Sesame"));
        assertFalse(local.preview().contains("Sesame"));
        assertFalse(local.preview().contains("Cherry"));
        assertEquals(local.preview(), safe.preview());
        assertFalse(one(bytes("Authorization: Bearer Sesame"),"TCP").content().contains("Sesame"));
        assertFalse(one(bytes("<secret>Sesame</secret>"),"TCP").content().contains("Sesame"));
        var binary = join(hex("fa"),bytes("password=Sesame"));
        assertFalse(one(binary,"UDP").content().contains("Sesame"));
        assertTrue(decode(binary,"UDP",true,true).getFirst().content().contains("Sesame"));
        assertTrue(one(hex("00ffff414243"),"UDP").content().contains("00 FF FF 41 42 43"));
        assertTrue(one(hex("00ffff414243"),"UDP").content().contains("ABC"));
    }

    @Test void httpSegmentationReusesSourceSpansAndMasksHeaders() {
        byte[] first = bytes("POST /?token=Sesame HTTP/1.1\r\nHost: test.invalid\r\nCookie: Sesame\r\n"
                + "Transfer-Encoding: chunked\r\n\r\n3\r\n{\"a\r\n4\r\n\":1}\r\n0\r\n\r\n");
        byte[] second = bytes("GET / HTTP/1.1\r\nHost: test.invalid\r\n\r\n");
        byte[] tail = bytes("POST / HTTP/1.1\r\nHost: test.invalid\r\nContent-Length: 3\r\n\r\nab");
        var parts = decode(join(first, second, tail),"TCP",false,false);
        assertEquals(3, parts.size());
        assertEquals("HTTP → JSON", parts.getFirst().format());
        assertEquals(first.length, parts.getFirst().size());
        assertFalse(parts.getFirst().content().contains("Sesame"));
        assertTrue(parts.getFirst().content().contains("\"a\": 1"));
        assertEquals("HTTP", parts.get(1).format());
        assertEquals(first.length, parts.get(1).offset());
        assertEquals(first.length + second.length, parts.get(2).offset());
        assertEquals("FRAGMENT", parts.get(2).note());
        assertNotEquals("HTTP",one(tail,"HTTP").format());
        assertNotEquals("HTTP",one(bytes("GET / HTTP/1.1\r\nHost: x\r\nContent-Length: 0\r\n"
                + "Transfer-Encoding: chunked\r\n\r\n"),"TCP").format());
    }

    @Test void upgradedStreamsRequireEvidenceAndJoinFragmentedFrames() {
        var response = bytes("HTTP/1.1 101 Switching Protocols\r\nConnection: Upgrade\r\nUpgrade: websocket\r\n"
                + "Sec-WebSocket-Accept: AAAAAAAAAAAAAAAAAAAAAAAAAAA=\r\n\r\n");
        var frames = hex("01017b890080017d"); // text {, interleaved ping, continuation }
        var result = decode(join(response,frames),"TCP",false,false);
        assertEquals(2,result.size());
        assertEquals("HTTP",result.getFirst().format());
        assertEquals("WEBSOCKET → JSON",result.get(1).format());
        assertEquals(response.length,result.get(1).offset());
        assertEquals(frames.length,result.get(1).size());
        assertEquals("UNKNOWN",one(frames,"TCP").format());
        assertEquals("FRAGMENT",one(hex("01017b"),"WEBSOCKET").note());
        var request = bytes("GET / HTTP/1.1\r\nHost: test.invalid\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                + "Sec-WebSocket-Key: AAAAAAAAAAAAAAAAAAAAAA==\r\nSec-WebSocket-Version: 13\r\n\r\n");
        var client = join(request,hex("8182010203047a7f"));
        assertEquals("FRAGMENT",decode(client,"TCP",false,false).getLast().note());
        assertEquals("WEBSOCKET → JSON",decode(client,"HTTP_WEBSOCKET_CLIENT",false,false).getLast().format());
        assertEquals("FRAGMENT",decode(join(request,frames),"HTTP_WEBSOCKET_CLIENT",false,false).getLast().note());
    }

    @Test void dnsValidatesEachPrefixedMessageBeforeShowingIt() {
        byte[] query = hex("abcd01000001000000000000016107696e76616c69640000010001");
        assertEquals("DNS",one(query,"DNS").format());
        assertTrue(one(query,"DNS").content().contains("a.invalid"));
        byte[] packet = join(new byte[]{0,(byte)query.length},query);
        var parts = decode(join(packet,packet,new byte[]{0,12,0}),"DNS_TCP",false,false);
        assertEquals(3,parts.size());
        assertEquals(packet.length,parts.get(1).offset());
        assertEquals("DNS",parts.get(1).format());
        assertEquals("FRAGMENT",parts.get(2).note());
        query[12] = (byte)192;
        assertNotEquals("DNS",one(query,"DNS").format());
    }

    private static byte[] compress(byte[] body,String kind) throws IOException {
        var out = new ByteArrayOutputStream();
        var encoder = new Deflater(6,kind.equals("DEFLATE"));
        try (var stream = kind.equals("GZIP") ? new GZIPOutputStream(out) : new DeflaterOutputStream(out,encoder)) {
            stream.write(body);
        } finally { encoder.end(); }
        return out.toByteArray();
    }

    @Test void compressedContentRequiresValidationAndPreservesWireLength() throws Exception {
        byte[] json = bytes("{\"score\":123}");
        for (String kind : List.of("GZIP","ZLIB","DEFLATE")) {
            byte[] data = compress(json,kind);
            var view = one(data,kind.equals("DEFLATE") ? kind : "TCP");
            assertEquals(kind + " → JSON",view.format());
            assertEquals("COMPRESSED",view.note());
            assertTrue(view.content().contains("\"score\": 123"));
            assertNotEquals(view.format(),one(join(data,new byte[]{0}),kind).format());
            if (kind.equals("DEFLATE")) assertNotEquals(view.format(),one(data,"TCP").format());
            if (kind.equals("GZIP") || kind.equals("ZLIB")) {
                data[data.length-1] ^= 1;
                assertNotEquals(view.format(),one(data,"TCP").format());
            }
        }
        byte[] packed = compress(json,"DEFLATE");
        byte[] wire = join(bytes("HTTP/1.1 200 OK\r\nContent-Encoding: deflate\r\nContent-Length: "
                + packed.length + "\r\n\r\n"),packed);
        assertEquals("HTTP → DEFLATE → JSON",one(wire,"TCP").format());
        var bomb = compress(new byte[500000],"ZLIB");
        assertFalse(one(bomb,"TCP").format().contains("ZLIB"));
        var nested = compress(compress(json,"GZIP"),"ZLIB");
        assertEquals("ZLIB → GZIP → JSON",one(nested,"TCP").format());
        assertFalse(one(compress(nested,"GZIP"),"TCP").format().contains("JSON"));
    }

    @Test void opaqueDataNeverGetsAnInnerDecoder() {
        var app = hex("17030300027b7d");
        assertEquals("ENCRYPTED",one(app,"TCP").category());
        assertEquals("",one(app,"TCP").content());
        assertEquals("ENCRYPTED",decode(bytes("{}"),"TLS",false,true).getFirst().category());
        assertNotEquals("ENCRYPTED",one(hex("170303"),"TCP").category());
        assertNotEquals("ENCRYPTED",one(hex("170303ffff0000"),"TCP").category());
        assertNotEquals("ENCRYPTED",one(join(app,bytes("abc")),"TCP").category());
    }

    @Test void boundsAndImmutability() {
        assertTrue(decode(new byte[]{},null,false,false).isEmpty());
        assertEquals("TRUNCATED",one(new byte[1048577],"UDP").note());
        assertEquals("TRUNCATED",one(bytes("x ".repeat(12000)),"UDP").note());
        assertEquals("TRUNCATED",one(new byte[65536],"TCP").note());
        var random = new Random(2093);
        for (int i=1;i<=128;i++) {
            byte[] data = new byte[i];
            random.nextBytes(data);
            var saved = data.clone();
            var parts = decode(data,i%2==0?"WEBSOCKET":"TCP",false,false);
            assertArrayEquals(saved,data);
            int next=0;
            for (var part : parts) {
                assertEquals(next,part.offset());
                assertTrue(part.size()>0);
                assertTrue(part.content().length()<=16386);
                next += part.size();
            }
            assertEquals(data.length,next);
        }
    }

    @Test void longJsonSequenceKeepsFreshStructuresAndSourceCoordinates() {
        var source = bytes("{}\n".repeat(9000) + "{\"score\":73}{");
        var parts = decode(source,"TCP",false,false);
        assertEquals(512,parts.size());
        assertEquals("TRUNCATED",parts.getFirst().note());
        assertEquals("FRAGMENT",parts.getLast().note());
        assertEquals(27000,parts.get(parts.size()-2).offset());
        assertTrue(parts.get(parts.size()-2).content().contains("\"score\": 73"));
        assertEquals(source.length,parts.stream().mapToInt(AutoDecode.Part::size).sum());
    }
}
