package openthedoor.log;

import openthedoor.config.ServerConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

class SessionLoggerTest {
    @TempDir Path temp;

    @Test
    @ResourceLock(Resources.SYSTEM_OUT)
    void metadataOnlyDoesNotPrintOrPersistRawReads() throws IOException {
        Properties p = new Properties();
        p.setProperty("logDir", temp.toString());
        ByteArrayOutputStream console = new ByteArrayOutputStream();
        PrintStream original = System.out;
        try (PrintStream sink = new PrintStream(console, true, StandardCharsets.UTF_8);
             SessionLogger log = new SessionLogger(ServerConfig.from(p), "test")) {
            System.setOut(sink);
            log.logPacket(TrafficDirection.CLIENT_TO_LISTENER, "secret-peer", "local",
                    "secret-body".getBytes(StandardCharsets.UTF_8));
        } finally {
            System.setOut(original);
        }
        String text = console.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("TCP read"));
        assertFalse(text.contains("secret"));
        try (var files = Files.list(temp)) { assertEquals(0, files.count()); }
    }

    @Test
    void sessionsAreIsolatedAndCloseDrainsOutstandingWrites() throws IOException {
        Properties p = new Properties();
        p.setProperty("logDir", temp.toString());
        p.setProperty("savePackets", "true");
        ServerConfig config = ServerConfig.from(p);
        try (var first = new SessionLogger(config, "test"); var second = new SessionLogger(config, "test")) {
            first.logPacket(TrafficDirection.CLIENT_TO_LISTENER, "remote", "local", new byte[]{1, 2});
            second.logPacket(TrafficDirection.CLIENT_TO_LISTENER, "remote", "local", new byte[]{3});
        }
        try (var dirs = Files.list(temp)) {
            var sessions = dirs.toList();
            assertEquals(2, sessions.size());
            for (var session : sessions) {
                assertTrue(Files.exists(session.resolve("0001-client_to_listener.bin")));
                assertTrue(Files.exists(session.resolve("0001-client_to_listener.txt")));
                assertTrue(Files.readString(session.resolve("summary.md")).contains("TCP read"));
            }
        }
    }

    @Test
    void queueOverloadIsVisibleAndDoesNotBlockLaterReads() {
        try (var log = new SessionLogger(new ServerConfig(), "test")) {
            log.logPacket(TrafficDirection.CLIENT_TO_LISTENER, "remote", "local", new byte[32 * 1024 * 1024 + 1]);
            assertEquals(1, log.droppedEvents());
            log.logPacket(TrafficDirection.CLIENT_TO_LISTENER, "remote", "local", new byte[]{42});
            assertEquals(2, log.events());
            assertEquals(1, log.droppedEvents());
        }
    }
}
