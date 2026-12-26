package openthedoor.network;

import com.google.gson.JsonParser;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.ZipFile;
import openthedoor.cli.Commands;
import openthedoor.storage.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class NetworkServiceTest {
    @TempDir Path temp;
    ProjectStore store;
    Project project;
    NetworkService service;
    static final char[] NONE={};
    static final String SECRET="private-value-7351";
    @BeforeEach void setup(){
        store=new ProjectStore(temp.resolve("workspace"));
        project=store.create(SECRET,"");
        service=new NetworkService(store,project);
        service.load();
    }
    @AfterEach void teardown(){service.close();store.close();}
    private ListenerView start(ListenerConfig c,boolean raw){
        service.save(c);
        service.start(c.id(),raw,NONE);
        var view=service.listener(c.id());
        assertEquals(State.RUNNING,view.state(),view.error());
        return view;
    }
    @Test void demoPersistsLinksAndNeverRestartsOnReopen()throws Exception{
        String id=service.demo();
        assertThrows(IllegalStateException.class,()->service.delete(id));
        assertThrows(IllegalStateException.class,()->service.save(service.listener(id).config()));
        var copy=service.duplicate(id);
        assertNotEquals(id,copy.id());
        String session=service.listener(id).session();
        service.stopAll();
        assertFalse(service.active());
        var events=service.events(session,0,0);
        assertEquals(2,events.size());
        var incoming=events.getFirst();
        assertEquals("JSON",incoming.format());
        assertFalse(incoming.alternatives().isEmpty());
        assertFalse(incoming.sent());
        assertTrue(events.getLast().sent());
        assertEquals(1,service.events(session,incoming.connection(),incoming.seq()).size());
        var book=new Inquiries(store,project);
        long inquiry=book.save(0,SECRET,"","POSSIBLE",true);
        service.link(inquiry,session,incoming.seq());
        service.link(inquiry,session,incoming.seq());
        assertEquals(1,service.links(inquiry).size());
        assertThrows(RuntimeException.class,()->service.link(inquiry,session,99));
        assertEquals("POSSIBLE",book.list().getFirst().status());
        service.close();
        service=new NetworkService(store,project);
        service.load();
        assertEquals(2,service.listeners().size());
        assertTrue(service.listeners().stream().allMatch(v->v.state()==State.STOPPED));
        service.delete(id);
        assertEquals("COMPLETE",service.history(id).getFirst().status());
        assertEquals(2,service.events(session,0,0).size());
        assertTrue(store.integrity(project));
    }

    @Test void separatePortSpacesAndConcurrentStops()throws Exception{
        var tcp=start(ListenerConfig.local(Transport.TCP,0),true);
        var udp=start(ListenerConfig.local(Transport.UDP,tcp.port()),true);
        var conflict=ListenerConfig.local(Transport.HTTP,tcp.port());
        service.save(conflict);
        assertTrue(service.diagnose(conflict.id(),NONE).stream().anyMatch(c->c.detail().equals("PORT_IN_USE")));
        service.start(conflict.id(),true,NONE);
        assertEquals(State.FAILED,service.listener(conflict.id()).state());
        assertEquals("PORT_IN_USE",service.listener(conflict.id()).error());
        assertEquals(State.RUNNING,service.listener(tcp.config().id()).state());
        byte[] binary=new byte[60000];new Random(44).nextBytes(binary);
        try(var client=new LocalTestClient(service,udp.config().id(),NONE)){
            assertArrayEquals(binary,client.send(binary,true,"","").body());
            assertThrows(IllegalArgumentException.class,()->client.send(new byte[65508],true,"",""));
        }
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()){
            var a=pool.submit(service::stopAll);
            var b=pool.submit(()->service.stop(tcp.config().id()));
            a.get(40,TimeUnit.SECONDS);b.get(40,TimeUnit.SECONDS);
        }
        var events=service.events(udp.session(),0,0);
        assertEquals(2,events.size());
        for(var e:events){
            assertEquals("UDP_DATAGRAM",e.kind());
            var out=new ByteArrayOutputStream();
            for(int i=0;i<binary.length;i+=4096)out.write(service.payload(udp.session(),e.seq(),i,4096));
            assertArrayEquals(binary,out.toByteArray());
        }
        assertThrows(IllegalArgumentException.class,()->service.payload(udp.session(),1,0,65537));
        assertEquals(2,service.history(udp.config().id()).getFirst().recorded());
        assertTrue(store.integrity(project));
    }

    @Test void metadataOnlyAndStaleClient()throws Exception{
        var view=start(ListenerConfig.local(Transport.TCP,0),false);
        var id=view.config().id();
        var bytes=SECRET.getBytes(UTF_8);
        try(var client=new LocalTestClient(service,id,NONE)){
            assertArrayEquals(bytes,client.send(bytes,false,"","").body());
            service.restart(id,false,NONE);
            assertThrows(IOException.class,()->client.send(bytes,false,"",""));
        }
        assertTrue(service.events().stream().filter(e->e.seq()>0).allMatch(e->e.preview()==null));
        assertNull(service.payload(view.session(),1,0,1024));
        assertEquals(2,service.events(view.session(),0,0).size());
        service.stopAll();
        assertEquals(2,service.history(id).size());
        assertTrue(store.integrity(project));
    }

    @Test void v4RedactsNetworkAndLinksByAlias()throws Exception{
        var c=ListenerConfig.local(Transport.HTTP,0);
        var rule=new MockRoute("POST","/"+SECRET,201,"text/plain",Map.of("X-Test",SECRET),SECRET.getBytes(UTF_8));
        var v=start(new ListenerConfig(c.id(),SECRET,SECRET,c.transport(),c.host(),0,25,4,8192,false,
                c.route(),List.of(rule),404,"",SECRET+".p12","AUTO"),true);
        var checks=service.diagnose(c.id(),NONE);
        assertTrue(checks.stream().anyMatch(check->check.status().equals("WARNING") && check.detail().equals("HTTP 404")));
        try(var client=new LocalTestClient(service,c.id(),NONE)){
            assertThrows(IllegalArgumentException.class,()->client.send(new byte[0],false,"GET","//invalid"));
            var response=client.send(("{\"data\":\""+SECRET+"\"}").getBytes(UTF_8),false,"POST","/"+SECRET+"?token="+SECRET,true);
            assertEquals(201,response.status());
            assertArrayEquals(rule.body(),response.body());
        }
        service.stopAll();
        var rows=service.events(v.session(),0,0);
        assertTrue(rows.stream().noneMatch(r->r.metadata().contains(SECRET)));
        assertEquals(4,rows.size());
        long inquiry=new Inquiries(store,project).save(0,SECRET,SECRET,"POSSIBLE",false);
        service.link(inquiry,v.session(),rows.get(2).seq());
        var file=temp.resolve("share.zip");
        ShareArchive.codexV4(store,project,file);
        try(var zip=new ZipFile(file.toFile())){
            var all=new HashMap<String,String>();
            for(var item:Collections.list(zip.entries())){
                String body=new String(zip.getInputStream(item).readAllBytes(),UTF_8);
                if(item.getName().endsWith(".json"))JsonParser.parseString(body);
                all.put(item.getName(),body);
                for(String forbidden:List.of(SECRET,project.id(),v.session(),c.id(),"127.0.0.1","PRIVATE KEY"))
                    assertFalse(body.contains(forbidden),item.getName());
            }
            assertEquals(29,all.size());
            assertTrue(all.get("MANIFEST.json").contains("openthedoor.codex/4"));
            assertTrue(all.get("NETWORK_CONFIGURATION.json").contains("LOOPBACK"));
            assertTrue(all.get("LISTENER_INVENTORY.json").contains("session-1"));
            assertTrue(all.get("CONNECTION_SUMMARY.json").contains("peer-1"));
            assertTrue(all.get("NETWORK_EVENTS_SUMMARY.json").contains("HTTP_RESPONSE"));
            assertTrue(all.get("PROTOCOL_OBSERVATIONS.json").contains("hypothesis-1"));
            assertTrue(all.get("NETWORK_DIAGNOSTICS.md").contains("HTTP 404"));
            assertTrue(all.get("TLS_DIAGNOSTICS.md").contains("TLS"));
            var integrity=JsonParser.parseString(all.get("CAPTURE_INTEGRITY.json")).getAsJsonObject();
            assertEquals("PASS",integrity.get("sqlite").getAsString());
            assertEquals(4,integrity.get("detail_rows").getAsInt());
            assertEquals(0,integrity.get("payload_mismatches").getAsInt());
        }
    }

    @Test void secureDoctorAndIndependentTransportSelection()throws Exception{
        var cert=temp.resolve("local.p12");
        var password=UUID.randomUUID().toString().toCharArray();
        Certificates.generate(cert,"Local",password);
        for(var transport:List.of(Transport.HTTPS,Transport.WSS)){
            var c=ListenerConfig.local(transport,0);
            service.save(new ListenerConfig(c.id(),c.name(),"",transport,c.host(),0,15,4,8192,true,
                    c.route(),List.of(),404,"",cert.toString(),"AUTO"));
            service.start(c.id(),false,password);
            assertEquals(State.RUNNING,service.listener(c.id()).state());
            var checks=service.diagnose(c.id(),password);
            assertTrue(checks.stream().anyMatch(item->item.detail().equals("TLS_OK")),checks.toString());
            assertTrue(checks.stream().anyMatch(item->item.detail().equals(transport==Transport.HTTPS?"HTTP 404":"UPGRADE")));
            assertTrue(service.peers().stream().anyMatch(p->p.listener().equals(c.id())&&!p.cipher().isBlank()));
            service.stop(c.id());
        }
        Arrays.fill(password,'\0');
        assertTrue(store.integrity(project));
    }

    @Test void legacyHttpBodyRemainsReadableAndKeepsDirection(){
        var props=new Properties();
        props.setProperty("savePackets","true");
        var config=openthedoor.config.ServerConfig.from(props);
        config.setCapture(new openthedoor.capture.CaptureTarget(project.database(),project.id(),project.quotaBytes()));
        String id;
        byte[] binary={0,42,-1};
        try(var log=new openthedoor.log.SessionLogger(config,"http-listen")){
            id=log.sessionId();
            long peer=log.openConnection();
            log.logHttp(peer,openthedoor.log.TrafficDirection.HTTP_RESPONSE,null,null,binary,binary.length,"legacy");
            log.closeConnection(peer);
        }
        var e=service.events(id,0,0).getFirst();
        assertTrue(e.sent());
        assertEquals(Transport.HTTP,e.transport());
        assertEquals("UNKNOWN",e.format());
        assertArrayEquals(binary,service.payload(id,e.seq(),0,64));
        assertTrue(store.integrity(project));
    }

    @Test void missingPrivateDetailsAreDetectedBeforeSharing()throws Exception{
        service.demo();
        service.stopAll();
        assertTrue(store.integrity(project));
        try(var db=store.connect(project);var statement=db.createStatement()){
            assertTrue(statement.executeUpdate("DELETE FROM event_details")>0);
        }
        assertFalse(store.integrity(project));
    }

    @Test void sharedBudgetRejectsOvercommitAndRecoversAfterWrite(){
        var channel=new io.netty.channel.embedded.EmbeddedChannel();
        var pending=channel.newPromise();
        try{
            assertTrue(AssemblyBudget.trackWrite((int)AssemblyBudget.LIMIT,pending));
            assertFalse(AssemblyBudget.trackWrite(1,channel.newPromise()));
            pending.setSuccess();
            var again=channel.newPromise();
            assertTrue(AssemblyBudget.trackWrite(1,again));
            again.setFailure(new IOException());
        } finally{
            pending.trySuccess();
            channel.finishAndReleaseAll();
        }
    }

    @Test void independentWritersWaitOutsideSqliteAndCommitAfterRelease()throws Exception{
        var first=start(ListenerConfig.local(Transport.TCP,0),true);
        var second=start(ListenerConfig.local(Transport.UDP,0),true);
        try(var client1=new LocalTestClient(service,first.config().id(),NONE);
            var client2=new LocalTestClient(service,second.config().id(),NONE);
            var held=openthedoor.capture.ProjectWrite.acquire(project.database())){
            byte[] binary={1,0,-1};
            for(var client:List.of(client1,client2)){
                assertArrayEquals(binary,client.send(binary,true,"","").body());
            }
            for(var view:service.listeners()){
                assertEquals(0,view.stats().recorded());
                assertTrue(view.stats().pending()>0);
            }
        }
        service.stopAll();
        for(var view:service.listeners()){
            assertEquals(2,view.stats().recorded());
            assertEquals(0,view.stats().incomplete()+view.stats().rejected());
        }
        assertTrue(store.integrity(project));
    }

    @Test void cliListsThenExplicitlyStartsAndStopsMetadataOnly()throws Exception{
        var c=ListenerConfig.local(Transport.UDP,0);
        service.save(c);
        var dir=store.root();
        service.close();store.close();
        var original=System.in;
        try{
            System.setIn(new ByteArrayInputStream(new byte[]{10}));
            Commands.network(new String[]{"--network",dir.toString(),project.id()});
            Commands.network(new String[]{"--network",dir.toString(),project.id(),c.id()});
        }finally{
            System.setIn(original);
            store=new ProjectStore(dir);project=store.open(project.id());
            service=new NetworkService(store,project);
        }
        assertEquals(1,service.history(c.id()).size());
        assertFalse(service.history(c.id()).getFirst().raw());
    }
}
