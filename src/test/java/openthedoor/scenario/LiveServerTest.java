package openthedoor.scenario;

import java.io.ByteArrayOutputStream;
import java.net.*;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import openthedoor.lab.Protocol;
import openthedoor.scenario.Scenario.Flow;
import openthedoor.network.*;
import openthedoor.storage.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import static java.nio.charset.StandardCharsets.UTF_8;
import static openthedoor.scenario.Scenario.*;
import static org.junit.jupiter.api.Assertions.*;

/** Synthetic fixtures only. All clients are independent JDK clients of our own ephemeral sockets. */
@Timeout(30)
class LiveServerTest {
    private static final String LOCAL = "127.0.0.1";
    private static final byte[] BINARY = {0, 1, (byte)255, 0, 3};
    @TempDir Path temp;
    ProjectStore store;
    NetworkService service;

    @BeforeEach void setup() {
        store = new ProjectStore(temp.resolve("workspace"));
        service = new NetworkService(store, store.create("Synthetic", ""));
    }

    @AfterEach void teardown() {
        service.close();
        store.close();
    }

    static void await(BooleanSupplier done) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
        while (!done.getAsBoolean() && System.nanoTime() < until) TimeUnit.MILLISECONDS.sleep(10);
        assertTrue(done.getAsBoolean());
    }

    static Protocol.Framing framing(String kind) {
        return new Protocol.Framing(kind, 0, 0, 2, "BE", 0, false, 1, 65536, "");
    }

    static Endpoint endpoint(String transport, int port, int timeout) {
        return new Endpoint("s" + transport, transport, transport, port, "/ws", timeout, "", 0,
                transport.equals("TCP") ? framing("LENGTH") : Protocol.Framing.single());
    }

    static Server synthetic(List<Endpoint> endpoints, int delay, int maxSessions) {
        var flows = new ArrayList<Flow>();
        for (var ep : endpoints) {
            String event = ScenarioKit.event(ep);
            boolean http = event.equals("HTTP");
            var blocks = new ArrayList<Block>();
            blocks.add(new Block("start", event, "", 0, 0, http ? Map.of("method", "POST", "path", "/example") : Map.of()));
            if (delay > 0) blocks.add(new Block("wait", "WAIT", "", 100, 0, Map.of("ms", "" + delay)));
            blocks.add(new Block("send", "SEND", "", 200, 0, http ? Map.of("format", "TEXT", "status", "201",
                    "contentType", "text/plain", "value", "${query.name} ${header.x-test} ${text}") : Map.of("format", "ECHO")));
            blocks.add(new Block("stop", "STOP", "", 400, 0, Map.of()));
            var edges = new ArrayList<Edge>();
            for (int i = 1; i < blocks.size(); i++)
                edges.add(new Edge(blocks.get(i - 1).id(), "NEXT", blocks.get(i).id()));
            flows.add(new Flow("flow" + ep.id(), ep.id(), ep.id(), 0, blocks, edges));
        }
        return new Server(FORMAT, UUID.randomUUID().toString(), "Synthetic", "", "", 1, endpoints, List.of(),
                flows, List.of(), List.of("INITIAL"), "INITIAL", List.of(), List.of(),
                new Limits(128, 8, 65536, 5000, maxSessions));
    }

    int port(LiveServer server, String transport) {
        return service.listener(server.listeners().get("s" + transport)).port();
    }

    static Socket socket(int port) throws Exception {
        var socket = new Socket(LOCAL, port);
        socket.setSoTimeout(4000);
        return socket;
    }

    static final class Receiver implements WebSocket.Listener {
        final BlockingQueue<Object> messages = new LinkedBlockingQueue<>();
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        final StringBuilder text = new StringBuilder();
        @Override public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            text.append(data);
            if (last) { messages.add(text.toString()); text.setLength(0); }
            ws.request(1);
            return null;
        }
        @Override public CompletionStage<?> onBinary(WebSocket ws, ByteBuffer data, boolean last) {
            while (data.hasRemaining()) bytes.write(data.get());
            if (last) { messages.add(bytes.toByteArray()); bytes.reset(); }
            ws.request(1);
            return null;
        }
    }

    @Test void sixTransportsOneGraphIndependentClientsAndPrivateHistory() throws Exception {
        var model = synthetic(Arrays.stream(Transport.values()).map(t -> endpoint(t.name(), 0, 15)).toList(), 0, 16);
        char[] password = UUID.randomUUID().toString().toCharArray();
        Path identity = temp.resolve("synthetic.p12");
        Certificates.generate(identity, "Synthetic", password);
        Map<String,String> ids;
        try (var live = LiveServer.start(service, ScenarioEngine.compile(model), true, identity.toString(), password);
             var client = HttpClient.newBuilder().sslContext(Certificates.client(identity, password))
                     .proxy(HttpClient.Builder.NO_PROXY).version(HttpClient.Version.HTTP_1_1)
                     .connectTimeout(Duration.ofSeconds(4)).build();
             var stream = socket(port(live, "TCP"));
             var udp = new DatagramSocket(new InetSocketAddress(LOCAL, 0))) {
            ids = live.listeners();
            assertEquals(6, ids.size());
            byte[] frames = {0, 3, 0, (byte)255, 1, 0, 1, 0};
            stream.getOutputStream().write(frames, 0, 1);
            await(() -> service.listener(ids.get("sTCP")).received() == 1);
            assertEquals(0, live.stats().received());
            stream.getOutputStream().write(frames, 1, frames.length - 1);
            assertArrayEquals(frames, stream.getInputStream().readNBytes(frames.length));
            udp.setSoTimeout(4000);
            udp.connect(new InetSocketAddress(LOCAL, port(live, "UDP")));
            udp.send(new DatagramPacket(BINARY, BINARY.length));
            var echo = new DatagramPacket(new byte[512], 512);
            udp.receive(echo);
            assertArrayEquals(BINARY, Arrays.copyOf(echo.getData(), echo.getLength()));
            for (String transport : List.of("HTTP", "HTTPS")) {
                String url = transport.toLowerCase(Locale.ROOT) + "://" + LOCAL + ":" + port(live, transport);
                var request = HttpRequest.newBuilder(URI.create(url + "/example?name=bo%20n"))
                        .POST(HttpRequest.BodyPublishers.ofString("jour")).header("X-Test", "test")
                        .header("Cookie", "synthetic-private").header("Content-Type", "text/plain").build();
                var response = client.send(request, HttpResponse.BodyHandlers.ofString());
                assertEquals(201, response.statusCode());
                assertEquals("text/plain", response.headers().firstValue("Content-Type").orElseThrow());
                assertEquals("bo n test jour", response.body());
                var unknown = HttpRequest.newBuilder(URI.create(url + "/unknown")).GET().build();
                assertEquals(404, client.send(unknown, HttpResponse.BodyHandlers.discarding()).statusCode());
            }
            for (String transport : List.of("WS", "WSS")) {
                var receiver = new Receiver();
                var uri = URI.create(transport.toLowerCase(Locale.ROOT) + "://" + LOCAL + ":" + port(live, transport) + "/ws");
                var ws = client.newWebSocketBuilder().buildAsync(uri, receiver).get(4, TimeUnit.SECONDS);
                try {
                    ws.sendText("de", false).join();
                    ws.sendText("ux", true).join();
                    assertEquals("deux", receiver.messages.poll(4, TimeUnit.SECONDS));
                    ws.sendBinary(ByteBuffer.wrap(BINARY), true).join();
                    assertArrayEquals(BINARY, (byte[]) receiver.messages.poll(4, TimeUnit.SECONDS));
                    ws.sendClose(1000, "").join();
                } finally { ws.abort(); }
            }
            await(() -> live.stats().sent() == 11);
            assertEquals(11, live.stats().received());
            assertEquals(2, live.stats().unknown());
            assertEquals(0, live.stats().rejected());
            assertFalse(live.history().toString().contains("synthetic-private"));
            assertFalse(service.events().toString().contains("synthetic-private"));
        } finally { Arrays.fill(password, '\0'); }
        assertTrue(service.listeners().isEmpty());
        for (String slot : ids.values()) assertEquals(1, service.history(slot).size());
        try (var reopen = new NetworkService(store, service.project())) {
            reopen.load();
            assertTrue(reopen.listeners().isEmpty());
        }
    }

    @Test void pathsRejectedBeforeDispatchAndPipelinedRepliesStayInOrder() throws Exception {
        var model = synthetic(List.of(endpoint("HTTP", 0, 5)), 40, 4);
        try (var live = LiveServer.start(service, ScenarioEngine.compile(model), false, "", null)) {
            for (String path : List.of("/%2e%2e/example", "/%252e/example", "/a%5cb", "/example?a=1&a=2")) {
                try (var stream = socket(port(live, "HTTP"))) {
                    stream.getOutputStream().write(("GET " + path + " HTTP/1.1\r\nHost: localhost\r\n\r\n").getBytes(UTF_8));
                    assertTrue(new String(stream.getInputStream().readAllBytes(), UTF_8).startsWith("HTTP/1.1 400"));
                }
            }
            try (var stream = socket(port(live, "HTTP"))) {
                String requests = "POST /example?name=abc HTTP/1.1\r\nHost: localhost\r\nX-Test: first\r\nContent-Length: 1\r\n\r\na"
                        + "GET /absent HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n";
                stream.getOutputStream().write(requests.getBytes(UTF_8));
                String replies = new String(stream.getInputStream().readAllBytes(), UTF_8);
                assertTrue(replies.startsWith("HTTP/1.1 201"), replies);
                assertTrue(replies.contains("abc first aHTTP/1.1 404"), replies);
            }
            assertEquals(2, live.history().stream().filter(e -> e.event().equals("HTTP")).count());
        }
    }

    @Test void streamingJsonKeepsExactlyTheSameBytesAcrossSegmentation() throws Exception {
        byte[] stream = "  {\"x\":[\"}\",2]} \r\n[]\t{}".getBytes(UTF_8);
        for (int step = 1; step <= stream.length; step++) {
            var memory = new Semaphore(1 << 20);
            var results = new ArrayList<String>();
            try (var frames = new LiveFrames(framing("JSON"), 65536, memory, () -> false)) {
                for (int i = 0; i < stream.length; i += step)
                    frames.accept(Arrays.copyOfRange(stream, i, Math.min(stream.length, i + step)),
                            bytes -> results.add(new String(bytes, UTF_8)));
                assertEquals(List.of("  {\"x\":[\"}\",2]}", " \r\n[]", "\t{}"), results);
                assertFalse(frames.partial());
            }
            assertEquals(1 << 20, memory.availablePermits());
        }
    }

    @Test void idleTruncationAndRejectedConnectionsStayLocal() throws Exception {
        var model = synthetic(List.of(endpoint("TCP", 0, 1)), 0, 1);
        try (var live = LiveServer.start(service, ScenarioEngine.compile(model), false, "", null);
             var stream = socket(port(live, "TCP"))) {
            stream.getOutputStream().write(new byte[]{0, 3, 0});
            await(() -> live.sessions().size() == 1);
            try (var excess = socket(port(live, "TCP"))) {
                assertEquals(-1, excess.getInputStream().read());
            }
            assertEquals(-1, stream.getInputStream().read());
            await(() -> live.sessions().isEmpty());
            assertEquals(1, live.stats().rejected());
            assertEquals(1, live.stats().incomplete());
            assertEquals(0, live.stats().sent());
            var events = live.history().stream().filter(e -> e.connection() != 0).map(LiveServer.Event::event).toList();
            assertEquals(List.of("CONNECT", "MESSAGE", "TIMEOUT", "DISCONNECT"), events);
            assertTrue(live.running());
        }
    }

    @Test void instancesAreIndependentAndFailedStartRollsBackOnlyItsOwnSlots() throws Exception {
        var model = synthetic(List.of(endpoint("TCP", 0, 10)), 0, 8);
        try (var live = LiveServer.start(service, ScenarioEngine.compile(model), true, "", null);
             var socket = socket(port(live, "TCP"))) {
            var slot = live.listeners().get("sTCP");
            assertThrows(IllegalStateException.class, () -> service.duplicate(slot));
            assertThrows(IllegalStateException.class, () -> service.restart(slot, false, null));
            var conflict = synthetic(List.of(endpoint("UDP", 0, 10), endpoint("TCP", port(live, "TCP"), 10)), 0, 8);
            var error = assertThrows(IllegalStateException.class, () ->
                    LiveServer.start(service, ScenarioEngine.compile(conflict), false, "", null));
            assertEquals("PORT_IN_USE", error.getMessage());
            assertEquals(1, service.listeners().size());
            var delayed = synthetic(List.of(endpoint("TCP", 0, 10)), 5000, 8);
            try (var second = LiveServer.start(service, ScenarioEngine.compile(delayed), false, "", null);
                 var busy = socket(port(second, "TCP"))) {
                busy.getOutputStream().write(new byte[]{0, 1, 1});
                await(() -> second.history().stream().anyMatch(e -> e.event().equals("MESSAGE")));
                assertTimeout(Duration.ofSeconds(4), second::close);
                assertEquals(0, second.stats().sent());
                assertTrue(second.sessions().isEmpty());
            }
            assertTrue(live.running());
            byte[] frame = {0, 1, 9};
            socket.getOutputStream().write(frame);
            assertArrayEquals(frame, socket.getInputStream().readNBytes(frame.length));
            service.stopAll();
            assertFalse(live.running());
            await(() -> live.sessions().isEmpty());
        }
    }

    @Test void delayedMessagesDoNotBlockAnotherSessionAndQueuedFramesAreAccountedFor() throws Exception {
        var model = synthetic(List.of(endpoint("TCP", 0, 10)), 500, 8);
        try (var live = LiveServer.start(service, ScenarioEngine.compile(model), false, "", null);
             var first = socket(port(live, "TCP"));
             var second = socket(port(live, "TCP"))) {
            long start = System.nanoTime();
            byte[] burst = {0, 1, 1, 0, 1, 2, 0, 1, 3};
            first.getOutputStream().write(burst);
            second.getOutputStream().write(new byte[]{0, 1, 9});
            await(() -> live.stats().received() == 2);
            assertArrayEquals(new byte[]{0, 1, 9}, second.getInputStream().readNBytes(3));
            assertTrue(System.nanoTime() - start >= TimeUnit.MILLISECONDS.toNanos(480));
            assertArrayEquals(burst, first.getInputStream().readNBytes(9));
            await(() -> live.stats().sent() == 4);
            first.getOutputStream().write(burst);
            await(() -> live.stats().received() == 5);
            live.close();
            assertEquals(2, live.stats().rejected());
            assertEquals(4, live.stats().sent());
        }
    }

    @Test void invalidPrefixNeverResynchronisesOrDiscardsRecordedBytes() throws Exception {
        var model = synthetic(List.of(endpoint("TCP", 0, 10)), 0, 8);
        byte[] bad = {(byte)255, (byte)255, 0, 1, 1};
        String session;
        try (var live = LiveServer.start(service, ScenarioEngine.compile(model), true, "", null);
             var stream = socket(port(live, "TCP"))) {
            session = service.listener(live.listeners().get("sTCP")).session();
            stream.getOutputStream().write(bad);
            assertEquals(-1, stream.getInputStream().read());
            await(() -> live.sessions().isEmpty());
            assertEquals(0, live.stats().received());
            assertEquals(0, live.stats().sent());
            assertEquals(1, live.stats().errors());
            assertTrue(live.history().stream().anyMatch(e -> e.error().equals("FRAMING")));
        }
        try (var db = store.connect(service.project()); var stmt = db.prepareStatement(
                "SELECT payload FROM network_events WHERE session_id=? AND kind='TCP_FRAGMENT' ORDER BY seq")) {
            stmt.setString(1, session);
            var bytes = new ByteArrayOutputStream();
            try (var rows = stmt.executeQuery()) { while (rows.next()) bytes.writeBytes(rows.getBytes(1)); }
            assertArrayEquals(bad, bytes.toByteArray());
        }
    }

    @Test void udpExpiryReleasesGlobalAdmissionAndDoesNotAffectListeningSocket() throws Exception {
        var model = synthetic(List.of(endpoint("TCP", 0, 10), endpoint("UDP", 0, 1)), 0, 1);
        try (var live = LiveServer.start(service, ScenarioEngine.compile(model), false, "", null);
             var udp = new DatagramSocket(new InetSocketAddress(LOCAL, 0))) {
            udp.setSoTimeout(4000);
            udp.connect(new InetSocketAddress(LOCAL, port(live, "UDP")));
            var packet = new DatagramPacket(BINARY, BINARY.length);
            udp.send(packet);
            udp.receive(new DatagramPacket(new byte[128], 128));
            try (var blocked = socket(port(live, "TCP"))) { assertEquals(-1, blocked.getInputStream().read()); }
            await(() -> live.sessions().isEmpty());
            assertEquals(1, live.stats().rejected());
            assertTrue(live.history().stream().anyMatch(e -> e.event().equals("TIMEOUT")));
            udp.send(packet);
            udp.receive(new DatagramPacket(new byte[128], 128));
            assertEquals(2, live.history().stream().filter(e -> e.event().equals("CONNECT")).count());
        }
    }
}
