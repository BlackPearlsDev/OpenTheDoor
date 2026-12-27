package openthedoor.storage;

import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import openthedoor.discovery.ApplicationIdentity;
import openthedoor.discovery.CaptureService;
import openthedoor.discovery.Wire.*;
import openthedoor.discovery.decode.ExampleFrames;
import openthedoor.discovery.pcap.PcapWriter;
import openthedoor.storage.InspectionService.Source;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

/** Generated private captures only. No listener, device or application is launched. */
@Timeout(30)
class AutoPagingTest {
    @TempDir Path temp;
    private ProjectStore store;
    private Project project;

    @BeforeEach void setup(){
        store=new ProjectStore(temp.resolve("workspace"));
        project=store.create("Paging","");
    }
    @AfterEach void close(){store.close();}

    private Source capture(boolean copy,byte[]... frames)throws Exception{
        var file=Files.createTempFile(temp,"bounded",".pcap");
        try(var writer=new PcapWriter(Files.newOutputStream(file),false)){
            var link=new Link(0,0,1,65535,6,0,"","");
            writer.link(link);
            long now=1700000000000000L;
            for(var bytes:frames)writer.packet(new Packet(link,now++,bytes.length,-1,bytes));
        }
        try(var service=new CaptureService(store,project)){
            var result=service.file(file,copy).await();
            assertEquals(frames.length,result.stored());
            return new Source(true,result.id());
        }
    }

    private static byte[] tcp(boolean reverse,int seq,String value){
        byte[] body=value.getBytes(UTF_8);
        var frame=Arrays.copyOf(ExampleFrames.ethernet()[reverse?6:5],54+body.length);
        ByteBuffer.wrap(frame).putShort(16,(short)(40+body.length)).putInt(38,seq)
                .putShort(reverse?34:36,(short)3111);
        frame[47]=(byte)(body.length==0?16:24);
        System.arraycopy(body,0,frame,54,body.length);
        return frame;
    }

    private AutoMessages projection(Source source){return new AutoMessages(store,project,source);}

    @Test void unrecognizedBodiesRequireCorroborationInBothDirectionsAndExactCoverage()throws Exception{
        String raw="\0\0\0\4\0\1\2\3";
        String request="\0\0\0\7{\"x\":1}"+raw.repeat(4);
        String reply=raw.repeat(6);
        var page=projection(capture(true,tcp(false,101,request.substring(0,6)),tcp(true,201,reply),
                tcp(false,107,request.substring(6)))).page(false,0);
        assertEquals(11,page.rows().size());
        assertTrue(page.rows().stream().allMatch(row->row.note().equals("FRAMED")));
        assertEquals(1,page.rows().stream().filter(row->row.format().equals("JSON")).count());
        assertEquals(request.length()+reply.length(),page.rows().stream().mapToInt(AutoMessages.Row::size).sum());
        for(String bad:List.of(reply+"x",raw,raw.repeat(3),"\0\4ABCD".repeat(4))){
            var other=projection(capture(true,tcp(false,101,request),tcp(true,201,bad))).page(false,0);
            assertFalse(other.rows().stream().anyMatch(row->row.note().equals("FRAMED")));
        }
    }

    @Test void resetMustAcknowledgeTheOpeningSynBeforeAnyData()throws Exception{
        byte[] syn=tcp(false,0xdeadbeef,"");
        syn[47]=2;
        var reset=tcp(true,0,"");
        reset[47]=20;
        ByteBuffer.wrap(reset).putInt(42,0xdeadbef0);
        var page=projection(capture(true,syn,syn,reset)).page(false,0);
        assertEquals(1,page.rows().size());
        var row=page.rows().getFirst();
        assertEquals("TCP_RESET",row.note());
        assertEquals("UNAVAILABLE",row.stage());
        assertEquals(1,row.seq());
        assertEquals(3,row.lastSeq());
        assertEquals(0,row.size());
        assertTrue(row.content().isEmpty());
        assertTrue(row.destination().endsWith(":3111"));
        assertTrue(projection(capture(true,syn,syn)).refresh(false).isEmpty());
        assertTrue(projection(capture(true,syn,tcp(false,0xdeadbef0,"PING"),reset)).refresh(false)
                .stream().noneMatch(r->r.note().equals("TCP_RESET")));
        reset[45]++;
        assertTrue(projection(capture(true,syn,reset)).refresh(false).isEmpty());
    }

    @Test void acrossPagesBothDirectionsWithLatePrefixAndRetransmission()throws Exception{
        var frames=new byte[600][];
        Arrays.fill(frames,tcp(false,1010,""));
        frames[0]=tcp(false,1000,"{\"x\":");
        frames[1]=tcp(true,2005,"42}");
        frames[597]=frames[0].clone();
        frames[598]=tcp(false,1005,"45}");
        frames[599]=tcp(true,2000,"{\"y\":");
        var source=capture(false,frames);
        var auto=projection(source);
        var recent=auto.page(false,0);
        assertEquals(2,recent.rows().size());
        var forward=recent.rows().getFirst();
        var reverse=recent.rows().getLast();
        assertEquals(1,forward.seq());
        assertEquals(599,forward.lastSeq());
        assertEquals(600,reverse.seq());
        assertEquals(2,reverse.lastSeq());
        assertTrue(recent.rows().stream().allMatch(row->row.format().equals("JSON") && row.stage().equals("REASSEMBLED")));
        assertTrue(forward.content().contains("45"));
        assertTrue(reverse.content().contains("42"));
        assertEquals(89,recent.oldest());
        assertEquals(512,recent.stats().events());
        assertEquals(88,recent.stats().contextEvents());
        assertEquals(1,recent.stats().tcpFlows());
        assertEquals(509,recent.stats().withoutPayload());
        assertEquals(1,recent.stats().retransmissions());
        assertEquals(0,recent.stats().gaps());
        var prior=auto.page(false,recent.oldest());
        assertFalse(prior.earlier());
        assertEquals(88,prior.stats().events());
        assertEquals(512,prior.stats().contextEvents());
        assertEquals(2,prior.stats().deferredRows());
        assertTrue(prior.rows().isEmpty());
        assertEquals(recent,auto.page(false,recent.newest()+1));
    }

    @Test void otherFlowsDoNotConsumeTcpContextAtTwoMiBOrCreateSequenceHoles()throws Exception{
        var frames=new byte[38][];
        Arrays.fill(frames,Arrays.copyOf(ExampleFrames.ethernet()[0],63000));
        frames[0]=tcp(false,100,"{\"x\":");
        frames[37]=tcp(false,105,"42}");
        var source=capture(true,frames);
        try(var db=store.connect(project)){
            Database.execute(db,"UPDATE captures SET rejected=6,dropped=2 WHERE id=?",source.id());
        }
        var auto=projection(source);
        var page=auto.page(false,0);
        assertTrue(page.earlier());
        assertEquals(1,page.stats().contextEvents());
        assertEquals(0,page.stats().gaps());
        var row=page.rows().getFirst();
        assertEquals(1,row.seq());
        assertEquals(38,row.lastSeq());
        assertEquals("JSON",row.format());
        assertEquals("DECODED",row.note());
        var earlier=auto.page(false,page.oldest());
        assertEquals(1,earlier.stats().deferredRows());
        assertTrue(earlier.rows().stream().allMatch(r->r.format().equals("DNS")));
        assertEquals(37,page.rows().size()+earlier.rows().size());
    }

    @Test void realHoleAcrossPageStillSeparatesRanges()throws Exception{
        var frames=new byte[525][];
        Arrays.fill(frames,tcp(false,703,""));
        frames[0]=tcp(false,700,"abc");
        frames[524]=tcp(false,705,"def");
        var auto=projection(capture(true,frames));
        var page=auto.page(false,0);
        var prior=auto.page(false,page.oldest());
        assertEquals(1,page.stats().gaps());
        assertEquals(1,prior.stats().gaps());
        assertEquals(1,page.rows().size());
        assertEquals(1,prior.rows().size());
        assertEquals("def",page.rows().getFirst().content());
        assertEquals("abc",prior.rows().getFirst().content());
        assertEquals("GAP",prior.rows().getFirst().note());
        assertEquals("GAP",page.rows().getFirst().note());
    }

    @Test void lateContradictionCannotProduceTwoDifferentDecodedVersions()throws Exception{
        var frames=new byte[520][];
        Arrays.fill(frames,tcp(false,108,""));
        frames[0]=tcp(false,100,"{\"x\":42}");
        frames[519]=tcp(false,100,"{\"x\":43}");
        var auto=projection(capture(true,frames));
        var current=auto.page(false,0);
        for(var page:List.of(current,auto.page(false,current.oldest()))){
            assertEquals(1,page.stats().conflicts());
            assertEquals(1,page.rows().size());
            assertEquals("CONFLICT",page.rows().getFirst().note());
            assertTrue(page.rows().getFirst().content().isEmpty());
        }
    }

    @Test void eachJsonMessageRetainsItsOwnPageIncludingBeyondPartLimit()throws Exception{
        var frames=new byte[604][];
        for(int i=0;i<frames.length;i++)frames[i]=tcp(false,500+i*9,"{\"x\":"+(100+i)+"}");
        var auto=projection(capture(true,frames));
        var recent=auto.page(false,0);
        var earlier=auto.page(false,recent.oldest());
        assertEquals(512,recent.rows().size());
        assertEquals(92,earlier.rows().size());
        assertEquals(0,recent.stats().clippedRows());
        assertEquals(0,earlier.stats().clippedRows());
        var sequence=new ArrayList<>(earlier.rows());
        sequence.addAll(recent.rows());
        for(int i=0;i<sequence.size();i++){
            assertEquals("JSON",sequence.get(i).format());
            assertEquals(i+1,sequence.get(i).seq());
        }
    }

    @Test void contiguousJsonSplitByDecoderBudgetRetainsCompleteDocuments()throws Exception{
        var frames=new byte[20][];
        int sequence=200;
        for(int i=0;i<frames.length;i++){
            String body="{\"n\":"+i+" ".repeat(60000)+"}";
            frames[i]=tcp(false,sequence,body);
            sequence+=body.length();
        }
        var page=projection(capture(true,frames)).page(false,0);
        assertEquals(20,page.rows().size());
        for(int i=0;i<frames.length;i++){
            var row=page.rows().get(i);
            assertEquals("JSON",row.format());
            assertEquals(i+1,row.seq());
            assertEquals(i+1,row.lastSeq());
        }
    }

    @Test void exceedingContextReportsTheLimitWithoutInventingMissingBytes()throws Exception{
        var frames=new byte[4609][];
        Arrays.fill(frames,tcp(false,105,""));
        frames[0]=tcp(false,100,"{\"x\":");
        frames[4608]=tcp(false,105,"42}");
        var recent=projection(capture(true,frames)).page(false,0);
        assertEquals(4096,recent.stats().contextEvents());
        assertEquals(1,recent.stats().limitedFlows());
        assertEquals(0,recent.stats().gaps());
        assertFalse(recent.rows().stream().anyMatch(row->row.format().equals("JSON")));
    }

    @Test void listenerReconstructionUsesItsConnectionAndPreservesOrderedReadLoss()throws Exception{
        var source=new Source(false,"test-connection");
        try(var db=store.connect(project)){
            Database.execute(db,"""
                    INSERT INTO sessions(id,project_id,name,mode,started_at,status,raw)
                    VALUES(?,?,'test','tcp-listen',1,'COMPLETE',1)""",source.id(),project.id());
            db.setAutoCommit(false);
            try(var q=db.prepareStatement("""
                    INSERT INTO network_events(session_id,seq,connection_id,at,direction,kind,size,payload)
                    VALUES(?,?,?,1,'CLIENT_TO_LISTENER','TCP',?,?)""")){
                for(int i=1;i<=520;i++){
                    var bytes=(i==1?"{\"a\":" : i==520?"42}":" ").getBytes(UTF_8);
                    q.setString(1,source.id());q.setInt(2,i);q.setInt(3,i==1||i==520?1:2);
                    q.setInt(4,bytes.length);q.setBytes(5,bytes);q.addBatch();
                }
                q.executeBatch();
                db.commit();
            }
        }
        var auto=projection(source);
        var page=auto.page(false,0);
        var first=page.rows().getFirst();
        assertEquals("JSON",first.format());
        assertEquals(1,first.seq());
        assertEquals(520,first.lastSeq());
        assertEquals(8,first.size());
        try(var db=store.connect(project)){
            Database.execute(db,"UPDATE sessions SET rejected=1 WHERE id=?",source.id());
        }
        assertFalse(auto.refresh(false).stream().anyMatch(r->r.format().equals("JSON")));
    }

    @Test void missingUidOnControlCannotRemoveAnOwnerButAThirdContributingOwnerCan()throws Exception{
        var frames=new byte[][]{
                tcp(false,100,"{\"x\":"),tcp(true,500,""),tcp(false,105,"42}"),
                tcp(false,108,"{\"x\":"),tcp(false,113,"1"),tcp(false,114,"}"),
                tcp(false,115,"{\"x\":2}"),tcp(false,122,"{\"x\":3}")};
        var source=capture(true,frames);
        try(var db=store.connect(project)){
            for(int i=1;i<=frames.length;i++){
                int uid=switch(i){case 2,8 -> -1;case 5 -> 11002;default -> 11001;};
                Database.execute(db,"""
                        INSERT INTO capture_identity(capture,seq,device,display,package_name,uid,process,pid,instance,
                            origin,confidence,observed,side,category,version)
                        VALUES(?,?,'Lab',?,?,?,'',-1,'lab',?,?,0,?,?,'1')""",source.id(),i,
                        uid<0?"":"Lab "+uid,uid<0?"":"org.example.lab"+uid,uid,uid<0?"PCAPDROID":i==3?"ANDROID_SOCKET":"PCAPDROID_UID",
                        uid<0?"UNKNOWN":i==3?"MEDIUM":"HIGH",i==2?"DESTINATION":"SOURCE",uid<0?"UNKNOWN":"GAME");
            }
        }
        var page=projection(source).page(false,0);
        assertEquals(4,page.rows().size());
        assertEquals(1,page.stats().mixedOwners());
        assertEquals("Lab 11001",page.rows().get(0).identity().display());
        assertEquals("MEDIUM",page.rows().get(0).identity().confidence());
        assertEquals("ANDROID_SOCKET",page.rows().get(0).identity().origin());
        assertEquals(ApplicationIdentity.MIXED,page.rows().get(1).identity());
        assertEquals("Lab 11001",page.rows().get(2).identity().display());
        assertEquals("PCAPDROID",page.rows().get(3).identity().origin());
        assertEquals("SENT",page.rows().get(3).direction());
        assertEquals("UNKNOWN",page.rows().get(3).identity().confidence());
    }
}
