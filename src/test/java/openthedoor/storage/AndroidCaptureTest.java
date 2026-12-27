package openthedoor.storage;

import java.io.*;
import java.net.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import java.util.zip.ZipFile;
import openthedoor.capture.ProjectWrite;
import openthedoor.discovery.CaptureService;
import openthedoor.discovery.Discovery.*;
import openthedoor.discovery.Wire.*;
import openthedoor.discovery.decode.ExampleFrames;
import openthedoor.discovery.pcap.PcapWriter;
import openthedoor.scan.Analysis;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Generated frames only. The sender and receiver share an owned loopback connection. */
@Timeout(25)
class AndroidCaptureTest {
    private static final String DEVICE = "b9".repeat(32), GAME = "org.example.privateCanary";
    private static final long TICKS = 1_700_000_000_123_456L;
    private static final Options METADATA = Options.defaults();
    private static final Options RAW = new Options(true, false, 65535, 20, 1 << 20, 65536);
    @TempDir Path temp;
    private ProjectStore store;
    private Project project;
    private CaptureService service;

    @BeforeEach void setup() {
        store = new ProjectStore(temp.resolve("workspace"));
        project = store.create("Local", "");
        service = new CaptureService(store, project);
    }

    @AfterEach void close() {
        service.close();
        store.close();
    }

    private static void waitFor(BooleanSupplier done) throws InterruptedException {
        long start = System.nanoTime();
        while (!done.getAsBoolean()) {
            if (System.nanoTime() - start > TimeUnit.SECONDS.toNanos(8)) fail("No progress");
            Thread.sleep(5);
        }
    }

    private static byte[] ip(byte[] ethernet) {
        int length = Short.toUnsignedInt(ByteBuffer.wrap(ethernet).getShort(16));
        return Arrays.copyOfRange(ethernet, 14, 14 + length);
    }

    private static byte[] pcap(int packets, boolean rawIp) throws IOException {
        var link = new Link(0, 0, rawIp ? 101 : 1, 65535, 6, 0, "", "");
        var output = new ByteArrayOutputStream();
        var frames = ExampleFrames.ethernet();
        try (var writer = new PcapWriter(output, false)) {
            writer.link(link);
            for (int i = 0; i < packets; i++) {
                var bytes = frames[i % frames.length];
                if (rawIp) bytes = ip(bytes);
                writer.packet(new Packet(link, TICKS + i, bytes.length, -1, bytes));
            }
        }
        return output.toByteArray();
    }

    @Test void partialRecordEvenInTheFirstWordIsDistinctFromCleanBoundary()throws Exception{
        var complete=pcap(1,false);
        for(int size:new int[]{1,23,24,25,27,complete.length-1,complete.length}){
            var result=service.android(DEVICE,GAME,RAW,()->new ByteArrayInputStream(complete,0,size)).await();
            var counts=service.data().diagnostics(result.id(),null);
            assertEquals(size==24 || size==complete.length?0:1,counts.count("CUT"),"size="+size);
            assertEquals(size==complete.length?1:0,counts.count("stored"));
            assertEquals(0,counts.count("READER_INVALID"));
        }
    }

    @Test void fragmentedTcpStreamIsInspectableBeforeStopAndRestartsWithoutBodyConsent() throws Exception {
        var fixture = Files.writeString(temp.resolve("settings.json"), "{\"url\":\"http://api.game.example:80/v1\"}");
        new Research(store, project).analyze(fixture, Analysis.Options.DEFAULT, n -> {});
        var owner = new InspectionService(store, project);
        var content = pcap(10, true);
        for (var options : List.of(RAW, METADATA)) {
            var loopback = InetAddress.getLoopbackAddress();
            try (var server = new ServerSocket(0, 1, loopback);
                 var sender = new Socket(loopback, server.getLocalPort());
                 var receiver = server.accept()) {
                var job = service.android(DEVICE, GAME, options, receiver::getInputStream);
                var out = sender.getOutputStream();
                out.write(content, 0, 23);
                waitFor(job::registered);
                assertEquals("STARTING", job.progress().state());
                out.write(content[23]);
                waitFor(() -> job.progress().state().equals("RUNNING"));
                assertThrows(IllegalStateException.class, () -> service.android(DEVICE, GAME, RAW, receiver::getInputStream));
                assertEquals(0, job.progress().delivered());
                for (int i = 24; i < content.length; i += 13) out.write(content, i, Math.min(13, content.length - i));
                waitFor(() -> job.progress().stored() == 10);
                var dashboard = ObservationStatus.capture(service, job);
                assertTrue(dashboard.active());
                assertEquals(10, dashboard.packets());
                assertEquals(10, dashboard.recent().size());
                assertEquals(2, dashboard.flows());
                assertEquals(TICKS / 1000, dashboard.last());
                var source = new InspectionService.Source(true, dashboard.id());
                var entry = owner.entry(source, 6);
                assertEquals(options.keepBytes(), entry.available());
                if (options.keepBytes()) assertArrayEquals(ip(ExampleFrames.ethernet()[5]), owner.frameBytes(entry).content());
                else assertThrows(IOException.class, () -> owner.frameBytes(entry));
                job.stop();
                var end = job.await();
                assertEquals("COMPLETE", end.state(), end.toString());
                assertTrue(receiver.isClosed());
                assertEquals(0, end.rejected() + end.incomplete() + end.pending());
                assertNull(end.dropped());
                assertNull(end.observed());
                var saved = service.data().summary(end.id());
                assertEquals(DEVICE, saved.name());
                assertEquals(GAME, saved.filter());
                assertEquals("ANDROID", saved.progress().source());
                assertEquals("PCAP", saved.format());
                assertEquals(options.keepBytes(), saved.rawAvailable());
                assertFalse(saved.resumable());
                assertFalse(service.data().page(end.id(), View.CORRELATIONS, Filter.all(), 0, 5).isEmpty());
                assertFalse(ObservationStatus.contacts(service).isEmpty());
                try (var db = store.connect(project)) {
                    assertEquals(TICKS, Database.number(db, "SELECT ticks FROM capture_packets WHERE capture=? AND seq=1", end.id()));
                    assertEquals(-1, Database.number(db, "SELECT max(position) FROM capture_packets WHERE capture=?", end.id()));
                    assertEquals(options.keepBytes() ? 10 : 0,
                            Database.number(db, "SELECT count(body) FROM capture_packets WHERE capture=?", end.id()));
                }
            }
        }
        assertEquals(2, service.data().history().size());
        var other = store.create("Other", "");
        assertTrue(new DiscoveryStore(store, other).history().isEmpty());
        var archive = temp.resolve("private-check.zip");
        ShareArchive.codexV8(store, project, archive);
        try (var zip = new ZipFile(archive.toFile())) {
            for (var entry : Collections.list(zip.entries())) {
                var text = new String(zip.getInputStream(entry).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                for (var hidden : List.of(GAME, DEVICE, "api.game.example", "GET / HTTP"))
                    assertFalse(text.contains(hidden), entry.getName());
                if (entry.getName().equals("CAPTURE_SUMMARY.json")) assertTrue(text.contains("ANDROID"));
            }
        }
        assertTrue(store.integrity(project));
    }

    @Test void interruptionPreservesOnlyCompleteRecordsAndAllowsAnotherAttempt() throws Exception {
        var content = pcap(2, false);
        for (int length : new int[]{0, 23, 24, content.length - 1, content.length}) {
            var p = service.android(DEVICE, GAME, RAW, () -> new ByteArrayInputStream(content, 0, length)).await();
            assertEquals("ANDROID_DISCONNECTED", p.issue());
            assertEquals(length <= 24 ? "ERROR" : "PARTIAL", p.state());
            assertEquals(ObservationStatus.Diagnosis.FAILED, ObservationStatus.stored(service, p.id()).diagnosis());
            assertEquals(length <= 24 ? 0 : length == content.length ? 2 : 1, p.stored());
            assertEquals(p.stored(), p.delivered());
            assertNull(p.dropped());
        }
    }

    @Test void malformedHeadersAndUnsafeLengthsFailClosed() throws Exception {
        for (var change : Map.of(0, 123, 4, 3, 16, -1, 20, 99, 28, 1_000_000, 32, 0, 36, 1).entrySet()) {
            var bytes = pcap(1, true);
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(change.getKey(), change.getValue());
            var p = service.android(DEVICE, GAME, RAW, () -> new ByteArrayInputStream(bytes)).await();
            assertEquals("ERROR", p.state());
            assertEquals("ANDROID_FORMAT", p.issue());
            assertEquals(0, p.delivered());
        }
        assertThrows(IllegalArgumentException.class, () -> service.android("emulator-5554", GAME, RAW, InputStream::nullInputStream));
        assertThrows(IllegalArgumentException.class, () -> service.android(DEVICE, "org.bad,org.other", RAW, InputStream::nullInputStream));
        var p = service.android(DEVICE, GAME, RAW, () -> { throw new IOException("Private path"); }).await();
        assertEquals("ANDROID_DISCONNECTED", p.issue());
        var denied = service.android(DEVICE, GAME, RAW, () -> { throw new IOException("ANDROID_DENIED"); }).await();
        assertEquals("ANDROID_DENIED", denied.issue());
    }

    @Test void quietReceiverCanStopOrExpireEvenBeforeItsFirstHeader() throws Exception {
        for (boolean manual : new boolean[]{true, false}) {
            var ready = new CountDownLatch(1);
            var options = new Options(false, false, 65535, manual ? 20 : 1, 65536, 65536);
            var loopback = InetAddress.getLoopbackAddress();
            try (var server = new ServerSocket(0, 1, loopback);
                 var sender = new Socket(loopback, server.getLocalPort());
                 var receiver = server.accept()) {
                var job = service.android(DEVICE, GAME, options, () -> {
                    ready.countDown();
                    return receiver.getInputStream();
                });
                assertTrue(ready.await(5, TimeUnit.SECONDS));
                if (manual) job.stop();
                waitFor(() -> !job.progress().active());
                assertEquals(manual ? "COMPLETE" : "LIMIT", job.await().state());
                assertEquals(manual ? "" : "DURATION", job.await().issue());
                assertEquals(0, job.await().stored());
                assertTrue(receiver.isClosed());
            }
        }
        var pending = new CountDownLatch(1);
        var job = service.android(DEVICE, GAME, RAW, () -> {
            pending.countDown();
            Thread.sleep(15000);
            return InputStream.nullInputStream();
        });
        assertTrue(pending.await(5, TimeUnit.SECONDS));
        job.stop();
        waitFor(() -> !job.progress().active());
        assertEquals("COMPLETE", job.await().state());
    }

    @Test void pressureAndVolumeLimitsAccountForEveryDeliveredRecord() throws Exception {
        var bytes = pcap(10000, true);
        var ready = new CountDownLatch(1);
        var start = new CountDownLatch(1);
        var job = service.android(DEVICE, GAME, RAW, () -> {
            ready.countDown();
            if (!start.await(5, TimeUnit.SECONDS)) throw new IOException("TIMEOUT");
            return new ByteArrayInputStream(bytes);
        });
        assertTrue(ready.await(5, TimeUnit.SECONDS));
        try (var permit = ProjectWrite.acquire(project.database())) {
            start.countDown();
            waitFor(() -> job.progress().delivered() == 10000);
            assertTrue(job.progress().queue() <= 4096);
        }
        var p = job.await();
        assertTrue(p.pressure() > 0);
        assertEquals(p.pressure(), p.rejected());
        assertEquals(p.delivered(), p.stored() + p.rejected());
        assertEquals(0, p.incomplete());
        var small = new Options(false, false, 65535, 10, 65536, 65536);
        var limited = service.android(DEVICE, GAME, small, () -> new ByteArrayInputStream(bytes)).await();
        assertEquals("LIMIT", limited.state());
        assertEquals("VOLUME", limited.issue());
        assertTrue(limited.bytes() <= small.maxBytes());
        assertEquals(limited.delivered(), limited.stored() + limited.rejected());
        assertEquals(limited.accepted(), limited.stored());
    }
}
