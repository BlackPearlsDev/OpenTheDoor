package openthedoor.storage;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.ZipFile;
import com.google.gson.JsonParser;
import openthedoor.capture.ProjectWrite;
import openthedoor.discovery.*;
import openthedoor.discovery.Discovery.*;
import openthedoor.discovery.Wire.*;
import openthedoor.discovery.decode.ExampleFrames;
import openthedoor.discovery.pcap.PcapWriter;
import openthedoor.network.*;
import openthedoor.scan.Analysis;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(60)
class DiscoveryTest {
    @TempDir Path temp;
    ProjectStore store;
    Project project;
    CaptureService service;
    DiscoveryStore data;
    final Link link=new Link(0,0,1,65535,6,0,"","");
    final byte[][] frames=ExampleFrames.ethernet();

    @BeforeEach void setup(){
        store=new ProjectStore(temp.resolve("workspace"));
        project=store.create("PRIVATE_CANARY","");
        service=new CaptureService(store,project);
        data=service.data();
    }
    @AfterEach void close(){service.close();store.close();}
    private List<Row> rows(String id,View v){return data.page(id,v,Filter.all(),0,500);}
    private Packet packet(byte[] b,long at){return new Packet(link,1700000000000000L+at,b.length,-1,b);}
    private Path pcap(int n,int size)throws Exception{
        var file=temp.resolve("fixture.pcap");
        try(var writer=new PcapWriter(Files.newOutputStream(file),false)){
            writer.link(link);
            var ack=Arrays.copyOf(frames[4],size);
            for(int i=0;i<n;i++)writer.packet(packet(ack,i*1000L));
        }
        return file;
    }
    private static void complete(Progress p,int n){
        assertEquals("COMPLETE",p.state(),p.toString());
        assertEquals(n,p.delivered());assertEquals(n,p.stored());assertEquals(n,p.accepted());
        assertEquals(0,p.pending()+p.incomplete()+p.rejected());
    }

    @Test void demoMatchesRealStaticResultsAndKeepsEvidenceSeparate()throws Exception{
        var p=service.demo().await();
        complete(p,10);
        assertNull(p.observed());assertNull(p.dropped());
        assertEquals(2,p.flows());assertEquals(1,p.domains());assertEquals(2,p.destinations());
        for(View v:View.values())for(var r:rows(p.id(),v))assertEquals(v.columns.size(),r.fields().size());
        assertTrue(rows(p.id(),View.CORRELATIONS).isEmpty());
        var fixture=Files.writeString(temp.resolve("settings.json"),"{\"url\":\"http://api.game.example:80/v1\"}");
        new Research(store,project).analyze(fixture,Analysis.Options.DEFAULT,n->{});
        data.correlate(p.id());
        var matches=rows(p.id(),View.CORRELATIONS);
        assertTrue(matches.stream().anyMatch(r->r.seq()==1 && r.fields().contains("DNS_QUERY")),matches.toString());
        assertTrue(matches.stream().anyMatch(r->r.seq()==2 && r.flow()==3 && r.fields().contains("DNS_TTL")));
        var http=matches.stream().filter(r->r.seq()==6 && r.fields().contains("PROBABLE")).findFirst().orElseThrow();
        assertTrue(store.sourceCount(project,http.endpoint())>0);
        long q=data.review(p.id(),http.endpoint(),http.flow(),"CONFIRMED","PRIVATE_CANARY");
        assertEquals(q,data.review(p.id(),http.endpoint(),http.flow(),"REFUTED","PRIVATE_CANARY"));
        data.correlate(p.id());
        assertTrue(rows(p.id(),View.CORRELATIONS).stream().anyMatch(r->r.inquiry()==q &&
                r.fields().contains("PROBABLE") && r.fields().contains("REFUTED")));
        assertEquals(8,data.page(p.id(),View.PACKETS,new Filter("TCP",3,0,0,0),0,100).size());
        assertEquals(0,data.page(p.id(),View.PACKETS,new Filter("%' OR 1=1",0,0,0,0),0,100).size());
        var archive=temp.resolve("share.zip");
        ShareArchive.codexV5(store,project,archive);
        try(var zip=new ZipFile(archive.toFile())){
            assertEquals(40,zip.size());
            for(var entry:Collections.list(zip.entries())){
                var text=new String(zip.getInputStream(entry).readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
                for(String forbidden:List.of("PRIVATE_CANARY","api.game.example","198.51.100.42","192.0.2.10",p.id(),"/v1"))
                    assertFalse(text.contains(forbidden),entry.getName()+" "+forbidden);
                if(entry.getName().endsWith(".json"))JsonParser.parseString(text);
                if(entry.getName().equals("STATIC_DYNAMIC_CORRELATIONS.json"))
                    assertTrue(text.contains("endpoint-")&&text.contains("hypothesis-")&&text.contains("REFUTED"),text);
            }
            assertNotNull(zip.getEntry("CAPTURE_STATISTICS.json"));
        }
        assertTrue(store.integrity(project));
        data.delete(p.id());
        assertTrue(data.history().isEmpty());assertTrue(store.integrity(project));
        assertEquals(1,new Inquiries(store,project).list().size());
    }

    @Test void referencesRecheckDigestCopyIsIndependentAndExportsNeedConsent()throws Exception{
        var demo=service.demo().await();
        var input=temp.resolve("source.pcapng");
        data.export(demo.id(),Export.PCAPNG,input,true);
        var ref=service.file(input,false).await();
        var copy=service.file(input,true).await();
        complete(ref,10);complete(copy,10);
        assertTrue(data.verifyFile(ref.id()));
        try(var db=store.connect(project)){
            assertEquals(0,Database.number(db,"SELECT count(body) FROM capture_packets WHERE capture=?",ref.id()));
            assertEquals(10,Database.number(db,"SELECT count(body) FROM capture_packets WHERE capture=?",copy.id()));
        }
        var dest=temp.resolve("out.pcapng");
        assertThrows(IOException.class,()->data.export(copy.id(),Export.PCAPNG,dest,false));
        byte[] bytes=Files.readAllBytes(input);bytes[bytes.length/2]^=1;Files.write(input,bytes);
        assertFalse(data.verifyFile(ref.id()));
        assertThrows(IOException.class,()->data.export(ref.id(),Export.PCAPNG,dest,true));
        assertFalse(Files.exists(dest));
        data.export(copy.id(),Export.PCAPNG,dest,true);
        assertEquals(-1,Files.mismatch(dest,exportAgain(demo.id())));
        for(Export fmt:List.of(Export.CSV,Export.JSON,Export.MARKDOWN)){
            var report=temp.resolve(fmt==Export.MARKDOWN?"test.md":"test."+fmt.name());
            data.export(copy.id(),fmt,report,false);
            var text=Files.readString(report);
            assertFalse(text.contains("192.0.2.") || text.contains("game.example"));
            assertTrue(text.contains("UDP")&&text.contains("TCP"));
        }
    }
    private Path exportAgain(String id)throws Exception{
        var path=temp.resolve("again.pcapng");
        data.export(id,Export.PCAPNG,path,true);return path;
    }

    @Test void cancelReopenResumeReplaysPrefixWithoutDuplicatingPackets()throws Exception{
        var file=pcap(50000,60);
        var job=service.file(file,false);
        while(job.progress().active() && job.progress().stored()==0)Thread.sleep(2);
        job.stop();
        var saved=job.await();
        assertEquals("CANCELLED",saved.state());
        assertTrue(saved.stored()>0 && saved.stored()<50000);
        assertTrue(data.summary(saved.id()).resumable());
        assertTrue(store.integrity(project));
        var home=store.root();
        service.close();store.close();
        store=new ProjectStore(home);project=store.open(project.id());service=new CaptureService(store,project);data=service.data();
        var p=service.resume(saved.id()).await();
        complete(p,50000);
        assertEquals(1,p.flows());
        assertEquals("50000",rows(p.id(),View.FLOWS).getFirst().fields().get(11));
        var out=temp.resolve("out.pcap");
        data.export(p.id(),Export.PCAP,out,true);
        assertEquals(-1,Files.mismatch(file,out));assertTrue(store.integrity(project));
        System.out.println("DISCOVERY CANCEL "+saved+" RESUME "+p);
    }

    @Test void quotaRejectsWholeBatchAndLeavesReadablePrefix()throws Exception{
        project=store.update(project,"Quota","","","",16L<<20);
        var p=service.file(pcap(5200,4096),true).await();
        assertEquals("ERROR",p.state(),p.toString());
        assertEquals("QUOTA",p.issue());assertTrue(p.incomplete()>0);
        assertEquals(p.accepted(),p.stored()+p.incomplete());
        assertTrue(store.integrity(project));
        assertEquals(p,data.summary(p.id()).progress());
        System.out.println("DISCOVERY QUOTA "+p);
    }

    private static void gate(CountDownLatch latch)throws IOException{
        try{if(!latch.await(20,TimeUnit.SECONDS))throw new IOException("TIMEOUT");}
        catch(InterruptedException ex){throw new IOException(ex);}
    }
    private CaptureJob synthetic(CaptureProvider provider){
        var test=new DiscoveryStore(store,project,provider);
        return test.start("LIVE",null,"test","udp and port 23456",Options.defaults(),"");
    }
    @Test void saturatedProviderRejectsExplicitlyAndDrainsAcceptedPackets()throws Exception{
        var ready=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var done=new CountDownLatch(1);
        var job=synthetic((device,filter,snaplen,sink,stop)->{
            ready.countDown();gate(release);
            sink.link(link);
            for(int i=0;i<20000;i++)sink.packet(packet(frames[4],i));
            sink.stats(new Stats(link,1L,20031L,31L));done.countDown();
        });
        gate(ready);
        try(var permit=ProjectWrite.acquire(project.database())){
            release.countDown();gate(done);
            assertTrue(job.progress().queue()<=4096);
        }
        var p=job.await();
        assertEquals("PARTIAL",p.state());
        assertEquals(20000,p.delivered());assertEquals(20031,p.observed());assertEquals(31,p.dropped());
        assertEquals(20000,p.accepted()+p.rejected());
        assertEquals(p.rejected(),p.pressure());assertTrue(p.pressure()>0);
        assertEquals(p.accepted(),p.stored());assertEquals(0,p.incomplete());
        assertFalse(data.summary(p.id()).rawAvailable());
        assertTrue(store.integrity(project));
        System.out.println("DISCOVERY PRESSURE "+p);
    }

    @Test void listenerImportProviderAndSessionReadCoexistInOneProject()throws Exception{
        var input=pcap(40000,60);
        var other=store.create("Isolated","");
        var ready=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        try(var net=new NetworkService(store,project)){
            var config=ListenerConfig.local(Transport.TCP,0);
            net.save(config);net.start(config.id(),true,new char[0]);
            var local=net.listener(config.id());
            assertEquals(State.RUNNING,local.state());
            try(var client=new Socket("127.0.0.1",local.port())){
                client.setSoTimeout(5000);
                client.getOutputStream().write(71);assertEquals(71,client.getInputStream().read());
                var live=synthetic((device,filter,snaplen,sink,stop)->{
                    sink.link(link);
                    for(int i=0;i<100;i++)sink.packet(packet(frames[i%10],i));
                    ready.countDown();gate(release);
                });
                try{
                    gate(ready);
                    var offline=service.file(input,false);
                    while(offline.progress().active() && offline.progress().stored()==0)Thread.sleep(2);
                    var page=new Sessions(project).events(local.session(),0,50);
                    assertTrue(live.progress().active() && offline.progress().active());
                    assertTrue(page.total()>=0);
                    assertTrue(new DiscoveryStore(store,other).history().isEmpty());
                    assertTrue(data.page(offline.progress().id(),View.PACKETS,Filter.all(),0,1).size()==1);
                    release.countDown();
                    complete(offline.await(),40000);
                }finally{release.countDown();live.stop();live.await();}
                complete(live.await(),100);
            }
        }
        assertTrue(store.integrity(project));
        assertTrue(new Sessions(project).totals().events()>0);
        assertEquals(2,data.history().size());
    }

    @Test void limitedFileKeepsPartialEvidenceAndDoesNotRunContents()throws Exception{
        var path=pcap(25,60);
        try(var f=new RandomAccessFile(path.toFile(),"rw")){f.setLength(f.length()-12);}
        var p=service.file(path,false).await();
        assertEquals("PARTIAL",p.state(),p.toString());assertEquals(24,p.stored());
        assertFalse(rows(p.id(),View.ERRORS).isEmpty());
        assertTrue(store.integrity(project));
        var failed=service.file(Files.writeString(temp.resolve("bad.pcap"),"not a capture"),false).await();
        assertEquals("ERROR",failed.state());assertEquals(0,failed.stored());
    }

    @Test void sqliteFullRollsBackIncludingTheInterface()throws Exception{
        var job=new CaptureJob(data,"DEMO",null,"","",Options.file(true),"");
        data.begin(job);
        try(var batch=new CaptureBatch(job,0)){
            // Limit the actual worker connection only. Never fill the machine's disk.
            var field=CaptureBatch.class.getDeclaredField("db");
            field.setAccessible(true);
            var connection=(Connection)field.get(batch);
            long pages=Database.number(connection,"PRAGMA page_count");
            assertEquals(pages+2,Database.number(connection,"PRAGMA max_page_count="+(pages+2)));
            batch.link(link);
            var frame=Arrays.copyOf(frames[4],60000);
            batch.packet(packet(frame,0));
            var failure=assertThrows(IOException.class,batch::flush);
            Throwable cause=failure;
            while(cause.getCause()!=null)cause=cause.getCause();
            assertEquals(13,((SQLException)cause).getErrorCode());
        }
        job.incomplete=job.accepted-job.stored;job.issue="SQLITE_FULL";
        data.finish(job,"ERROR");
        var saved=data.summary(job.id);
        assertEquals(0,saved.interfaces());assertEquals(1,saved.progress().incomplete());
        assertEquals(0,saved.progress().stored());assertTrue(store.integrity(project));
    }

    @Test void dnsScopeTtlAndPortReuseAreBounded()throws Exception{
        var test=temp.resolve("clock.pcapng");
        var other=new Link(0,1,1,65535,6,0,"","");
        try(var writer=new PcapWriter(Files.newOutputStream(test),true)){
            writer.link(link);writer.link(other);
            writer.packet(packet(frames[0],0));writer.packet(packet(frames[1],1));
            writer.packet(packet(frames[2],100));
            var ack=packet(frames[4],150);
            writer.packet(new Packet(other,ack.ticks(),ack.original(),-1,ack.bytes()));
            writer.packet(ack);
            writer.packet(packet(frames[2],121000000));
            writer.packet(packet(frames[4],422000000));
            writer.packet(packet(frames[0],423000000));
        }
        var p=service.file(test,true).await();complete(p,8);
        var flows=rows(p.id(),View.FLOWS);
        assertEquals(6,flows.size(),flows.toString());
        assertEquals(1,flows.stream().filter(r->r.fields().get(7).equals("api.game.example")).count());
        assertEquals(3,flows.stream().filter(r->r.fields().get(7).equals("api.game.example")).findFirst().orElseThrow().flow());
        assertThrows(IOException.class,()->data.export(p.id(),Export.PCAP,temp.resolve("wrong.pcap"),true));
    }

    @Test void providerFailureAndQuotaEndAreDistinctAndUnknownIsNotZero(){
        var absent=synthetic((d,f,n,s,c)->{throw new IOException("ABSENT");}).await();
        assertEquals("ERROR",absent.state());assertEquals("ABSENT",absent.issue());
        assertNull(absent.dropped());
        var limited=new DiscoveryStore(store,project,(d,f,n,s,c)->{
            s.link(link);
            for(int i=0;i<2000&&!c.getAsBoolean();i++)s.packet(packet(frames[4],i));
        });
        var p=limited.start("LIVE",null,"test","tcp and port 1234",new Options(false,false,128,20,65536,65536),"").await();
        assertEquals("LIMIT",p.state());assertEquals("VOLUME",p.issue());
        assertEquals(1,p.rejected());assertEquals(p.accepted(),p.stored());
        assertNull(p.observed());assertNull(p.dropped());assertTrue(store.integrity(project));
    }
}
