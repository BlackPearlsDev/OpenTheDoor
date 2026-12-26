package openthedoor.storage;

import java.util.*;
import java.util.concurrent.CancellationException;
import java.nio.file.*;
import java.io.IOException;
import openthedoor.discovery.Discovery.Options;
import openthedoor.discovery.Wire.*;
import openthedoor.discovery.pcap.PcapWriter;
import openthedoor.discovery.decode.InspectionFrames;
import openthedoor.inspection.binary.BinaryTools;
import openthedoor.storage.InspectionService.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class InspectionServiceTest {
    @TempDir Path temp;
    ProjectStore store;
    Project project;
    InspectionService service;
    Source id;
    @BeforeEach void init()throws Exception{
        store=new ProjectStore(temp.resolve("workspace"));project=store.create("Project","");
        service=new InspectionService(store,project);id=service.demo();
    }
    @AfterEach void close(){store.close();}
    Slice slice(long flow,long off,int count){return new Slice(id,0,flow,false,true,off,count);}
    @Test void orderDirectionEvidenceAndBoundaries()throws Exception{
        assertEquals(18,service.sources().getFirst().count());
        assertEquals(4,service.page(id,1,3,2).getFirst().seq());
        assertEquals("TCP",service.frame(service.entry(id,1)).transport());
        try(var engine=service.follow(id,1,()->false,n->{})){
            var a=engine.summary(false);var b=engine.summary(true);
            assertEquals(38,a.duplicate());assertEquals(250,a.unique());assertEquals(54,b.unique());
            assertEquals("CONTIGUOUS",a.state());assertTrue(b.endKnown());
            var bytes=engine.read(false,0,1000);
            assertArrayEquals((InspectionFrames.request(1)+InspectionFrames.request(2)).getBytes(),bytes);
            assertEquals(2,BinaryTools.decode(bytes,"HTTP").messages().size());
            assertEquals(List.of(5L,6L),engine.sources(false,0,2,10).stream().map(s->s.packet()).toList());
            assertEquals(4,engine.sources(false,38,2,10).getFirst().packet());
        }
        try(var engine=service.follow(id,13,()->false,n->{})){
            assertEquals("HYPOTHESIS",BinaryTools.frame(engine.read(false,0,128),"U16_BE",0,"").status());
            assertArrayEquals(InspectionFrames.body(1).getBytes(),
                    BinaryTools.inflate(engine.read(true,0,128),"GZIP",0,()->false).bytes());
        }
    }
    @Test void searchesNeverBridgeMissingBytes()throws Exception{
        var q=new InspectionSearch(service,"TEXT","aome",100);
        assertTrue(q.stream(id,17,false,"GAPPED",()->false,n->{}).matches().isEmpty());
        assertThrows(IOException.class,()->service.bytes(slice(17,4,7),()->false));
        var omega=new InspectionSearch(service,"HEX","6f ?? 65",100);
        var found=omega.stream(id,17,false,"GAPPED",()->false,n->{});
        assertEquals(5,found.unavailable());assertEquals(10,found.inspected());
        assertEquals(slice(17,10,3),found.matches().getFirst().range());
        assertTrue(omega.stream(id,17,false,"CONTIGUOUS",()->false,n->{}).matches().isEmpty());
        var text=InspectionFrames.request(1).substring(34,42);
        var search=new InspectionSearch(service,"TEXT",text,50);
        assertEquals(2,search.stream(id,1,false,"",()->false,n->{}).matches().size());
        assertEquals(1,search.packets(id,InspectionSearch.Filter.all(),()->false,n->{}).matches().size());
    }
    @Test void packetContextAndFilters()throws Exception{
        var e=service.entry(id,5);
        var f=new InspectionSearch.Filter(1,false,e.transport(),e.protocol(),e.format(),e.status(),e.size(),e.size(),e.at(),e.at());
        var q=new InspectionSearch(service,"TEXT","POST",1);
        var result=q.packets(id,f,()->false,n->{});
        assertTrue(result.limited());assertEquals(1,result.matches().size());
        assertEquals(new Slice(id,5,1,false,false,54,4),result.matches().getFirst().range());
        assertThrows(CancellationException.class,()->q.packets(id,f,()->true,n->{}));
        assertThrows(CancellationException.class,()->service.follow(id,1,()->true,n->{}));
        assertThrows(IllegalArgumentException.class,()->slice(1,Long.MAX_VALUE,1));
        assertThrows(IllegalArgumentException.class,()->slice(1,0,1048577));
    }
    @Test void persistedPrivateRecordsAndRevalidation()throws Exception{
        var book=new InspectionBook(service);
        Slice first=slice(13,2,3),second=slice(13,7,3);
        var a=book.anchor(first,()->false);var b=book.anchor(second,()->false);
        var diff=book.compare(a,b,true,()->false);
        assertEquals(1,diff.diff().modified());
        long group=book.group(0,"Movement","Similar?");
        book.add(group,List.of(first,second,first),()->false);
        assertEquals(2,book.groups().getFirst().count());assertEquals(2,book.analyze(group,()->false).prefix());
        book.annotate(first,"FIELD","tester","Private text","POSSIBLE");
        book.profile("default","FIXED",3,"");
        store.close();
        store=new ProjectStore(temp.resolve("workspace"));project=store.open(project.id());
        service=new InspectionService(store,project);
        var reopened=new InspectionBook(service);
        var n=reopened.notes().getFirst();
        assertEquals(a,n.anchor());assertEquals("Private text",n.note());
        assertEquals(n.inquiry(),new Inquiries(store,project).list().getFirst().id());
        assertEquals(3,reopened.profile("default").orElseThrow().size());
        assertEquals(b,reopened.saved().getFirst().b());
        assertArrayEquals(new byte[]{7,8,9},reopened.verify(n.anchor(),()->false));
        assertThrows(IOException.class,()->reopened.verify(new InspectionBook.Anchor(second,a.proof()),()->false));
        reopened.remove(group,b);assertEquals(1,reopened.members(group).size());
        new DiscoveryStore(store,project).delete(id.id());
        assertEquals(1,reopened.notes().size());
        assertThrows(Exception.class,()->reopened.verify(a,()->false));
        try(var db=store.connect(project)){assertEquals(0,Database.number(db,"SELECT count(*) FROM inspected_streams"));}
    }
    @Test void referencedFileChangedOrRemoved()throws Exception{
        var path=temp.resolve("sample.pcapng");
        try(var writer=new PcapWriter(Files.newOutputStream(path),true)){
            writer.format("PCAPNG");var link=new Link(0,0,1,65535,6,0,"","");
            writer.link(link);long time=1_700_000_000_000_000L;
            for(var bytes:InspectionFrames.ethernet())writer.packet(new Packet(link,time++,bytes.length,-1,bytes));
        }
        var run=new DiscoveryStore(store,project).start("FILE",path,"","",Options.file(false),"").await();
        assertEquals(18,run.stored());id=new Source(true,run.id());
        var q=new InspectionSearch(service,"TEXT","POST",50);
        assertEquals(3,q.packets(id,InspectionSearch.Filter.all(),()->false,n->{}).matches().size());
        assertArrayEquals("POST".getBytes(),service.bytes(slice(1,0,4),()->false));
        Files.writeString(path,"changed");
        assertThrows(IOException.class,()->service.bytes(slice(1,0,4),()->false));
        assertThrows(IOException.class,()->q.packets(id,InspectionSearch.Filter.all(),()->false,n->{}));
        Files.delete(path);
        assertThrows(IOException.class,()->service.frameBytes(service.entry(id,5)));
    }
}
