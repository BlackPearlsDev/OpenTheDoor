package openthedoor.storage;

import java.io.IOException;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import openthedoor.discovery.CaptureService;
import openthedoor.discovery.Wire.*;
import openthedoor.discovery.decode.ExampleFrames;
import openthedoor.discovery.pcap.PcapWriter;
import openthedoor.lab.*;
import openthedoor.network.*;
import openthedoor.storage.AutoMessages.Row;
import openthedoor.storage.InspectionService.Source;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(25)
class AutoMessagesTest {
    @TempDir Path temp;
    private ProjectStore store;
    private Project project;
    private NetworkService network;
    private InspectionService inspector;
    private static final char[] NONE = {};

    @BeforeEach void setup() {
        store = new ProjectStore(temp.resolve("workspace"));
        project = store.create("Local example","");
        network = new NetworkService(store,project);
        network.load();
        inspector = new InspectionService(store,project);
    }

    @AfterEach void close() {
        network.close();
        store.close();
    }

    private ListenerView start(Transport type,boolean raw) {
        var config = ListenerConfig.local(type,0);
        network.save(config);
        network.start(config.id(),raw,NONE);
        return network.listener(config.id());
    }

    private AutoMessages projection(Source s) { return new AutoMessages(store,project,s); }

    private Source capture(boolean copy,byte[]... frames) throws Exception {
        Path input = Files.createTempFile(temp,"example",".pcap");
        try (var writer = new PcapWriter(Files.newOutputStream(input),false)) {
            var link = new Link(0,0,1,65535,6,0,"","");
            writer.link(link);
            long now = 1_700_000_000_000_000L;
            for (byte[] bytes : frames) writer.packet(new Packet(link,now++,bytes.length,-1,bytes));
        }
        try (var service = new CaptureService(store,project)) {
            var result = service.file(input,copy).await();
            assertEquals("COMPLETE",result.state());
            return new Source(true,result.id());
        }
    }

    @Test void streamDirectionsOutOfOrderRetransmissionGapsAndCompression() throws Exception {
        var src = inspector.demo();
        var rows = projection(src).refresh(false);
        assertEquals(8,rows.size(),rows.toString());
        assertEquals(List.of(5L,7L,8L,9L,15L,16L,17L,18L),rows.stream().map(Row::seq).toList());
        assertEquals("FORWARD",rows.getFirst().direction());
        assertEquals("REVERSE",rows.get(1).direction());
        assertTrue(rows.getFirst().format().contains("JSON"));
        assertTrue(rows.getFirst().content().contains("north"));
        assertEquals("BINARY",rows.get(4).category());
        assertTrue(rows.get(5).format().contains("GZIP") && rows.get(5).format().contains("JSON"));
        assertEquals(List.of("alpha","omega"),rows.subList(6,8).stream().map(Row::content).toList());
        assertTrue(rows.subList(6,8).stream().allMatch(row->row.note().equals("GAP")));
        assertEquals(18,inspector.page(src,0,0,100).size());
        try (var db=store.connect(project)) {
            assertEquals(0,Database.number(db,"SELECT count(*) FROM inspected_streams"));
            assertEquals(0,Database.number(db,"SELECT count(*) FROM packet_findings"));
        }
    }

    @Test void liveListenerInterleavingsAndOptInNeverMixSessions() throws Exception {
        var view = start(Transport.TCP,true);
        var src = new Source(false,view.session());
        var automatic = projection(src);
        String id = view.config().id();
        try (var sender = new LocalTestClient(network,id,NONE)) {
            for (String part : List.of("{\"leve","l\":4,\"password\":\"test-canary\"}","{\"level\":5}")) {
                var bytes=part.getBytes(UTF_8);
                assertArrayEquals(bytes,sender.send(bytes,false,"","").body());
            }
            for (int i=0;i<200 && network.listener(id).stats().recorded()<6;i++) Thread.sleep(10);
            assertTrue(network.active());
            var rows=automatic.refresh(false);
            assertEquals(4,rows.size(),rows.toString());
            assertEquals(2,rows.stream().filter(r->r.direction().equals("RECEIVED")).count());
            assertEquals(2,rows.stream().filter(r->r.direction().equals("SENT")).count());
            assertTrue(rows.stream().allMatch(r->r.format().equals("JSON") && !r.destination().isEmpty()));
            assertFalse(rows.toString().contains("test-canary"));
            var raw=automatic.refresh(true);
            assertTrue(raw.toString().contains("test-canary"));
            assertTrue(raw.stream().noneMatch(r->r.preview().contains("test-canary")));
        }
        network.restart(id,false,NONE);
        var other = new Source(false,network.listener(id).session());
        try (var sender = new LocalTestClient(network,id,NONE)) {
            sender.send("hidden".getBytes(UTF_8),false,"","");
        }
        network.stopAll();
        assertNotEquals(src,other);
        assertEquals(4,automatic.refresh(false).size());
        var masked = projection(other).refresh(true);
        assertEquals(2,masked.size());
        assertTrue(masked.stream().allMatch(r->r.note().equals("NO_BYTES") && r.content().isEmpty()));
        assertTrue(store.integrity(project));
    }

    @Test void onlyAValidatedExplicitRevisionCanExplainTheWholeBlock() throws Exception {
        var lab = new LabService(store,project);
        var profile = lab.installDemo();
        var samples = lab.db.samples(profile.id());
        var view = start(Transport.TCP,true);
        try (var client = new LocalTestClient(network,view.config().id(),NONE)) {
            client.send(samples.get(4).fixture(),true,"","");
        }
        network.stopAll();
        var source = new Source(false,view.session());
        var automatic = projection(source);
        String key = LabService.key(source);
        lab.db.bind(new Protocol.Binding("SESSION",key,profile.id(),profile.version()));
        assertTrue(automatic.refresh(true).stream().noneMatch(r->r.note().equals("PROFILE")));
        var runner = new LabWorkbench(lab);
        var result = runner.run(profile,1,samples,"test","limits",()->false,n->{}).report();
        assertEquals("VALIDATED_ON_CORPUS",result.decision());
        var decoded = automatic.refresh(true);
        assertEquals(4,decoded.size(),decoded.toString());
        assertTrue(decoded.stream().allMatch(r->r.note().equals("PROFILE")));
        assertTrue(decoded.toString().contains("Nova"));
        assertFalse(automatic.refresh(false).toString().contains("Nova"));
        lab.db.unbind("SESSION",key);
        assertTrue(automatic.refresh(true).stream().noneMatch(r->r.note().equals("PROFILE")));
    }

    @Test void bodylessHttpShowsOnlyKnownMethodOrStatusAndWebSocketKeepsOneBody() throws Exception {
        var http = start(Transport.HTTP,true);
        try (var client = new LocalTestClient(network,http.config().id(),NONE)) {
            client.send(new byte[0],false,"GET","/secret-canary?q=sensitive");
            client.send("{\"level\":8}".getBytes(UTF_8),false,"POST","/secret-canary");
        }
        var ws = start(Transport.WS,true);
        try (var client = new LocalTestClient(network,ws.config().id(),NONE)) {
            client.send("{\"level\":9}".getBytes(UTF_8),false,"","");
        }
        network.stopAll();
        var requests = projection(new Source(false,http.session())).refresh(true);
        assertTrue(requests.stream().anyMatch(r->r.preview().equals("GET") && r.size()==0),requests.toString());
        assertTrue(requests.stream().anyMatch(r->r.format().contains("JSON") && r.content().startsWith("POST")));
        assertFalse(requests.toString().contains("secret-canary"));
        var messages = projection(new Source(false,ws.session())).refresh(false);
        assertEquals(2,messages.stream().filter(r->r.format().equals("JSON")).count(),messages.toString());
    }

    @Test void boundedWindowAndEncryptedDataRemainSeparateFromRawEvidence() throws Exception {
        byte[][] packets = new byte[600][];
        Arrays.fill(packets,ExampleFrames.ethernet()[0]);
        var source = capture(true,packets);
        var rows = projection(source).refresh(false);
        assertEquals(512,rows.size());
        assertEquals(89,rows.getFirst().seq());
        assertEquals(600,rows.getLast().seq());
        assertEquals(600,inspector.page(source,0,0,1000).size());
        var encrypted = projection(capture(true,tcp(false,"\027\003\003\000\004DATA"))).refresh(true).getFirst();
        assertEquals("ENCRYPTED",encrypted.category());
        assertTrue(encrypted.content().isBlank());
    }

    @Test void dnsAndReferencedOriginalRequireReverification() throws Exception {
        var source = capture(false,ExampleFrames.ethernet());
        var automatic = projection(source);
        var rows = automatic.refresh(false);
        assertEquals(List.of("DNS","DNS","HTTP","HTTP"),rows.stream().map(Row::format).toList());
        try (var dir = Files.list(temp)) {
            Files.write(dir.filter(p->p.toString().endsWith(".pcap")).findFirst().orElseThrow(),new byte[]{0});
        }
        assertThrows(IOException.class,()->automatic.refresh(true));
    }

    private byte[] tcp(boolean reverse,String value) {
        var data=value.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        byte[] frame=Arrays.copyOf(ExampleFrames.ethernet()[reverse?6:5],54+data.length);
        ByteBuffer.wrap(frame).putShort(16,(short)(40+data.length));
        System.arraycopy(data,0,frame,54,data.length);
        return frame;
    }

    @Test void conflictsPreventDecodingAndNeverChangeTheSource() throws Exception {
        var first=tcp(false,"{\"ok\":1}");
        var source=capture(true,first,tcp(false,"{\"ok\":0}"));
        var result=projection(source).refresh(true);
        assertEquals(1,result.size());
        assertEquals("CONFLICT",result.getFirst().note());
        assertEquals("",result.getFirst().content());
        assertArrayEquals(first,inspector.frameBytes(inspector.entry(source,1)).content());
    }

    @Test void upgradeResponseRequiredToInterpretMaskedClientFrames() throws Exception {
        String upgrade="Connection: Upgrade\r\nUpgrade: websocket\r\n";
        String request="GET /ws HTTP/1.1\r\nHost: lab.example\r\n"+upgrade+
                "Sec-WebSocket-Version: 13\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n\r\n";
        String response="HTTP/1.1 101 Switching Protocols\r\n"+upgrade+
                "Sec-WebSocket-Accept: s3pPLMBiTxaQ9kYGzzhZRbK+xOo=\r\n\r\n";
        var first=tcp(false,request+"\201\202\001\002\003\004NI");
        var second=tcp(true,response+"\201\002OK");
        var rows=projection(capture(true,first,second)).refresh(false);
        assertEquals(2,rows.stream().filter(r->r.format().contains("WEBSOCKET") && r.content().equals("OK")).count(),
                rows.toString());
        assertTrue(projection(capture(true,first)).refresh(false).stream()
                .noneMatch(r->r.format().contains("WEBSOCKET")));
    }
}
