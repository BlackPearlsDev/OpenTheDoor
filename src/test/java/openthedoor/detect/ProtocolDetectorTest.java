package openthedoor.detect;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.GZIPOutputStream;

import static openthedoor.detect.ProtocolDetector.detect;
import static openthedoor.detect.ProtocolDetector.pretty;
import static org.junit.jupiter.api.Assertions.*;

class ProtocolDetectorTest {
    private static byte[] bytes(String value) { return value.getBytes(StandardCharsets.UTF_8); }

    @Test
    void incompleteOrOversizedReadsDoNotConfirmAFormat() {
        assertEquals("EMPTY", detect(null).format());
        assertEquals("INSUFFICIENT", detect(new byte[0]).reason());
        for (byte value : new byte[]{0, 3, 5, 16, 22, 42, '<', '{', 'x'}) {
            assertEquals("UNKNOWN", detect(new byte[]{value}).confidence());
        }
        assertEquals("UNKNOWN", detect(new byte[]{-1, 0, 1, 2}).reason());
        assertEquals("LIMIT", detect(new byte[16385]).reason());
        assertEquals("LOW", detect(new byte[]{0, 2, 0, 1}).confidence());
        assertEquals("TEXT", detect(bytes("MQTT")).format());
        assertEquals("TEXT", detect(bytes("x y")).format());
        assertEquals("NULL_TERMINATED_TEXT", detect(bytes("Bienvenue 👋\0")).format());
        assertEquals("BINARY", detect(bytes("abc\0def")).format());
        assertEquals("BINARY", detect(new byte[]{'A', 'B', -64, -128}).format());
        assertEquals(List.of("JSON"), detect(bytes("{\"key\":")).alternatives());
    }

    @Test
    void strictJsonPreservesDuplicatesAndNumberPrecisionInTheView() {
        byte[] source = bytes("{\"a\":1,\"a\":[1.125000000000000000004,true,null,\"é\"]}");
        byte[] copy = source.clone();
        assertEquals("JSON", detect(source).format());
        assertEquals("STRUCTURE", detect(source).reason());
        String view = pretty(source);
        assertTrue(view.contains("\n  \"a\": 1,\n  \"a\": ["));
        assertTrue(view.contains("1.125000000000000000004"));
        assertArrayEquals(copy, source);
        for (String bad : List.of("{oops}", "[1,]", "['a']", "{}{}", "[NaN]", "[01]", "[/*x*/]",
                "{\"a\":\"\n\"}", "[\"\\x\"]", "[".repeat(40) + "]".repeat(40))) {
            assertNotEquals("JSON", detect(bytes(bad)).format(), bad);
            assertEquals("", pretty(bytes(bad)), bad);
        }
        assertEquals("", pretty(bytes("[\"" + "a".repeat(65536) + "\"]")));
        assertEquals("", pretty(bytes("[".repeat(30) + "0,".repeat(12000) + "1" + "]".repeat(30))));
    }

    @Test
    void xmlRequiresOneSafeDocumentAndOnlyATrailingNulSuggestsXmlSocket() {
        String source = "<?xml version=\"1.0\"?><r><child>2 &amp; 3</child></r>";
        assertEquals("XML", detect(bytes(source)).format());
        assertEquals("XMLSOCKET", detect(bytes(source + "\0")).format());
        assertTrue(pretty(bytes(source + "\0")).contains("\n    <child>2 &amp; 3</child>"));
        for (String bad : List.of("<x>", "<a></b>", "<a/><b/>", "<x:unbound/>",
                "<!DOCTYPE a [<!ENTITY x SYSTEM 'urn:test:external'>]><a>&x;</a>",
                "<!DOCTYPE a [<!ENTITY x 'internal'>]><a>&x;</a>",
                "<x>".repeat(40) + "</x>".repeat(40))) {
            assertNotEquals("XML", detect(bytes(bad)).format());
            assertEquals("", pretty(bytes(bad)));
        }
    }

    @Test
    void requiresACompleteHttpHeaderAndPlausibleWebSocketProof() {
        String request = "GET / HTTP/1.1\r\nHost: localhost\r\n";
        assertEquals("INSUFFICIENT", detect(bytes(request)).reason());
        assertNotEquals("HTTP", detect(bytes(request + "bad field: v\r\n\r\n")).format());
        assertEquals("HTTP", detect(bytes(request + "\r\nbody\0")).format());
        String upgrade = "Connection: Keep-Alive, Upgrade\r\nUpgrade: websocket\r\n";
        String headers = request + upgrade + "Sec-WebSocket-Version: 13\r\nSec-WebSocket-Key: ";
        String key = "dGhlIHNhbXBsZSBub25jZQ==\r\n\r\n";
        var result = detect(bytes(headers + key));
        assertEquals("WEBSOCKET_HANDSHAKE", result.format());
        assertEquals("HIGH", result.confidence());
        assertEquals(List.of("HTTP"), result.alternatives());
        assertThrows(UnsupportedOperationException.class, () -> result.alternatives().add("TEST"));
        assertFalse(result.toString().contains("localhost"));
        assertEquals("HTTP", detect(bytes(headers + "invalid\r\n\r\n")).format());
        assertNotEquals("HTTP", detect(bytes(headers + "invalid\r\nbad field\r\n\r\n")).format());
        assertEquals("HTTP", detect(bytes(headers.replace("GET", "POST") + key)).format());
        String response = "HTTP/1.1 101 Switching Protocols\r\n" + upgrade
                + "Sec-WebSocket-Accept: AAAAAAAAAAAAAAAAAAAAAAAAAAA=\r\n\r\n";
        assertEquals("WEBSOCKET_HANDSHAKE", detect(bytes(response)).format());
        assertEquals("HTTP", detect(bytes(response.replace("101", "200"))).format());
    }

    @Test
    void rejectsFalseTlsMqttAndAmfEnvelopes() {
        assertEquals(List.of("TLS_HANDSHAKE"), detect(new byte[]{22, 3, 1}).alternatives());
        assertNotEquals("TLS_HANDSHAKE", detect(new byte[]{22, 3, 1, 0, 4, 1, 0, 0, 0}).format());
        byte[] connect = {16, 14, 0, 4, 'M', 'Q', 'T', 'T', 5, 2, 0, 30, 0, 0, 1, 'a'};
        assertEquals("MQTT", detect(connect).format());
        connect[9] = 8;
        assertNotEquals("MQTT", detect(connect).format());
        connect[9] = 2;
        connect[12] = 10;
        assertNotEquals("MQTT", detect(connect).format());
        byte[] amf = {0, 3, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 1, 5};
        assertEquals("AMF", detect(amf).format());
        amf[14] = 2;
        assertNotEquals("AMF", detect(amf).format());
    }

    @Test
    void verifiesChecksumsAndBoundsInflation() throws Exception {
        for (boolean gzip : new boolean[]{true, false}) {
            String format = gzip ? "GZIP" : "ZLIB";
            byte[] data = compressed(gzip, 32768);
            assertEquals(format, detect(data).format());
            assertEquals("CHECKSUM", detect(data).reason());
            assertNotEquals(format, detect(Arrays.copyOf(data, data.length + 1)).format());
            assertNotEquals(format, detect(Arrays.copyOf(data, data.length - 1)).format());
            data[data.length - 1] ^= 1;
            assertNotEquals(format, detect(data).format());
            assertEquals("LIMIT", detect(compressed(gzip, 1024 * 1024)).reason());
        }
    }

    private static byte[] compressed(boolean gzip, int length) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var stream = gzip ? new GZIPOutputStream(bytes) : new DeflaterOutputStream(bytes)) {
            stream.write(new byte[length]);
        }
        return bytes.toByteArray();
    }

    @Test
    void arbitraryShortReadsAreNeverMutated() {
        var random = new Random(67543);
        for (int i = 0; i < 2048; i++) {
            byte[] sample = new byte[random.nextInt(2, 257)];
            random.nextBytes(sample);
            byte[] copy = sample.clone();
            ProtocolGuess.valueOf(detect(sample).format());
            assertArrayEquals(copy, sample);
        }
    }
}
