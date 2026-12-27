package openthedoor.lab;

import java.io.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.zip.*;
import java.nio.file.*;
import openthedoor.network.*;
import openthedoor.storage.*;
import openthedoor.storage.InspectionService.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static openthedoor.lab.Protocol.*;

class LabIntegrationTest {
    @TempDir Path temp;
    ProjectStore store;
    Project p;
    LabService lab;
    Profile v;
    List<Sample> samples;
    LabWorkbench runner;
    @BeforeEach void init()throws Exception{
        store=new ProjectStore(temp.resolve("root"));p=store.create("Lab","");
        lab=new LabService(store,p);v=lab.installDemo();samples=lab.db.samples(v.id());
        runner=new LabWorkbench(lab);
    }
    @AfterEach void close(){store.close();}
    Report run(List<Sample> selected){return runner.run(v,1,selected,"test","limits",()->false,n->{}).report();}
    Trial decode(byte[] bytes,String integrity){return LabService.decode(v,"","A",bytes,integrity,()->false);}
    @Test void literalVectorsExactOffsetsAndInverse(){
        assertEquals(2,v.version());
        int[] counts={1,1,1,1,2};
        for(int i=0;i<5;i++){
            byte[] data=samples.get(i).fixture();
            var trial=decode(data,samples.get(i).integrity());
            assertEquals("SUCCESS",trial.status());
            assertEquals(counts[i],trial.messages().size());
            for(var message:trial.messages()){
                var d=message.decoded();
                assertEquals(2,message.bodyOffset()-message.offset());
                assertEquals(0,d.remaining());
                assertArrayEquals(Arrays.copyOfRange(data,message.offset(),message.offset()+message.length()),
                    LabService.encode(v,d.message(),LabCodec.values(d),()->false));
            }
        }
        var vector=samples.get(2).fixture();
        var values=decode(vector,"COMPLETE").messages().getFirst().decoded().fields();
        assertEquals(List.of("1","257","5","Véga"),values.stream().map(Value::value).toList());
        assertEquals(List.of(0,1,3,4),values.stream().map(Value::offset).toList());
        assertArrayEquals(vector,LabService.encode(v,"Beacon",Map.of("kind","1","level","257","name","Véga"),()->false));
    }
    @Test void validationHistoryAndFrozenSelection(){
        var run=runner.run(v,1,samples,"A","B",()->false,n->{});
        assertEquals("VALIDATED_ON_CORPUS",run.report().decision());
        assertEquals(new LabWorkbench.Totals(6,1,3,0,40,2),LabWorkbench.totals(run.report()));
        assertEquals(10,run.sequence().size());
        assertEquals(125L,run.sequence().get(1).interval());
        assertNull(run.sequence().get(5).interval());
        assertTrue(run.report().diff().contains("Orbit.radius"));
        assertTrue(run.report().diff().contains("INVALID → SUCCESS"));
        lab.db.remove(v.id(),samples.get(0).id());
        var replay=runner.replay(run.report(),1,()->false,n->{});
        assertEquals("REFUTED",replay.report().decision());
        assertEquals(9,replay.report().outcomes().size());
        assertEquals(run.report(),lab.db.history(v.id()).getLast());
    }
    @Test void duplicatesAreNotHoldouts(){
        var list=new ArrayList<>(samples.subList(0,2));
        for(var sample:samples.subList(0,2)){
            list.add(lab.db.add(v.id(),new Sample(0,"dup","VALIDATION","X","A",0,"COMPLETE",null,sample.fixture())));
        }
        assertEquals("POSSIBLE",run(list).decision());
        assertEquals("POSSIBLE",run(list.subList(2,4)).decision());
        assertEquals("UNKNOWN",run(samples.subList(5,9)).decision());
        list.add(lab.db.add(v.id(),new Sample(0,"counter","COUNTEREXAMPLE","X","B",0,"COMPLETE",null,samples.getFirst().fixture())));
        assertEquals("REFUTED",run(list).decision());
    }
    @Test void unknownDoesNotStopFollowingFrames(){
        var bytes=HexFormat.of().parseHex("0001ff0005020000002a0008");
        var trial=decode(bytes,"COMPLETE");
        assertEquals(List.of("INVALID","SUCCESS"),trial.messages().stream().map(Readout::status).toList());
        assertEquals(2,trial.remaining());assertEquals(3,trial.messages().get(1).offset());
        assertEquals("INCOMPLETE",trial.status());
        assertEquals("UNSUPPORTED",decode(bytes,"ENCRYPTED").status());
        assertEquals("UNSUPPORTED",decode(bytes,"CONFLICT").status());
        assertEquals("PARTIAL",decode(samples.getFirst().fixture(),"PARTIAL").status());
    }
    @Test void inspectorEvidenceAndProvenance()throws Exception{
        var service=new InspectionService(store,p);
        var src=service.demo();
        assertThrows(IOException.class,()->lab.selection(new Slice(src,0,17,false,true,4,7),()->false));
        var s=lab.selection(new Slice(src,0,1,false,true,1,7),()->false);
        var packet=lab.selection(new Slice(src,5,1,false,false,54,4),()->false);
        assertArrayEquals("POST".getBytes(),lab.bytes(packet,()->false));
        var raw=lab.db.save(LabService.blank());
        var message=LabService.decode(raw,"","BOTH",lab.bytes(s,()->false),s.integrity(),()->false).messages().getFirst();
        lab.annotate(s,message,message.decoded().fields().getFirst(),"Field");
        var note=new InspectionBook(service).notes().getFirst();
        assertEquals(s.anchor(),note.anchor());
        var anchored=lab.db.add(v.id(),packet);
        assertThrows(IOException.class,()->LabFiles.write(temp.resolve("captured.zip"),"ZIP",v,List.of(anchored)));
        new DiscoveryStore(store,p).delete(src.id());
        assertEquals("UNAVAILABLE",run(List.of(anchored)).outcomes().getFirst().status());
    }
    @Test void pipelineKeepsSourceAndAccountsForFailures(){
        Profile p=LabService.blank();
        var compressed=new Profile(p.format(),p.id(),p.name(),"","Local",1,"ANY",p.framing(),p.messages(),
                List.of(new Step("GZIP",0,-1,""),new Step("JSON",0,-1,"")));
        var zip=samples.getLast().fixture();
        var t=LabService.decode(compressed,"","BOTH",zip,"COMPLETE",()->false);
        assertEquals("SUCCESS",t.status());
        assertArrayEquals(zip,t.messages().getFirst().derived().stages().getFirst().input());
        var failure=LabService.decode(compressed,"","BOTH",new byte[8],"COMPLETE",()->false);
        assertEquals(8,failure.messages().getFirst().decoded().remaining());
        assertThrows(IllegalArgumentException.class,()->LabService.encode(compressed,"Message",Map.of(),()->false));
    }
    @Test void clientListenerSessionAndFlowBindingIsolation()throws Exception{
        var service=new InspectionService(store,p);
        var config=ListenerConfig.local(Transport.UDP,0);
        var wire=samples.getFirst().fixture();
        String id=config.id(),session;
        var fallback=lab.db.save(LabService.blank());
        lab.db.bind(new Binding("PROJECT",p.id(),fallback.id(),1));
        lab.db.bind(new Binding("CLIENT",id,v.id(),1));
        assertEquals(1,lab.client(id).version());
        assertNull(lab.client("missing"));
        try(var network=new NetworkService(store,p)){
            network.save(config);network.start(id,true,new char[0]);
            session=network.listener(id).session();
            try(var client=new LocalTestClient(network,id,new char[0])){
                assertArrayEquals(wire,client.send(wire,true,"POST","/").body());
            }
            network.stop(id);
        }
        var src=new Source(false,session);
        var packet=service.page(src,0,0,50).stream().filter(e->e.size()==wire.length).findFirst().orElseThrow();
        var s=new Slice(src,packet.seq(),packet.flow(),packet.reverse(),false,0,wire.length);
        assertEquals(fallback,lab.associated(s));
        lab.db.bind(new Binding("LISTENER",id,v.id(),1));
        assertEquals(1,lab.associated(s).version());
        lab.db.bind(new Binding("SESSION","L/"+session,v.id(),2));
        assertEquals(v,lab.associated(s));
        lab.db.bind(new Binding("FLOW","L/"+session+"/"+packet.flow(),v.id(),1));
        assertEquals(1,lab.association(s).version());
        assertArrayEquals(wire,lab.bytes(lab.selection(s,()->false),()->false));
        assertEquals("INVALID",LabService.decode(v,"Orbit","BOTH",wire,"COMPLETE",()->false).status());
        assertArrayEquals(wire,service.bytes(s,()->false));
    }
    @Test void privateRoundTripIsAnIndependentCopy()throws Exception{
        var folder=LabFiles.library(store.root());
        for(String type:List.of("JSON","CSV","MD","ZIP")){
            var dest=folder.resolve("vector."+type.toLowerCase(Locale.ROOT));
            LabFiles.write(dest,type,v,type.equals("ZIP")?samples:List.of());
            assertThrows(FileAlreadyExistsException.class,()->LabFiles.write(dest,type,v,List.of()));
            if(type.equals("ZIP")||type.equals("JSON")){
                var copy=LabFiles.importNew(lab,dest);
                assertNotEquals(v.id(),copy.id());assertEquals(1,copy.version());
                assertEquals(v.messages(),copy.messages());
                assertEquals(type.equals("ZIP")?9:0,lab.db.samples(copy.id()).size());
                assertTrue(lab.db.history(copy.id()).isEmpty());
            }else assertTrue(Files.readString(dest).contains("Orbit"));
        }
    }
    @Test void refusesUntrustedArchiveAndMalformedInput()throws Exception{
        var zip=temp.resolve("attack.zip");
        try(var out=new ZipOutputStream(Files.newOutputStream(zip))){
            out.putNextEntry(new ZipEntry("../outside"));out.write(42);out.closeEntry();
            out.putNextEntry(new ZipEntry("manifest.json"));out.write(42);out.closeEntry();
        }
        assertThrows(IOException.class,()->LabFiles.importNew(lab,zip));
        assertFalse(Files.exists(temp.getParent().resolve("outside")));
        var bad=temp.resolve("bad.json");
        Files.write(bad,new byte[]{(byte)0xff});
        assertThrows(IOException.class,()->LabFiles.importNew(lab,bad));
        Files.writeString(bad," ".repeat(1048577));
        assertThrows(IOException.class,()->LabFiles.importNew(lab,bad));
        assertEquals(1,lab.db.profiles(false).size());
    }
    @Test void framingResourceLimitCannotValidateACounterexample(){
        var x=LabService.blank();
        var profile=new Profile(x.format(),x.id(),x.name(),"","Local",1,"TCP",
            new Framing("FIXED",1,0,1,"BE",0,false,1,1,""),x.messages(),List.of());
        lab.db.save(profile);
        var selected=lab.db.addAll(x.id(),List.of(
            new Sample(0,"A","VALIDATION","X","A",4,"COMPLETE",null,new byte[]{1}),
            new Sample(0,"B","VALIDATION","X","B",2,"COMPLETE",null,new byte[]{2}),
            new Sample(0,"C","COUNTEREXAMPLE","Y","A",3,"COMPLETE",null,new byte[65537])));
        var run=runner.run(profile,0,selected,"","",()->false,n->{});
        assertEquals("UNKNOWN",run.report().decision());
        assertEquals(2,run.sequence().getFirst().at());
        assertEquals("LIMIT",run.report().outcomes().get(1).status());
        assertEquals(65537-1024,run.report().outcomes().get(1).remaining());
    }
    @Test void cancellationDoesNotPublishHalfAReport(){
        var progress=new java.util.concurrent.atomic.AtomicInteger();
        assertThrows(CancellationException.class,()->runner.run(v,1,samples,"","",()->progress.get()>1,progress::set));
        assertTrue(lab.db.history(v.id()).isEmpty());
    }
}
