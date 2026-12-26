package openthedoor.detect;

import org.junit.jupiter.api.Test;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngineResult;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.GZIPOutputStream;

import static openthedoor.detect.PacketTypeDetector.detect;
import static openthedoor.detect.ProtocolGuess.*;
import static org.junit.jupiter.api.Assertions.*;

class PacketTypeDetectorTest {
    @Test
    void amfRequiresAnEnvelopeAndDoesNotShadowLengthPrefixes() {
        for (byte first : new byte[]{0, 3, 17}) {
            assertNotEquals(AMF, detect(new byte[]{first, 1, 2, 3, 4}));
        }
        assertEquals(AMF, detect(new byte[]{0, 3, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 1, 5}));
        assertEquals(LENGTH_PREFIXED, detect(new byte[]{0, 0, 0, 2, 1, 2}));
        assertEquals(LENGTH_PREFIXED, detect(new byte[]{0, 1, 42}));
    }

    @Test
    void mqttNeedsACompleteConnectFrame() {
        byte[] connect = {16, 13, 0, 4, 'M', 'Q', 'T', 'T', 4, 2, 0, 30, 0, 1, 'a'};
        assertEquals(MQTT, detect(connect));
        for (int i = 0; i < connect.length; i++) assertNotEquals(MQTT, detect(Arrays.copyOf(connect, i)));
        assertNotEquals(MQTT, detect("MQTT".getBytes(StandardCharsets.US_ASCII)));
        assertNotEquals(MQTT, detect(new byte[]{0x10, 0x01, 0x00}));
        connect[9] = 1;
        assertNotEquals(MQTT, detect(connect));
    }

    @Test
    void httpAndWebSocketMustHaveSupportingHeaders() {
        String request = "GET /socket HTTP/1.1\r\nUpgrade: websocket\r\n";
        assertEquals(HTTP, detect((request + "\r\n").getBytes(StandardCharsets.US_ASCII)));
        request += "Connection: keep-alive, Upgrade\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n\r\n";
        assertEquals(WEBSOCKET_HANDSHAKE, detect(request.getBytes(StandardCharsets.US_ASCII)));
        assertNotEquals(HTTP, detect("not HTTP/1.1".getBytes(StandardCharsets.US_ASCII)));
        assertNotEquals(TLS_HANDSHAKE, detect(new byte[]{22, 3, 1}));
    }

    @Test
    void recognizesLocalTlsClientHelloWithoutOpeningASocket() throws Exception {
        var client = SSLContext.getDefault().createSSLEngine();
        client.setUseClientMode(true);
        client.beginHandshake();
        var output = ByteBuffer.allocate(client.getSession().getPacketBufferSize());
        var result = client.wrap(ByteBuffer.allocate(0), output);
        assertEquals(SSLEngineResult.Status.OK, result.getStatus());
        byte[] record = Arrays.copyOf(output.array(), result.bytesProduced());
        assertEquals(TLS_HANDSHAKE, detect(record));
        assertNotEquals(TLS_HANDSHAKE, detect(Arrays.copyOf(record, 9)));
    }

    @Test
    void compressedStreamsDoNotMatchMqtt() throws IOException {
        ByteArrayOutputStream gzip = new ByteArrayOutputStream();
        try (var stream = new GZIPOutputStream(gzip)) { stream.write(42); }
        assertEquals(GZIP, detect(gzip.toByteArray()));
        ByteArrayOutputStream zlib = new ByteArrayOutputStream();
        try (var stream = new DeflaterOutputStream(zlib)) { stream.write(42); }
        assertEquals(ZLIB, detect(zlib.toByteArray()));
    }
}
