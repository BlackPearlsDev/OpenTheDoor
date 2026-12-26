package openthedoor.network;

import io.netty.channel.Channel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.net.ssl.SSLContext;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import static java.nio.charset.StandardCharsets.*;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(25)
final class NettyTransportTest {
    @TempDir Path temp;
    private static final String HOST = "127.0.0.1";
    private static final byte[] BINARY = {0, 10, 0, (byte) 255, (byte) 128, 9};

    private record Sample(long id, boolean sent, String kind, String detail, byte[] payload) {}
    private static final class Recorder implements TransportEvents {
        final List<Sample> samples = new CopyOnWriteArrayList<>();
        final List<String> errors = new CopyOnWriteArrayList<>();
        final AtomicLong opened = new AtomicLong();
        final AtomicLong closed = new AtomicLong();
        final AtomicBoolean saturated = new AtomicBoolean();
        volatile String negotiated = "";
        public long open(Channel ch, InetSocketAddress peer) { return opened.incrementAndGet(); }
        public void close(long id) { closed.incrementAndGet(); }
        public void data(long id, boolean sent, String kind, String detail, byte[] payload) {
            samples.add(new Sample(id, sent, kind, detail, payload));
        }
        public void tls(long id, String version, String cipher) { negotiated = version + " " + cipher; }
        public void error(long id, String code) { errors.add(code); }
        public boolean saturated() { return saturated.get(); }
        Stream<Sample> kind(String kind) { return samples.stream().filter(s -> s.kind().equals(kind)); }
        byte[] all(boolean sent) {
            var bytes = new ByteArrayOutputStream();
            samples.stream().filter(s -> s.sent() == sent).forEach(s -> bytes.writeBytes(s.payload()));
            return bytes.toByteArray();
        }
    }

    private static void waitFor(BooleanSupplier condition) throws Exception {
        long end = System.nanoTime() + SECONDS.toNanos(5);
        while (!condition.getAsBoolean() && System.nanoTime() < end) Thread.sleep(10);
        assertTrue(condition.getAsBoolean());
    }

    private static ListenerConfig settings(Transport transport, int port, int timeout, int connections,
                                           int maxBytes, List<MockRoute> mocks, int fallback, String directory) {
        return new ListenerConfig(UUID.randomUUID().toString(), "Loopback test", "", transport, HOST, port, timeout,
                connections, maxBytes, true, "/ws", mocks, fallback, directory, "", "AUTO");
    }

    private static Socket socket(int port) throws Exception {
        Socket s = new Socket(HOST, port);
        s.setSoTimeout(4000);
        return s;
    }

    private static void send(DatagramSocket client, int port, byte[] payload) throws Exception {
        client.send(new DatagramPacket(payload, payload.length, new InetSocketAddress(HOST, port)));
    }

    private static byte[] receive(DatagramSocket client) throws Exception {
        client.setSoTimeout(4000);
        DatagramPacket d = new DatagramPacket(new byte[65535], 65535);
        client.receive(d);
        return Arrays.copyOf(d.getData(), d.getLength());
    }

    @Test void simultaneousTcpAndUdpCanShareAPortAndStopIndependently() throws Exception {
        var stream = new Recorder();
        var datagrams = new Recorder();
        int port;
        try (var tcp = NettyTransport.bind(ListenerConfig.local(Transport.TCP, 0), null, stream)) {
            port = tcp.port();
            try (var udp = NettyTransport.bind(ListenerConfig.local(Transport.UDP, port), null, datagrams);
                 var client = socket(port);
                 var sender = new DatagramSocket(new InetSocketAddress(HOST, 0))) {
                assertThrows(BindException.class,
                        () -> NettyTransport.bind(ListenerConfig.local(Transport.HTTP, port), null, new Recorder()));
                send(sender, udp.port(), BINARY);
                assertArrayEquals(BINARY, receive(sender));
                byte[] large = new byte[60000];
                new Random(79).nextBytes(large);
                send(sender, udp.port(), large);
                assertArrayEquals(large, receive(sender));
                client.getOutputStream().write(large);
                assertArrayEquals(large, client.getInputStream().readNBytes(large.length));
                waitFor(() -> stream.all(true).length == large.length && datagrams.samples.size() == 4);
                assertArrayEquals(large, stream.all(false));
                assertArrayEquals(large, stream.all(true));
                assertTrue(stream.kind("TCP_FRAGMENT").count() > 2);
                assertArrayEquals(large, datagrams.samples.get(2).payload());
                assertEquals(1, datagrams.opened.get());
            }
            assertEquals(1, datagrams.closed.get());
            try (var client = socket(port)) {
                client.getOutputStream().write(BINARY);
                assertArrayEquals(BINARY, client.getInputStream().readNBytes(BINARY.length));
            }
        }
        assertEquals(2, stream.closed.get());
        try (var rebound = NettyTransport.bind(ListenerConfig.local(Transport.TCP, port), null, new Recorder())) {
            assertEquals(port, rebound.port());
        }
    }

    @Test void udpOversizeIsNeverStoredAsAPrefixAndPeersExpire() throws Exception {
        var r = new Recorder();
        try (var udp = NettyTransport.bind(settings(Transport.UDP, 0, 1, 1, BINARY.length, List.of(), 404, ""), null, r);
             var a = new DatagramSocket(new InetSocketAddress(HOST, 0));
             var b = new DatagramSocket(new InetSocketAddress(HOST, 0))) {
            send(a, udp.port(), new byte[BINARY.length + 1]);
            waitFor(() -> r.errors.contains("DATAGRAM_LIMIT"));
            assertTrue(r.samples.isEmpty());
            send(a, udp.port(), BINARY);
            assertArrayEquals(BINARY, receive(a));
            send(b, udp.port(), BINARY);
            waitFor(() -> r.errors.contains("LIMIT"));
            waitFor(() -> r.closed.get() == 1);
            send(b, udp.port(), BINARY);
            assertArrayEquals(BINARY, receive(b));
            assertEquals(2, r.opened.get());
        }
    }

    @Test void tcpBackpressureConnectionLimitAndTimeoutAreIndependent() throws Exception {
        var r = new Recorder();
        r.saturated.set(true);
        try (var tcp = NettyTransport.bind(settings(Transport.TCP, 0, 2, 1, 1024, List.of(), 404, ""), null, r);
             var a = socket(tcp.port())) {
            waitFor(() -> r.opened.get() == 1);
            a.getOutputStream().write(BINARY);
            try (var b = socket(tcp.port())) {
                waitFor(() -> r.errors.contains("LIMIT"));
                assertEquals(-1, b.getInputStream().read());
            }
            assertTrue(r.samples.isEmpty());
            r.saturated.set(false);
            assertArrayEquals(BINARY, a.getInputStream().readNBytes(BINARY.length));
            waitFor(() -> r.errors.contains("TIMEOUT"));
            assertEquals(-1, a.getInputStream().read());
        }
        assertEquals(1, r.closed.get());
    }

    private static HttpResponse<byte[]> request(HttpClient client, int port, String path, String method) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://" + HOST + ":" + port + path))
                .header("Authorization", "Bearer PRIVATE_AUTH").header("X-Key", "PRIVATE_KEY")
                .timeout(Duration.ofSeconds(4)).method(method, HttpRequest.BodyPublishers.ofByteArray(BINARY)).build();
        return client.send(request, HttpResponse.BodyHandlers.ofByteArray());
    }

    @Test void methodRoutesPreserveBodiesAndFilterCredentialsFromMetadata() throws Exception {
        var r = new Recorder();
        var mocks = MockRoute.METHODS.stream().map(m -> new MockRoute(m, "/test", m.equals("POST") ? 201 : 200,
                "application/octet-stream", Map.of("X-Mock", m), BINARY)).toList();
        try (var server = NettyTransport.bind(settings(Transport.HTTP, 0, 5, 5, 1024, mocks, 410, ""), null, r);
             var client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()) {
            for (var m : MockRoute.METHODS) {
                var response = request(client, server.port(), "/test?token=PRIVATE_TOKEN&page=4", m);
                assertEquals(m.equals("POST") ? 201 : 200, response.statusCode());
                assertEquals(m, response.headers().firstValue("X-Mock").orElseThrow());
                assertEquals("application/octet-stream", response.headers().firstValue("Content-Type").orElseThrow());
                assertArrayEquals(m.equals("HEAD") ? new byte[0] : BINARY, response.body());
            }
            assertEquals(410, request(client, server.port(), "/PRIVATE_PATH", "GET").statusCode());
            waitFor(() -> r.kind("HTTP_RESPONSE").count() == 8);
            assertEquals(8, r.kind("HTTP_REQUEST").count());
            assertEquals(1, r.opened.get());
            assertFalse(r.samples.stream().anyMatch(s -> s.detail().contains("PRIVATE")));
            assertTrue(r.samples.getFirst().detail().contains("query=2 [page]"));
            r.kind("HTTP_REQUEST").forEach(s -> assertArrayEquals(BINARY, s.payload()));
        }
    }

    private static String raw(int port, String line) throws Exception {
        try (var s = socket(port)) {
            s.getOutputStream().write((line + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n").getBytes(US_ASCII));
            return new String(s.getInputStream().readAllBytes(), ISO_8859_1);
        }
    }

    @Test void mockPathsAndFileReadsAreBoundedAndPipelinedResponsesRemainOrdered() throws Exception {
        var r = new Recorder();
        Files.writeString(temp.resolve("first.txt"), "A-FIRST");
        Files.writeString(temp.resolve("second.txt"), "B-SECOND");
        Files.writeString(temp.resolve("private.pem"), "PRIVATE_KEY");
        Files.write(temp.resolve("large.bin"), new byte[1025]);
        try (var server = NettyTransport.bind(settings(Transport.HTTP, 0, 5, 32, 1024, List.of(), 404, temp.toString()), null, r)) {
            for (String target : List.of("/a%2fb", "/%252e%252e/first.txt", "//host/first.txt",
                    "/%5cfirst.txt", "/%2e%2e/first.txt", "/C%3A/x", "/CONIN%24", "/first.txt%3Astream",
                    "/nul.txt", "/LPT1%20.bin", "/first.txt.", "/x%00")) {
                assertTrue(raw(server.port(), "GET " + target).startsWith("HTTP/1.1 400"), target);
            }
            assertTrue(raw(server.port(), "GET /private.pem").startsWith("HTTP/1.1 403"));
            assertTrue(raw(server.port(), "GET /missing").startsWith("HTTP/1.1 404"));
            assertTrue(raw(server.port(), "GET /large.bin").startsWith("HTTP/1.1 500"));
            try (var s = socket(server.port())) {
                String requests = "GET /first.txt HTTP/1.1\r\nHost: localhost\r\n\r\n"
                        + "GET /second.txt HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n";
                s.getOutputStream().write(requests.getBytes(US_ASCII));
                String replies = new String(s.getInputStream().readAllBytes(), ISO_8859_1);
                assertTrue(replies.contains("A-FIRST") && replies.indexOf("B-SECOND") > replies.indexOf("A-FIRST"), replies);
            }
        }
    }

    private static final String UPGRADE = "GET /ws HTTP/1.1\r\nHost: localhost\r\nConnection: Upgrade\r\n"
            + "Upgrade: websocket\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n\r\n";
    private static String head(InputStream input) throws Exception {
        var s = new StringBuilder();
        while (s.length() < 4096 && !s.toString().endsWith("\r\n\r\n")) {
            int b = input.read();
            if (b == -1) break;
            s.append((char) b);
        }
        return s.toString();
    }
    private static void frame(OutputStream out, int flags, byte[] data) throws Exception {
        out.write(flags);
        out.write(128 | data.length);
        byte[] mask = {17, 91, 42, 97};
        out.write(mask);
        for (int i = 0; i < data.length; i++) out.write(data[i] ^ mask[i % 4]);
        out.flush();
    }
    private static byte[] reply(InputStream in, int flags) throws Exception {
        assertEquals(flags, in.read());
        int n = in.read();
        assertTrue(n >= 0 && n < 126);
        return in.readNBytes(n);
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void websocketFramesMessagesAndControlRemainDistinct(boolean secure) throws Exception {
        var r = new Recorder();
        SSLContext serverContext = null, clientContext = null;
        if (secure) {
            Path key = temp.resolve("private.p12");
            var password = UUID.randomUUID().toString().toCharArray();
            Certificates.generate(key, "Transport test", password);
            serverContext = Certificates.server(key, password);
            clientContext = Certificates.client(key, password);
            Arrays.fill(password, (char)0);
        }
        var config = settings(secure ? Transport.WSS : Transport.WS, 0, 8, 4, 1024, List.of(), 404, "");
        try (var server = NettyTransport.bind(config, serverContext, r);
             var s = secure ? clientContext.getSocketFactory().createSocket(HOST, server.port()) : socket(server.port())) {
            s.setSoTimeout(5000);
            if (s instanceof javax.net.ssl.SSLSocket ssl) {
                var params = ssl.getSSLParameters();
                params.setEndpointIdentificationAlgorithm("HTTPS");
                ssl.setSSLParameters(params);
            }
            var in = s.getInputStream();
            var out = s.getOutputStream();
            out.write(UPGRADE.getBytes(US_ASCII));
            assertTrue(head(in).startsWith("HTTP/1.1 101"));
            frame(out, 2, Arrays.copyOfRange(BINARY, 0, 3));
            frame(out, 0x89, new byte[]{42});
            assertArrayEquals(new byte[]{42}, reply(in, 0x8a));
            frame(out, 0x80, Arrays.copyOfRange(BINARY, 3, 6));
            assertArrayEquals(BINARY, reply(in, 0x82));
            byte[] unicode = "café 雪".getBytes(UTF_8);
            frame(out, 1, Arrays.copyOfRange(unicode, 0, 4));
            frame(out, 0x80, Arrays.copyOfRange(unicode, 4, unicode.length));
            assertArrayEquals(unicode, reply(in, 0x81));
            frame(out, 0x88, new byte[]{3, (byte)232});
            assertArrayEquals(new byte[]{3, (byte)232}, reply(in, 0x88));
            waitFor(() -> r.closed.get() == 1);
            assertEquals(1, r.kind("HTTP_RESPONSE").count());
            assertEquals(10, r.kind("WS_FRAME").count());
            assertEquals(2, r.kind("WS_BINARY").count());
            r.kind("WS_BINARY").forEach(samp -> assertArrayEquals(BINARY, samp.payload()));
            assertEquals(2, r.kind("WS_TEXT").count());
            assertEquals(1, r.kind("WS_PING").count());
            assertEquals(1, r.kind("WS_PONG").count());
            assertEquals(2, r.kind("WS_CLOSE").count());
            assertEquals(secure, r.negotiated.startsWith("TLSv1."));
            assertTrue(r.errors.isEmpty(), r.errors::toString);
        }
    }

    @Test void jdkClientReassemblesBinaryEchoAndCanCloseCleanly() throws Exception {
        var r = new Recorder();
        byte[] binary = new byte[100_000];
        new Random(14L).nextBytes(binary);
        try (var server = NettyTransport.bind(ListenerConfig.local(Transport.WS, 0), null, r);
             var client = HttpClient.newHttpClient()) {
            var received = new CompletableFuture<byte[]>();
            var ws = client.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(5))
                    .buildAsync(URI.create("ws://" + HOST + ":" + server.port() + "/ws"), new WebSocket.Listener() {
                        final ByteArrayOutputStream body = new ByteArrayOutputStream();
                        @Override public CompletionStage<?> onBinary(WebSocket socket, java.nio.ByteBuffer data, boolean last) {
                            byte[] part = new byte[data.remaining()];
                            data.get(part);
                            body.writeBytes(part);
                            if (last) received.complete(body.toByteArray());
                            socket.request(1);
                            return null;
                        }
                        @Override public void onError(WebSocket socket, Throwable cause) {
                            received.completeExceptionally(cause);
                        }
                    }).get(5, SECONDS);
            try {
                ws.sendBinary(java.nio.ByteBuffer.wrap(binary), true).get(5, SECONDS);
                assertArrayEquals(binary, received.get(5, SECONDS));
                ws.sendClose(WebSocket.NORMAL_CLOSURE, "").get(5, SECONDS);
                waitFor(() -> r.closed.get() == 1);
            } finally { ws.abort(); }
            assertEquals(2, r.kind("WS_BINARY").count());
            assertTrue(r.errors.isEmpty(), r.errors::toString);
        }
    }

    @Test void refuseNetworkMockPathsAndRejectOversizeHttpBody() throws Exception {
        assertThrows(AccessDeniedException.class, () -> openthedoor.net.http.MockFiles.localDirectory("//invalid/share"));
        assertThrows(AccessDeniedException.class, () -> openthedoor.net.http.MockFiles.localDirectory("\\\\invalid\\share"));
        assertEquals(temp.toRealPath(), openthedoor.net.http.MockFiles.localDirectory(temp.toString()));
        var r = new Recorder();
        try (var server = NettyTransport.bind(settings(Transport.HTTP, 0, 5, 4, 4, List.of(), 404, ""), null, r);
             var client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()) {
            assertEquals(413, request(client, server.port(), "/", "POST").statusCode());
            waitFor(() -> r.errors.contains("SIZE_LIMIT"));
            assertTrue(r.kind("HTTP_REQUEST").findAny().isEmpty());
        }
    }

    @Test void badUpgradeAndOversizedContinuationDoNotProduceAMessage() throws Exception {
        var r = new Recorder();
        try (var server = NettyTransport.bind(settings(Transport.WS, 0, 5, 4, 8, List.of(), 404, ""), null, r)) {
            assertTrue(raw(server.port(), "GET /wrong").startsWith("HTTP/1.1 404"));
            assertTrue(raw(server.port(), "GET /ws").startsWith("HTTP/1.1 400"));
            try (var s = socket(server.port())) {
                s.getOutputStream().write(UPGRADE.getBytes(US_ASCII));
                assertTrue(head(s.getInputStream()).startsWith("HTTP/1.1 101"));
                frame(s.getOutputStream(), 2, BINARY);
                frame(s.getOutputStream(), 0x80, BINARY);
                assertArrayEquals(new byte[]{3, (byte)241}, reply(s.getInputStream(), 0x88));
            }
        }
        assertTrue(r.errors.contains("SIZE_LIMIT"));
        assertTrue(r.kind("WS_BINARY").findAny().isEmpty());
    }
}
