package openthedoor.capture;

import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import openthedoor.config.ServerConfig;
import openthedoor.log.SessionLogger;
import openthedoor.log.TrafficDirection;
import openthedoor.net.CaptureFlow;
import openthedoor.net.http.HttpListenServer;
import openthedoor.net.tcp.TcpListenHandler;
import openthedoor.net.tcp.TcpListenServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class CaptureTest {
    private static final TrafficDirection READ = TrafficDirection.CLIENT_TO_LISTENER;
    @TempDir Path temp;
    private Path file;

    @BeforeEach
    void init() throws Exception {
        file = temp.resolve("projet étude.db");
        try (var db = open(); var sql = db.createStatement()) {
            try (var mode = sql.executeQuery("PRAGMA journal_mode=WAL")) {
                assertTrue(mode.next());
                assertEquals("wal", mode.getString(1));
            }
            CaptureSchema.create(db);
        }
    }

    private Connection open() throws SQLException {
        var db = DriverManager.getConnection("jdbc:sqlite:" + file);
        try (var sql = db.createStatement()) { sql.execute("PRAGMA foreign_keys=ON"); }
        return db;
    }

    private ServerConfig config(boolean raw, long quota) {
        var props = new Properties();
        props.setProperty("savePackets", Boolean.toString(raw));
        props.setProperty("logDir", temp.resolve("legacy").toString());
        props.setProperty("mockDir", temp.resolve("mocks").toString());
        var config = ServerConfig.from(props);
        config.setCapture(new CaptureTarget(file, "project", quota));
        config.setPort(0);
        return config;
    }

    private static void waitFor(BooleanSupplier condition) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!condition.getAsBoolean() && System.nanoTime() < end) Thread.sleep(5);
        assertTrue(condition.getAsBoolean());
    }

    @Test
    void sequencesAndPayloadHashesSurviveCloseAndReopen() throws Exception {
        int count = 10_000;
        var expected = MessageDigest.getInstance("SHA-256");
        var actual = MessageDigest.getInstance("SHA-256");
        var logger = new SessionLogger(config(true, 64L << 20), "tcp-listen");
        try (logger) {
            var buffer = ByteBuffer.allocate(128);
            for (int i = 1; i <= count; i++) {
                buffer.putInt(0, i);
                expected.update(buffer.array());
                logger.logPacket(READ, "local", "local", buffer.array());
            }
        }
        assertEquals("", logger.stats().error());
        assertEquals(0, logger.stats().pending());
        assertEquals(count, logger.stats().recorded());
        assertEquals(count * 128L, logger.stats().recordedBytes());
        assertFalse(Files.exists(temp.resolve("legacy")));
        try (var db = open(); var sql = db.createStatement()) {
            try (var rs = sql.executeQuery("SELECT * FROM sessions")) {
                assertTrue(rs.next());
                assertEquals(logger.sessionId(), rs.getString("id"));
                assertEquals(count, rs.getInt("recorded"));
                assertEquals("COMPLETE", rs.getString("status"));
            }
            int seen = 0;
            try (var rs = sql.executeQuery("SELECT seq,payload FROM network_events ORDER BY seq")) {
                while (rs.next()) {
                    assertEquals(++seen, rs.getInt(1));
                    actual.update(rs.getBytes(2));
                }
            }
            assertEquals(count, seen);
            assertArrayEquals(expected.digest(), actual.digest());
            sql.executeUpdate("DELETE FROM sessions");
            try (var rows = sql.executeQuery("SELECT count(*) FROM network_events")) {
                assertEquals(0, rows.getLong(1));
            }
        }
    }

    @Test
    void metadataOnlyPersistsLifecycleWithoutRawBytes() throws Exception {
        var listener = new TcpListenServer(config(false, 0)).bind();
        try (listener; var socket = new Socket("127.0.0.1", listener.port())) {
            socket.getOutputStream().write(new byte[]{1, 2, 3});
            waitFor(() -> listener.stats().recordedBytes() == 3);
            assertEquals(1, listener.stats().activeConnections());
        }
        assertEquals(0, listener.stats().activeConnections());
        assertEquals(1, listener.stats().connections());
        try (var db = open(); var sql = db.createStatement();
             var rows = sql.executeQuery("""
                     SELECT e.payload, c.opened_at, c.closed_at FROM network_events e JOIN connections c
                     ON c.id=e.connection_id AND c.session_id=e.session_id""")) {
            assertTrue(rows.next());
            assertNull(rows.getBytes(1));
            assertTrue(rows.getLong(2) > 0);
            assertNotNull(rows.getObject(3));
        }
    }

    @Test
    void managedHttpStoresBodiesOnlyAndRetainsRequestResponseDirection() throws Exception {
        byte[] response = {(byte) 0xf0, 0, (byte) 0x81};
        byte[] request = {0, 1, (byte) 0xff, 2};
        Files.write(Files.createDirectory(temp.resolve("mocks")).resolve("data.bin"), response);
        try (var listener = new HttpListenServer(config(true, 0)).bind();
             var socket = new Socket("127.0.0.1", listener.port())) {
            socket.setSoTimeout(3000);
            socket.getOutputStream().write(("POST /data.bin?token=hidden HTTP/1.1\r\nHost: localhost\r\n"
                    + "Authorization: Bearer private-key\r\nConnection: close\r\nContent-Length: 4\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().write(request);
            socket.getInputStream().readAllBytes();
            waitFor(() -> listener.stats().recorded() == 2);
            assertEquals(7, listener.stats().recordedBytes());
        }
        try (var db = open(); var sql = db.createStatement(); var rows = sql.executeQuery(
                "SELECT direction,payload,connection_id FROM network_events ORDER BY seq")) {
            assertTrue(rows.next());
            assertEquals("HTTP_REQUEST", rows.getString(1));
            assertArrayEquals(request, rows.getBytes(2));
            assertEquals(1, rows.getInt(3));
            assertTrue(rows.next());
            assertEquals("HTTP_RESPONSE", rows.getString(1));
            assertArrayEquals(response, rows.getBytes(2));
            assertEquals(1, rows.getInt(3));
            assertFalse(rows.next());
        }
    }

    @Test
    void tcpReadPausesUnderWriteLockThenAutomaticallyResumes() throws Exception {
        var config = config(true, 0);
        var logger = new SessionLogger(config, "tcp-listen", 16, 4);
        try (logger; var db = open(); var sql = db.createStatement()) {
            sql.execute("BEGIN IMMEDIATE");
            var channel = new EmbeddedChannel(new CaptureFlow(logger), new TcpListenHandler(config, logger));
            try {
                channel.writeInbound(Unpooled.wrappedBuffer(new byte[]{1, 2, 3}));
                assertTrue(logger.saturated());
                assertFalse(channel.config().isAutoRead());
                sql.execute("ROLLBACK");
                waitFor(() -> logger.stats().recorded() == 1);
                channel.advanceTimeBy(20, TimeUnit.MILLISECONDS);
                channel.runScheduledPendingTasks();
                assertTrue(channel.config().isAutoRead());
                channel.writeInbound(Unpooled.wrappedBuffer(new byte[]{4}));
            } finally {
                channel.finishAndReleaseAll();
            }
        }
        assertEquals(0, logger.droppedEvents());
        assertEquals(2, logger.stats().recorded());
        assertEquals(1, logger.stats().pauses());
    }

    @Test
    void failedInsertRollsBackAndExplicitlyRejectsSubsequentReads() throws Exception {
        try (var db = open(); var sql = db.createStatement()) {
            sql.execute("""
                    CREATE TRIGGER disk_error BEFORE INSERT ON network_events
                    BEGIN SELECT RAISE(FAIL,'simulated write error'); END""");
        }
        var logger = new SessionLogger(config(true, 0), "test");
        try (logger) {
            logger.logPacket(READ, "", "", new byte[128]);
            waitFor(() -> !logger.stats().error().isEmpty());
            logger.logPacket(READ, "", "", new byte[128]);
        }
        assertEquals("STORAGE", logger.stats().error());
        assertEquals(1, logger.stats().incomplete());
        assertEquals(1, logger.stats().rejected());
        try (var db = open(); var sql = db.createStatement(); var rows = sql.executeQuery(
                "SELECT status,recorded,incomplete,rejected,(SELECT count(*) FROM network_events) FROM sessions")) {
            assertTrue(rows.next());
            assertEquals("ERROR", rows.getString(1));
            assertEquals(0, rows.getInt(2));
            assertEquals(1, rows.getInt(3));
            assertEquals(1, rows.getInt(4));
            assertEquals(0, rows.getInt(5));
        }
    }

    @Test
    void refusesToRecordIntoAReplacedOrArchivedProject() throws Exception {
        try (var db = open(); var sql = db.createStatement()) {
            sql.execute("CREATE TABLE projects(id TEXT, archived INTEGER, quota_bytes INTEGER)");
            sql.executeUpdate("INSERT INTO projects VALUES('other',0,0)");
            assertThrows(IllegalStateException.class, () -> new SessionLogger(config(true, 0), "test"));
            sql.executeUpdate("UPDATE projects SET id='project', archived=1");
            assertThrows(IllegalStateException.class, () -> new SessionLogger(config(true, 0), "test"));
            sql.executeUpdate("UPDATE projects SET archived=0, quota_bytes=100000");
            assertThrows(IllegalStateException.class, () -> new SessionLogger(config(true, 0), "test"));
            try (var rs = sql.executeQuery("SELECT count(*) FROM sessions")) {
                assertTrue(rs.next());
                assertEquals(0, rs.getInt(1));
            }
        }
    }

    @Test
    void quotaFailureKeepsEarlierSession() throws Exception {
        try (var first = new SessionLogger(config(true, 0), "test")) {
            first.logPacket(READ, "", "", new byte[16]);
        }
        var over = new SessionLogger(config(true, 1), "test");
        try (over) { over.logPacket(READ, "", "", new byte[128]); }
        assertEquals("QUOTA", over.stats().error());
        assertEquals(1, over.stats().incomplete());
        try (var db = open(); var sql = db.createStatement(); var rs = sql.executeQuery(
                "SELECT count(*),sum(size) FROM network_events")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
            assertEquals(16, rs.getInt(2));
        }
    }

    @Test
    void nonBlockingCapacityAndRecoveryAreExplicit() throws Exception {
        var logger = new SessionLogger(config(true, 0), "test", 1, 128);
        try (logger; var db = open(); var sql = db.createStatement()) {
            sql.execute("BEGIN IMMEDIATE");
            assertTrue(logger.tryLogPacket(0, READ, "", "", new byte[128]));
            assertTrue(logger.stats().saturated());
            assertFalse(logger.tryLogPacket(0, READ, "", "", new byte[128]));
            assertEquals(1, logger.stats().rejected());
            sql.execute("ROLLBACK");
            waitFor(() -> !logger.stats().saturated());
            assertTrue(logger.tryLogPacket(0, READ, "", "", new byte[128]));
        }
        assertEquals(2, logger.stats().recorded());
        assertEquals(1, logger.stats().rejected());
        assertEquals(0, logger.stats().pendingBytes());
        try (var db = open(); var sql = db.createStatement()) {
            sql.executeUpdate("UPDATE sessions SET status='ACTIVE',ended_at=NULL");
            CaptureSchema.recover(db);
            try (var rs = sql.executeQuery("SELECT status,recorded FROM sessions")) {
                assertTrue(rs.next());
                assertEquals("INTERRUPTED", rs.getString(1));
                assertEquals(2, rs.getInt(2));
            }
        }
    }
}
