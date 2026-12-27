package openthedoor.storage;

import java.net.*;
import java.nio.file.*;
import java.util.*;
import openthedoor.discovery.CaptureService;
import openthedoor.discovery.Wire.*;
import openthedoor.discovery.decode.ExampleFrames;
import openthedoor.discovery.pcap.PcapWriter;
import openthedoor.inspection.InvestigationPlanner;
import openthedoor.network.*;
import openthedoor.scan.Analysis;
import openthedoor.storage.ObservationStatus.Diagnosis;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class ObservationStatusTest {
    @TempDir Path temp;
    private ProjectStore store;
    private Project project;

    @BeforeEach void setup() {
        store = new ProjectStore(temp.resolve("workspace"));
        project = store.create("Test", "");
    }

    @AfterEach void close() {
        store.close();
    }

    @Test void noClientThenPortConflictAreDifferentFromRecordedTraffic() throws Exception {
        try (var network = new NetworkService(store, project)) {
            var config = ListenerConfig.local(Transport.TCP, 0);
            network.save(config);
            network.start(config.id(), false, new char[0]);
            var status = ObservationStatus.local(network, config.id());
            assertEquals(Diagnosis.WAITING, status.diagnosis());
            assertTrue(status.active());
            assertNull(status.last());
            assertNull(status.dropped());
            assertTrue(status.recent().isEmpty());
            assertEquals(0, status.flows() + status.packets() + status.saved() + status.destinations());
            var second = ListenerConfig.local(Transport.TCP, network.listener(config.id()).port());
            network.save(second);
            network.start(second.id(), false, new char[0]);
            var conflict = ObservationStatus.local(network, second.id());
            assertEquals(Diagnosis.FAILED, conflict.diagnosis());
            assertEquals("PORT_IN_USE", conflict.issue());
            assertFalse(conflict.active());
            assertTrue(ObservationStatus.local(network, config.id()).active());
            network.stop(config.id());
            assertEquals(Diagnosis.EMPTY, ObservationStatus.local(network, config.id()).diagnosis());
        }
    }

    @Test void metadataOnlyUdpDistinguishesIncomingFromEchoAndReopensExactSession() throws Exception {
        var config = ListenerConfig.local(Transport.UDP, 0);
        String generation;
        try (var network = new NetworkService(store, project)) {
            network.save(config);
            network.start(config.id(), false, new char[0]);
            var view = network.listener(config.id());
            generation = view.session();
            var bytes = new byte[]{-1, 0, 0, 0, 10};
            var host = InetAddress.getByName("127.0.0.1");
            try (var socket = new DatagramSocket(0, host)) {
                socket.setSoTimeout(5000);
                socket.send(new DatagramPacket(bytes, bytes.length, host, view.port()));
                var response = new DatagramPacket(new byte[5], 5);
                socket.receive(response);
                assertArrayEquals(bytes, response.getData());
            }
            network.stop(config.id());
            var status = ObservationStatus.local(network, config.id());
            assertFalse(status.active());
            assertEquals(Diagnosis.RECEIVING, status.diagnosis());
            assertEquals(1, status.flows());
            assertEquals(1, status.packets());
            assertEquals(5, status.bytes());
            assertEquals(2, status.saved());
            assertEquals(0, status.pending());
            assertEquals(1, status.recent().size());
            var event = status.recent().getFirst();
            assertEquals(event.time(), status.last());
            assertEquals("UDP", event.transport());
            assertEquals(1, event.seq());
            assertNull(network.payload(generation, event.seq(), 0, 5));
            network.start(config.id(), false, new char[0]);
            assertNotEquals(generation, ObservationStatus.local(network, config.id()).id());
        }
        try (var reopened = new NetworkService(store, project)) {
            reopened.load();
            var history = ObservationStatus.session(reopened, generation);
            assertEquals(generation, history.id());
            assertEquals(config.id(), history.listenerId());
            assertEquals(1, history.packets());
            assertEquals(5, history.bytes());
            assertFalse(reopened.active());
        }
    }

    @Test void referenceFileCanBeInspectedAndRerankedWithoutDemoBiasOrBodyCopies() throws Exception {
        var file = temp.resolve("unit.pcap");
        var frames = ExampleFrames.ethernet();
        try (var writer = new PcapWriter(Files.newOutputStream(file), false)) {
            var link = new Link(0, 0, 1, 65535, 6, 0, "", "");
            writer.link(link);
            for (int i = 0; i < frames.length; i++) {
                var data = frames[i];
                writer.packet(new Packet(link, 1700000000000000L + i * 1000L, data.length, -1, data));
            }
        }
        var fixture = Files.writeString(temp.resolve("config.properties"),
                "server=http://api.other.example:80\nserver=http://api.game.example:80");
        var data = new Research(store, project).analyze(fixture, Analysis.Options.DEFAULT, n -> {}).data();
        var absent = new InvestigationPlanner.Inventory("ABSENT", List.of(), false, null);
        try (var service = new CaptureService(store, project)) {
            var demo = service.demo();
            demo.await();
            assertEquals("DEMO", ObservationStatus.capture(service, demo).source());
            assertEquals(0, InvestigationPlanner.plan(data, service, absent).matches());
            var job = service.file(file, false);
            job.await();
            var snapshot = ObservationStatus.capture(service, job);
            assertEquals("FILE", snapshot.source());
            assertEquals("COMPLETE", snapshot.state());
            assertFalse(snapshot.active());
            assertEquals(10, snapshot.packets());
            assertEquals(10, snapshot.saved());
            assertEquals(2, snapshot.flows());
            assertEquals(2, snapshot.destinations());
            assertEquals(1700000000009L, snapshot.last());
            assertEquals(10, snapshot.recent().getFirst().seq());
            assertNull(snapshot.dropped());
            var event = snapshot.recent().stream().filter(e -> e.seq() == 6).findFirst().orElseThrow();
            assertEquals("198.51.100.42:80", event.destination());
            assertEquals("TCP", event.transport());
            assertEquals("HTTP", event.protocol());
            var inspector = new InspectionService(store, project);
            var entry = inspector.entry(new InspectionService.Source(true, snapshot.id()), event.seq());
            assertArrayEquals(frames[5], inspector.frameBytes(entry).content());
            assertFalse(service.data().summary(snapshot.id()).keepBytes());
            var hint = InvestigationPlanner.plan(data, service, absent);
            assertEquals("api.game.example", hint.target().host());
            assertEquals(1, hint.matches());
            try (var second = new CaptureService(store, project)) {
                assertThrows(IllegalArgumentException.class, () -> ObservationStatus.capture(second, job));
                assertEquals(snapshot, ObservationStatus.stored(second, snapshot.id()));
                assertFalse(second.active());
            }
        }
    }

    @Test void recentWindowHasNoRawContentOrFilePathAndKeepsMissingTimesUnknown() throws Exception {
        var file = temp.resolve("private-canary.pcapng");
        var frame = ExampleFrames.ethernet()[5];
        var link = new Link(0, 0, 1, 65535, 6, 0, "private-link", "private-description");
        try (var writer = new PcapWriter(Files.newOutputStream(file), true)) {
            for (int i = 0; i < 80; i++) writer.packet(new Packet(link, null, frame.length, -1, frame));
        }
        try (var service = new CaptureService(store, project)) {
            var job = service.file(file, false);
            job.await();
            var view = ObservationStatus.capture(service, job);
            assertEquals(80, view.saved());
            assertEquals(25, view.recent().size());
            assertEquals(80, view.recent().getFirst().seq());
            assertEquals(56, view.recent().getLast().seq());
            assertNull(view.last());
            assertNull(view.recent().getFirst().time());
            assertFalse(view.toString().contains("private-"));
            assertFalse(view.toString().contains("GET /"));
            assertEquals(view, ObservationStatus.stored(service, Long.parseLong(view.id())));
        }
    }

    @Test void providerThreadAloneIsNotAnActivatedInterface() {
        try (var service = new CaptureService(store, project)) {
            // Model the provider callbacks without opening any adapter or worker thread.
            var job = new CaptureJob(service.data(), "LIVE", null, "lab", "tcp and port 1234",
                    openthedoor.discovery.Discovery.Options.defaults(), "");
            job.state = "RUNNING";
            assertEquals("STARTING", ObservationStatus.capture(service, job).state());
            job.format = "NPCAP";
            assertEquals("RUNNING", ObservationStatus.capture(service, job).state());
            job.rejected = 1;
            assertEquals("INCOMPLETE", ObservationStatus.capture(service, job).issue());
            job.state = "ERROR";
            job.issue = "ACTIVATE";
            assertEquals(Diagnosis.FAILED, ObservationStatus.capture(service, job).diagnosis());
            assertEquals("ACTIVATE", ObservationStatus.capture(service, job).issue());
        }
    }

    @Test void novaSessionLabelIsVisibleWhileActiveAndSurvivesReuseAndReopening() throws Exception {
        var demo = ListenerConfig.novaDemo();
        assertTrue(demo.isNovaDemo());
        assertEquals(demo.name(), demo.description());
        assertFalse(demo.echo());
        assertEquals("127.0.0.1", demo.host());
        assertEquals(0, demo.port());
        var inspector = new InspectionService(store, project);
        var titles = new HashSet<String>();
        try (var network = new NetworkService(store, project)) {
            network.save(demo);
            for (int i = 0; i < 2; i++) {
                var config = InvestigationPlanner.reusable(network, ListenerConfig.novaDemo());
                assertEquals(demo, config);
                network.start(config.id(), false, new char[0]);
                var view = network.listener(config.id());
                assertEquals(State.RUNNING, view.state());
                try (var client = new Socket(config.host(), view.port())) {
                    client.getOutputStream().write(new byte[]{1, 2, 3});
                    for (int j = 0; j < 250 && network.listener(config.id()).stats().recordedBytes() < 3; j++)
                        Thread.sleep(20);
                }
                var listing = inspector.sources().stream()
                        .filter(s -> s.source().id().equals(view.session())).findFirst().orElseThrow();
                assertTrue(listing.count() > 0);
                assertEquals("OpenTheDoor · Nova DEMO " + view.session().substring(0, 8), listing.title());
                titles.add(listing.title());
                network.stop(config.id());
            }
        }
        try (var reopened = new NetworkService(store, project)) {
            reopened.load();
            assertFalse(reopened.active());
            assertTrue(reopened.listener(demo.id()).config().isNovaDemo());
            assertEquals(2, titles.size());
            for (var session : reopened.history(demo.id())) {
                assertTrue(titles.contains(session.name()));
                assertEquals("tcp-listen", session.mode());
                assertFalse(session.raw());
            }
            assertEquals(titles, new HashSet<>(inspector.sources().stream().map(InspectionService.Listing::title).toList()));
        }
    }

    @Test void aSimilarNameOrModifiedTemplateDoesNotLabelNormalSessions() {
        var demo = ListenerConfig.novaDemo();
        var sameName = ListenerConfig.local(Transport.TCP, 0).copy(demo.name());
        var modified = new ListenerConfig(UUID.randomUUID().toString(), demo.name(), demo.description(),
                Transport.TCP, "127.0.0.1", 0, 60, 1, 1048576, true, "/ws", List.of(), 404, "", "", "AUTO");
        try (var network = new NetworkService(store, project)) {
            for (var regular : List.of(sameName, modified, ListenerConfig.local(Transport.TCP, 0))) {
                assertFalse(regular.isNovaDemo());
                network.save(regular);
                network.start(regular.id(), false, new char[0]);
                String id = network.listener(regular.id()).session();
                network.stop(regular.id());
                assertEquals("tcp-listen " + id.substring(0, 8), network.history(regular.id()).getFirst().name());
            }
        }
    }
}
