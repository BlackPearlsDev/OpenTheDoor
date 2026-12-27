package openthedoor.inspection.auto;

import java.io.ByteArrayOutputStream;
import java.util.*;
import java.util.concurrent.CancellationException;

import org.junit.jupiter.api.Test;

import static java.nio.charset.StandardCharsets.UTF_8;
import static openthedoor.inspection.auto.AutoDecode.*;
import static org.junit.jupiter.api.Assertions.*;

class AutomaticV2Test {
    private static byte[] hex(String src) { return HexFormat.of().parseHex(src.replace(" ","")); }
    private static byte[] data(String text) { return text.getBytes(UTF_8); }
    private static byte[] join(byte[]... parts) {
        var stream = new ByteArrayOutputStream();
        for (byte[] part : parts) stream.writeBytes(part);
        return stream.toByteArray();
    }
    private static Part one(byte[] data,String hint) {
        var rows = decode(data,hint,hint.equals("UDP"),false);
        assertEquals(1,rows.size());
        assertEquals(data.length,rows.getFirst().size());
        return rows.getFirst();
    }
    private static byte[] http(String type,byte[] body) {
        return join(data("HTTP/1.1 200 OK\r\nContent-Type: "+type+"\r\nContent-Length: "+body.length+"\r\n\r\n"),body);
    }

    @Test void structuralObjectCandidatesNeverClaimSchemas() {
        var corpus = Map.of(
                "MSGPACK",hex("81 a573636f7265 2a"),
                "CBOR",hex("a1 6573636f7265 182a"),
                "BSON",hex("10000000 10 73636f726500 2a000000 00"),
                "AMF0",hex("03 0005 73636f7265 00 4045000000000000 000009"),
                "AMF3",hex("0a 0b 01 0b 73636f7265 04 2a 01"));
        for (var entry : corpus.entrySet()) {
            var bytes = entry.getValue();
            Part row = one(bytes,"TCP");
            assertEquals(entry.getKey(),row.format());
            assertEquals("CANDIDATE",row.note());
            assertTrue(row.content().contains("\"score\": 42"),row.content());
            assertFalse(row.preview().contains("42"));
            assertNotEquals(row.format(),one(join(bytes,hex("00")),"TCP").format());
            for (int i=1;i<bytes.length;i++)
                assertNotEquals(row.format(),one(Arrays.copyOf(bytes,i),"TCP").format());
        }
        var cbor = corpus.get("CBOR");
        assertEquals("DECODED",one(join(hex("d9d9f7"),cbor),"UDP").note());
        assertEquals("HTTP → CBOR",one(http("application/cbor",cbor),"TCP").format());
        assertEquals("HTTP → MSGPACK",one(http("application/msgpack",hex("93010203")),"TCP").format());
        assertEquals("UNKNOWN",one(hex("93010203"),"TCP").format());
    }

    @Test void binarySubsetsRejectDuplicateKeysUnsupportedReferencesAndUnsafeLengths() {
        for (String invalid : List.of("82a16101a16102","a2616101616102","81a161dbffffffff",
                "a16161fb7ff0000000000000","81a178c70301abcd00","0a0701","0a0b010401",
                "03 0001 78 07 0000 000009","0d00000010 7800 2a000000 01",
                "81a2c0af01","81a161df7fffffff","a16161bf616103ff")) {
            var part = one(hex(invalid),"TCP");
            assertNotEquals("CANDIDATE",part.note(),invalid);
        }
        assertNotEquals("MSGPACK",one(hex("81a161"+"91".repeat(90)+"02"),"UDP").format());
        assertNotEquals("MSGPACK",one(hex("81a161dd00000400"+"01".repeat(1024)),"UDP").format());
        var signed = one(hex("0a13010b73636f726504ffffffff"),"TCP");
        assertTrue(signed.content().contains("-1"),signed.content());
        assertTrue(one(hex("81a161cfffffffffffffffff"),"TCP").content().contains("18446744073709551615"));
        assertTrue(one(hex("81a161c0"),"TCP").content().contains("\"a\": null"));
    }

    @Test void binaryFieldPrivacySurvivesHttpAndNestedObjects() {
        var bytes = join(hex("82a573636f72652aa5746f6b656ea6"),data("Sesame"));
        for (byte[] wire : List.of(bytes,http("application/msgpack",bytes))) {
            var safe = one(wire,"TCP");
            var local = decode(wire,"TCP",false,true).getFirst();
            assertTrue(safe.content().contains("42"));
            assertFalse(safe.content().contains("Sesame"));
            assertTrue(local.content().contains("Sesame"));
            assertEquals(safe.preview(),local.preview());
            assertFalse(local.preview().contains("Sesame"));
        }
        var request = one(data("GET /ping?access_token=X HTTP/1.1\r\nHost: lab.invalid\r\nCookie: Sesame\r\n\r\n"),"TCP");
        assertTrue(request.content().contains("GET /ping?…"));
        assertTrue(request.content().contains("lab.invalid"));
        assertFalse(request.content().contains("access_token"));
        assertFalse(request.content().contains("Sesame"));
    }

    @Test void protobufWireRequiresContextAndNeverInventsNames() {
        var bytes = join(hex("0896011206"),data("Sesame"),hex("1d04030201"));
        var safe = one(bytes,"UDP");
        assertEquals("PROTO_WIRE",safe.note());
        assertTrue(safe.content().contains("#1 · VARINT = 150"));
        assertTrue(safe.content().contains("#3 · I32 = 16909060"));
        assertFalse(safe.content().contains("Sesame"));
        assertFalse(safe.content().contains("name"));
        assertTrue(decode(bytes,"UDP",true,true).getFirst().content().contains("Sesame"));
        assertNotEquals("PROTOBUF",one(bytes,"TCP").format());
        assertNotEquals("PROTOBUF",one(hex("0801"),"UDP").format());
        assertEquals("HTTP → PROTOBUF",one(http("application/protobuf",hex("0801")),"TCP").format());
        for (String invalid : List.of("0001","0801ff","088000","0a060001","0b00","0880808080808080808002"))
            assertNotEquals("PROTOBUF",one(hex(invalid),"PROTOBUF").format());
    }

    @Test void framingNeedsTwoWholeStructuredDocumentsAndKeepsSourceCoordinates() {
        var a = data("{\"score\":42}");
        var b = data("[1,2]");
        for (var lengths : List.of(new String[]{"0c","05"},new String[]{"000c","0005"},
                new String[]{"0c00","0500"},new String[]{"0c000000","05000000"},new String[]{"0000000c","00000005"})) {
            var first = join(hex(lengths[0]),a);
            var pair = join(first,hex(lengths[1]),b);
            var rows = decode(pair,"TCP",false,false);
            assertEquals(2,rows.size());
            assertEquals("FRAMED",rows.getFirst().note());
            assertEquals(first.length,rows.getFirst().size());
            assertEquals(first.length,rows.getLast().offset());
            assertEquals(pair.length-first.length,rows.getLast().size());
            assertTrue(rows.getFirst().content().contains("42"));
            assertNotEquals("FRAMED",one(first,"TCP").note());
            assertNotEquals("FRAMED",one(join(pair,hex("80")),"TCP").note());
        }
        assertNotEquals("FRAMED",one(hex("00030102030003040506"),"TCP").note());
    }

    @Test void http2RequiresPrefaceAndStructurallyValidSettings() {
        var preface = data("PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n");
        var settings = hex("000006040000000000 000500004000");
        var joined = join(preface,settings,hex("000008060000000000"),data("12345678"));
        assertTrue(http2Preface(joined));
        var parsed = one(joined,"TCP");
        assertEquals("HTTP/2",parsed.format());
        assertTrue(parsed.content().contains("PING"));
        assertFalse(parsed.content().contains("12345678"));
        assertEquals("HTTP/2",one(settings,"HTTP2_SERVER").format());
        assertNotEquals("HTTP/2",one(settings,"TCP").format());
        assertNotEquals("HTTP/2",one(preface,"TCP").format());
        assertEquals("TRUNCATED",one(join(joined,hex("00")),"TCP").note());
        settings[8]=1;
        assertFalse(http2Preface(join(preface,settings)));
        settings[8]=0;
        settings[11]=1;
        assertFalse(http2Preface(join(preface,settings)));
    }

    @Test void quicRequiresValidLengthsRecognizedVersionAndContextForShortHeaders() {
        var scid = hex("a1a2a3a4");
        var payload = data("{\"secret\":\"Sesame\"} ");
        assertEquals(20,payload.length);
        for (var header : List.of("c000000001","d06b3343cf")) {
            var packet = join(hex(header+"08010203040506070804"),scid,hex("0014"),payload);
            assertTrue(quicLongHeader(packet));
            assertArrayEquals(scid,quicSourceId(packet));
            var part = one(packet,"UDP");
            assertEquals("QUIC",part.format());
            assertEquals("ENCRYPTED",part.category());
            assertEquals("",part.content());
            assertEquals("CANDIDATE",part.note());
            assertNotEquals("QUIC",one(packet,"TCP").format());
            assertFalse(quicLongHeader(Arrays.copyOf(packet,packet.length-1)));
            assertFalse(quicLongHeader(join(packet,hex("00"))));
            packet[1]^=1;
            assertFalse(quicLongHeader(packet));
        }
        var shortHeader = join(hex("40"),scid,payload);
        assertTrue(quicDestination(shortHeader,scid));
        assertFalse(quicDestination(shortHeader,hex("00010203")));
        assertFalse(quicDestination(shortHeader,new byte[0]));
        assertNotEquals("QUIC",one(shortHeader,"UDP").format());
        assertEquals("QUIC",one(shortHeader,"QUIC").format());
        assertFalse(quicLongHeader(hex("c000000001ff")));
    }

    @Test void tlsFlowEvidenceRequiresAnActualHello() {
        var client = join(hex("160301002d 01000029 0303"),new byte[32],hex("00 0002 1301 01 00"));
        assertTrue(tlsHandshake(client));
        assertEquals("ENCRYPTED",one(join(client,new byte[20000]),"TCP").category());
        assertFalse(tlsHandshake(Arrays.copyOf(client,client.length-1)));
        assertFalse(tlsHandshake(hex("17030300027b7d")));
        assertEquals("CANDIDATE",one(hex("17030300027b7d"),"TCP").note());
        assertNotEquals("ENCRYPTED",one(hex("17030300027b7d"),"UDP").category());
        client[43]=100;
        assertFalse(tlsHandshake(client));
    }

    @Test void lz4IndependentFrameChecksHeaderBoundariesAndOutputBudget() {
        // Standard independent frame descriptor 60 40 82. First literal 'A', match of 12, 5 final literals.
        byte[] raw = join(hex("04224d18604082 0a000000 1841010050"),data("12345"),new byte[4]);
        assertEquals("LZ4 → ASCII",one(raw,"TCP").format());
        assertEquals("A".repeat(13)+"12345",one(raw,"TCP").content());
        assertNotEquals("LZ4 → ASCII",one(join(raw,hex("00")),"TCP").format());
        var altered = raw.clone();
        altered[6]^=1;
        assertEquals("UNKNOWN",one(altered,"TCP").format());
        raw[13]=0;
        assertEquals("UNKNOWN",one(raw,"TCP").format());
        var bomb = join(hex("04224d18604082 45000000 1f410100"),hex("ff".repeat(58)+"0550"),data("12345"),new byte[4]);
        assertEquals("UNKNOWN",one(bomb,"TCP").format());
        var json = join(hex("04224d18604082 02000080"),data("{}"),new byte[4]);
        assertEquals("LZ4 → JSON",one(json,"TCP").format());
        var prefixed = join(hex("0011"),json);
        var pair = decode(join(prefixed,prefixed),"TCP",false,false);
        assertEquals(2,pair.size());
        assertEquals("FRAMED",pair.getLast().note());
        assertEquals("LZ4 → JSON",pair.getLast().format());
        assertEquals(prefixed.length,pair.getLast().offset());
    }

    @Test void zstdEnvelopeAndDeclaredBrotliAreNotPresentedAsDecoded() {
        var zstd = hex("28b52ffd 2004 210000 41424344");
        assertEquals("ZSTD",one(zstd,"TCP").format());
        assertEquals("UNSUPPORTED",one(zstd,"TCP").note());
        assertNotEquals("ZSTD",one(Arrays.copyOf(zstd,8),"TCP").format());
        assertNotEquals("ZSTD",one(hex("28b52ffd"),"TCP").format());
        var br = one(data("HTTP/1.1 200 OK\r\nContent-Encoding: br\r\nContent-Length: 2\r\n\r\n{}"),"TCP");
        assertEquals("HTTP → BROTLI",br.format());
        assertEquals("UNSUPPORTED",br.note());
        assertFalse(br.content().contains("{}"));
    }

    @Test void cancellationKeepsSourceIntactAndNoiseStaysUnknown() {
        var random = new Random(9400);
        for (int i=0; i<512; i++) {
            var bytes = new byte[32+random.nextInt(224)];
            random.nextBytes(bytes);
            var copy = bytes.clone();
            assertEquals("UNKNOWN",one(bytes,"UDP").format());
            assertArrayEquals(copy,bytes);
        }
        Thread.currentThread().interrupt();
        try { assertThrows(CancellationException.class,()->decode(hex("4d00"),"TCP",false,false)); }
        finally { Thread.interrupted(); }
    }
}
