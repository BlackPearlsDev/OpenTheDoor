package openthedoor.net;

import openthedoor.config.ServerConfig;
import openthedoor.net.http.HttpListenServer;
import openthedoor.net.proxy.TcpProxyServer;
import openthedoor.net.tcp.TcpListenServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.BindException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Properties;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class ListenersTest {
    @TempDir Path temp;

    private ServerConfig config(boolean record) {
        Properties p = new Properties();
        p.setProperty("logDir", temp.resolve("logs").toString());
        p.setProperty("mockDir", temp.toString());
        p.setProperty("savePackets", Boolean.toString(record));
        ServerConfig config = ServerConfig.from(p);
        config.setPort(0);
        return config;
    }

    private static Socket connect(int port) throws IOException {
        Socket socket = new Socket("127.0.0.1", port);
        socket.setSoTimeout(3000);
        return socket;
    }

    private static void waitFor(BooleanSupplier condition) throws InterruptedException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (!condition.getAsBoolean() && System.nanoTime() < end) Thread.sleep(5);
        assertTrue(condition.getAsBoolean());
    }

    @Test
    void countsTcpReadsAsBytesAcrossFragmentationAndStopsWithClientConnected() throws Exception {
        ServerConfig config = config(false);
        try (ListenerHandle handle = new TcpListenServer(config).bind();
             Socket socket = connect(handle.port())) {
            socket.getOutputStream().write("PI".getBytes(StandardCharsets.US_ASCII));
            waitFor(() -> handle.bytes() == 2);
            socket.getOutputStream().write("NG\nPONG\n".getBytes(StandardCharsets.US_ASCII));
            waitFor(() -> handle.bytes() == 10);
            assertTrue(handle.events() >= 2); // the second write may itself be fragmented
            handle.close();
            handle.awaitClose();
            assertEquals(-1, socket.getInputStream().read());
            assertEquals(0, handle.droppedEvents());
        }
        assertFalse(Files.exists(temp.resolve("logs")));
    }

    @Test
    void failedBindReleasesResourcesAndPortCanBeReused() throws Exception {
        ServerConfig config = config(false);
        try (ListenerHandle first = new TcpListenServer(config).bind()) {
            config.setPort(first.port());
            assertThrows(BindException.class, () -> new HttpListenServer(config).bind());
        }
        try (ListenerHandle second = new HttpListenServer(config).bind()) {
            assertEquals(config.getPort(), second.port());
        }
    }

    @Test
    void proxyRequiresAnIndependentTarget() {
        assertThrows(IllegalArgumentException.class, () -> new TcpProxyServer(config(false)).bind());
        Properties p = new Properties();
        p.setProperty("targetHost", "127.0.0.1");
        p.setProperty("targetPort", "8080");
        assertThrows(IllegalArgumentException.class, () -> new TcpProxyServer(ServerConfig.from(p)).bind());
        p.setProperty("host", "0.0.0.0");
        p.setProperty("targetHost", "localhost");
        assertThrows(IllegalArgumentException.class, () -> new TcpProxyServer(ServerConfig.from(p)).bind());
    }

    @Test
    void proxyPreservesBytesInBothDirections() throws Exception {
        try (ServerSocket backend = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
             var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            backend.setSoTimeout(3000);
            byte[] data = {0, 1, 2, (byte) 255};
            var echo = executor.submit(() -> {
                try (Socket client = backend.accept()) {
                    client.setSoTimeout(3000);
                    byte[] received = client.getInputStream().readNBytes(data.length);
                    client.getOutputStream().write(received);
                    return received;
                }
            });
            Properties p = new Properties();
            p.setProperty("targetHost", "127.0.0.1");
            p.setProperty("targetPort", String.valueOf(backend.getLocalPort()));
            ServerConfig config = ServerConfig.from(p);
            config.setPort(0);
            try (ListenerHandle proxy = new TcpProxyServer(config).bind();
                 Socket socket = connect(proxy.port())) {
                socket.getOutputStream().write(data);
                assertArrayEquals(data, socket.getInputStream().readNBytes(data.length));
                assertArrayEquals(data, echo.get(3, TimeUnit.SECONDS));
                waitFor(() -> proxy.bytes() == data.length * 2);
            }
        }
    }

    private byte[] request(int port, String firstLine, byte[] body) throws IOException {
        try (Socket client = connect(port)) {
            String request = firstLine + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n"
                    + "Authorization: Bearer private-key\r\nCookie: private-cookie\r\n"
                    + "Content-Length: " + body.length + "\r\n\r\n";
            client.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
            client.getOutputStream().write(body);
            return client.getInputStream().readAllBytes();
        }
    }

    private static byte[] body(byte[] bytes) {
        int split = new String(bytes, StandardCharsets.ISO_8859_1).indexOf("\r\n\r\n");
        assertTrue(split >= 0);
        return Arrays.copyOfRange(bytes, split + 4, bytes.length);
    }

    private byte[] dump(String suffix) throws IOException {
        try (var files = Files.walk(temp.resolve("logs"))) {
            Path path = files.filter(p -> p.toString().endsWith(suffix)).findFirst().orElseThrow();
            return Files.readAllBytes(path);
        }
    }

    @Test
    void recordsExactBinaryBodiesAndOmitsRequestCredentials() throws Exception {
        byte[] response = {(byte) 255, 0, (byte) 128, 10};
        byte[] payload = {(byte) 192, (byte) 128, 0};
        Files.write(temp.resolve("example.bin"), response);
        try (ListenerHandle handle = new HttpListenServer(config(true)).bind()) {
            byte[] raw = request(handle.port(), "POST /example.bin?token=private-query", payload);
            assertArrayEquals(response, body(raw));
            waitFor(() -> handle.events() == 2);
            assertEquals(response.length + payload.length, handle.bytes());
        }
        byte[] loggedRequest = dump("http_request.bin");
        assertFalse(new String(loggedRequest, StandardCharsets.ISO_8859_1).contains("private-"));
        assertArrayEquals(payload, body(loggedRequest));
        assertArrayEquals(response, body(dump("http_response.bin")));
    }

    @Test
    void rejectsUnsafeMockPathsAndDoesNotServeDefaultJsonForUnknownRoutes() throws Exception {
        Files.writeString(temp.resolve("default.json"), "default fallback");
        Files.writeString(temp.resolve("index.json"), "{}");
        try (ListenerHandle handle = new HttpListenServer(config(false)).bind()) {
            for (String target : new String[]{"/../default.json", "/%2E%2e/default.json", "/%5Cdefault.json",
                    "/C%3A/foo", "//host/default.json", "/%00", "/default.json.", "/nul.txt", "/%ZZ"}) {
                String result = new String(request(handle.port(), "GET " + target, new byte[0]), StandardCharsets.US_ASCII);
                assertTrue(result.startsWith("HTTP/1.1 400"), target + " returned " + result);
            }
            String missing = new String(request(handle.port(), "GET /missing", new byte[0]), StandardCharsets.US_ASCII);
            assertTrue(missing.startsWith("HTTP/1.1 404"));
            assertFalse(missing.contains("fallback"));
            assertArrayEquals("{}".getBytes(StandardCharsets.US_ASCII), body(request(handle.port(), "GET /", new byte[0])));
            assertEquals(0, body(request(handle.port(), "HEAD /", new byte[0])).length);
        }
    }
}
