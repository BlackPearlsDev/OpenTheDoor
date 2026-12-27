package openthedoor.inspection;

import java.io.ByteArrayInputStream;
import java.net.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import openthedoor.discovery.CaptureService;
import openthedoor.discovery.nativecap.Npcap.Device;
import openthedoor.inspection.InvestigationPlanner.*;
import openthedoor.network.*;
import openthedoor.scan.Analysis;
import openthedoor.storage.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class InvestigationPlannerTest {
    @TempDir Path temp;
    private ProjectStore store;
    private Project project;
    private CaptureService service;
    private static final Device NIC = new Device("test", "Lab", "", "ETHERNET", List.of(), false, false, "UP", true);
    private static final Inventory READY = new Inventory("READY", List.of(NIC), false, null);
    private static final Inventory ABSENT = new Inventory("ABSENT", List.of(), false, null);

    @BeforeEach void setup() {
        store = new ProjectStore(temp.resolve("workspace"));
        project = store.create("Test", "");
        service = new CaptureService(store, project);
    }

    @AfterEach void close() {
        service.close();
        store.close();
    }

    private Analysis analyze(Path file) throws Exception {
        return new Research(store, project).analyze(file, Analysis.Options.DEFAULT, n -> {}).data();
    }

    private Plan plan(String text, Inventory inventory) throws Exception {
        var data = analyze(Files.writeString(temp.resolve("client.txt"), text));
        return InvestigationPlanner.plan(data, service, inventory);
    }

    @Test void windowsFieldToExplicitListenerAndInspector() throws Exception {
        int port;
        try (var socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            port = socket.getLocalPort();
        }
        // Header and a string, without instructions or entry point.
        var image = ByteBuffer.allocate(1024).order(ByteOrder.LITTLE_ENDIAN);
        image.putShort((short) 0x5a4d).putInt(60, 128).putInt(128, 0x4550);
        image.putShort(132, (short) 0x14c).putShort(134, (short) 1);
        image.putShort(148, (short) 224).putShort(150, (short) 2).putShort(152, (short) 0x10b);
        image.putInt(244, 16).position(376).put(".data".getBytes(US_ASCII));
        image.putInt(384, 512).putInt(388, 0x2000).putInt(392, 512).putInt(396, 512);
        image.position(512).put(("server=tcp://127.0.0.1:" + port).getBytes(US_ASCII));
        var data = analyze(Files.write(temp.resolve("unit.exe"), image.array()));
        assertEquals("EXE", data.format());
        var plan = InvestigationPlanner.plan(data, service, ABSENT);
        assertEquals(Method.LOCAL, plan.method(), data.endpoints().toString());
        assertEquals(Reason.LOCAL, plan.reason());
        var config = plan.listener();
        assertEquals("127.0.0.1", config.host());
        assertEquals(port, config.port());
        assertFalse(config.echo());
        try (var network = new NetworkService(store, project)) {
            network.load();
            assertTrue(network.listeners().isEmpty());
            network.save(config);
            assertFalse(network.active());
            network.start(config.id(), true, new char[0]);
            assertEquals(State.RUNNING, network.listener(config.id()).state());
            var bytes = new byte[]{0, -1, 0, 6, 10, 4};
            try (var socket = new Socket("127.0.0.1", port)) {
                socket.getOutputStream().write(bytes);
                for (int i = 0; i < 250 && network.listener(config.id()).stats().recordedBytes() < bytes.length; i++)
                    Thread.sleep(20);
                var status = ObservationStatus.local(network, config.id());
                assertTrue(status.active());
                assertEquals(bytes.length, status.bytes());
                var source = new InspectionService.Source(false, status.id());
                var inspector = new InspectionService(store, project);
                var events = status.recent();
                var output = new java.io.ByteArrayOutputStream();
                for (var event : events.reversed()) {
                    var entry = inspector.entry(source, event.seq());
                    assertEquals(entry.flow(), event.flow());
                    assertEquals("127.0.0.1:" + port, event.destination());
                    output.write(inspector.read(entry, 0, 64));
                }
                assertArrayEquals(bytes, output.toByteArray());
            }
            network.stop(config.id());
            assertFalse(network.active());
        }
    }

    @Test void androidUsesOfflineImportEvenWithAvailableEmulatorsAndLocalAddress() throws Exception {
        var apk = temp.resolve("unit.apk");
        try (var zip = new ZipOutputStream(Files.newOutputStream(apk))) {
            zip.putNextEntry(new ZipEntry("AndroidManifest.xml"));
            zip.write("<manifest package=\"example.lab\"><application/></manifest>".getBytes(US_ASCII));
            zip.putNextEntry(new ZipEntry("assets/config.properties"));
            zip.write("server=tcp://127.0.0.1:12345".getBytes(US_ASCII));
        }
        var data = analyze(apk);
        var plan = InvestigationPlanner.plan(data, service, new Inventory("READY", List.of(NIC), true, 1));
        assertEquals(Method.ANDROID, plan.method());
        assertEquals(Reason.ANDROID, plan.reason());
        assertEquals(1, plan.inventory().emulators());
        assertThrows(IllegalStateException.class, plan::listener);
        assertThrows(IllegalStateException.class, () -> plan.start(service, NIC, true, false));
        assertFalse(service.active());
    }

    @Test void optionalAdbCountsAreBoundedAndRedactedWithoutContactingADaemon() throws Exception {
        String list = "private-serial\tdevice\nemulator-5554\tdevice\nemulator-5556\toffline\nanother\tunauthorized\n";
        String reply = "OKAY%04x%s".formatted(list.length(), list);
        var counts = InvestigationPlanner.deviceCounts(new ByteArrayInputStream(reply.getBytes(US_ASCII)));
        assertEquals(new AndroidDevices(2, 1), counts);
        assertFalse(counts.toString().contains("private-serial"));
        assertEquals(new AndroidDevices(0, 0), InvestigationPlanner.deviceCounts(
                new ByteArrayInputStream("OKAY0000".getBytes(US_ASCII))));
        for (String invalid : List.of("FAIL", "OKAY0001", "OKAYzzzz", "OKAYFFFF", "OKAY00"))
            assertNull(InvestigationPlanner.deviceCounts(new ByteArrayInputStream(invalid.getBytes(US_ASCII))));
    }

    @Test void explicitIpNeverLosesItsHostAndNeverStartsOnMissingConsent() throws Exception {
        var plan = plan("server=udp://192.0.2.10:5544", READY);
        assertEquals(Method.PASSIVE, plan.method());
        assertEquals(Reason.REMOTE, plan.reason());
        assertEquals("udp and host 192.0.2.10 and port 5544", plan.filter());
        assertThrows(IllegalStateException.class, () -> plan.start(service, NIC, false, true));
        assertThrows(IllegalStateException.class, () -> plan.start(service, null, true, false));
        assertThrows(IllegalStateException.class, plan::listener);
        assertNull(service.liveJob());
        assertEquals(Method.MANUAL, plan("server=tcp://0.0.0.0:443", READY).method());
        assertEquals(Method.MANUAL, plan("server=tcp://127.0.0.4:443", READY).method());
        assertEquals(Method.MANUAL, plan("server=tcp://[::1]:443", READY).method());
        assertEquals("tcp and host 2001:db8:0:0:0:0:0:1 and port 443",
                plan("server=tcp://[2001:db8::1]:443", READY).filter());
    }

    @Test void missingProviderOrOnlyLoopbackOffersImport() throws Exception {
        var url = "server=https://api.game.example:8443/path";
        var absent = plan(url, ABSENT);
        assertEquals(Method.IMPORT, absent.method());
        assertEquals(Reason.NO_PROVIDER, absent.reason());
        assertTrue(absent.target().encrypted());
        var loop = new Device("test", "local", "", "LOOPBACK", List.of(), true, false, "UP", true);
        var down = new Device("disabled", "", "", "WIFI", List.of(), false, false, "DOWN", true);
        var offline = plan(url, new Inventory("READY", List.of(loop, down), false, null));
        assertEquals(Reason.NO_INTERFACE, offline.reason());
        assertTrue(offline.inventory().devices().isEmpty());
        assertFalse(service.active());
    }

    @Test void weakEvidenceAndThirdPartyAreNotPromoted() throws Exception {
        assertEquals(Method.MANUAL, plan("Nothing to see", READY).method());
        assertEquals(Reason.UNKNOWN, plan("server=127.0.0.1:443", READY).reason());
        assertEquals(Reason.LOW_CONFIDENCE, plan("http://127.0.0.1:9000", READY).reason());
        assertEquals(Method.MANUAL, plan("server=http://localhost", READY).method());
        assertEquals(Method.MANUAL, plan("server=ws://localhost:9000/../private", READY).method());
        assertEquals(Reason.AUXILIARY, plan("https://analytics.example.test:443", READY).reason());
        var mixed = plan("https://analytics.example.test:443\nserver=https://api.game.example", READY);
        assertEquals("api.game.example", mixed.target().host());
        assertFalse(mixed.target().explicit());
        assertEquals("tcp and port 443", mixed.filter());
        assertTrue(mixed.candidates().stream().anyMatch(ObservationPlan.Candidate::secondary));
    }

    @Test void exactLocalTransportAndCertificateRequirement() throws Exception {
        for (var transport : Transport.values()) {
            var plan = plan("server=" + transport.name().toLowerCase(Locale.ROOT) + "://localhost:34123/room", ABSENT);
            var config = plan.listener();
            assertEquals(transport, config.transport());
            if (transport.websocket()) assertEquals("/room", config.route());
            if (transport.secure()) {
                try (var network = new NetworkService(store, project)) {
                    network.save(config);
                    network.start(config.id(), false, new char[0]);
                    assertEquals("CERTIFICATE", network.listener(config.id()).error());
                    assertEquals(ObservationStatus.Diagnosis.FAILED, ObservationStatus.local(network, config.id()).diagnosis());
                    assertFalse(network.active());
                }
            }
        }
    }

    @Test void reuseOnlyIdenticalIdleSettingsAndKeepSessionBoundaries() throws Exception {
        try (var network = new NetworkService(store, project)) {
            var config = ListenerConfig.local(Transport.TCP, 0);
            assertSame(config, InvestigationPlanner.reusable(network, config));
            network.save(config);
            network.start(config.id(), false, new char[0]);
            String session = network.listener(config.id()).session();
            var second = ListenerConfig.local(Transport.TCP, 0);
            assertSame(second, InvestigationPlanner.reusable(network, second));
            network.stop(config.id());
            var matching = InvestigationPlanner.reusable(network, second);
            assertEquals(config, matching);
            var different = new ListenerConfig(second.id(), second.name(), "", Transport.TCP, "127.0.0.1",
                    0, 60, 64, 1048576, false, "/ws", List.of(), 404, "", "", "AUTO");
            assertSame(different, InvestigationPlanner.reusable(network, different));
            network.start(matching.id(), false, new char[0]);
            assertNotEquals(session, network.listener(matching.id()).session());
            network.stop(matching.id());
            assertEquals(2, network.history(config.id()).size());
            assertEquals(1, network.listeners().size());
        }
    }
}
