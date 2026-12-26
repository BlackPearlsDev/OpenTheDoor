package openthedoor.inspection.stream;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import openthedoor.discovery.decode.ExampleFrames;
import openthedoor.inspection.stream.TcpAssembler.Range;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.junit.jupiter.api.Assertions.*;

final class TcpAssemblerTest {
    @TempDir Path temp;
    private static byte[] text(String s){return s.getBytes(US_ASCII);}
    private static byte[] tcp(boolean reverse,long seq,int flags,byte[] payload){
        byte[] source=ExampleFrames.ethernet()[reverse?3:2];
        byte[] full=Arrays.copyOf(source,54+payload.length);
        var b=ByteBuffer.wrap(full);
        b.putShort(16,(short)(full.length-14)).putInt(38,(int)seq).putInt(42,123).put(47,(byte)flags);
        System.arraycopy(payload,0,full,54,payload.length);
        return full;
    }
    private static void send(TcpAssembler a,int n,long seq,int flags,String content)throws IOException{
        var packet=tcp(false,seq,flags,text(content));
        a.add(n,(long)n,false,Frames.parse(1,packet,packet.length),packet);
    }
    private TcpAssembler stream()throws IOException{return new TcpAssembler(temp,()->false);}

    @Test void synFinIndependentSidesAndOriginalOffsets()throws Exception{
        var input=ExampleFrames.ethernet();
        try(var a=stream()){
            for(int i=2;i<input.length;i++){
                var d=Frames.parse(1,input[i],input[i].length);
                a.add(i+1,i==6?null:(long)i,d.sport()==80,d,input[i]);
            }
            a.finish();
            for(boolean reverse:List.of(false,true)){
                var result=a.summary(reverse);
                var expected=Arrays.copyOfRange(input[reverse?6:5],54,input[reverse?6:5].length);
                assertEquals("CONTIGUOUS",result.state());
                assertTrue(result.startKnown()&&result.endKnown());
                assertEquals(expected.length,result.unique());assertEquals(1,result.coverage());
                assertArrayEquals(expected,a.read(reverse,0,1024));
                assertEquals(1,a.sources(reverse,0,expected.length,8).size());
                var source=a.sources(reverse,1,1,8).getFirst();
                assertEquals(reverse?7:6,source.packet());assertEquals(54,source.frameOffset());
            }
            var trace=a.timeline(0,8);
            assertEquals(8,trace.size());assertEquals(1000,trace.getFirst().seq());
            assertEquals(-1,trace.getFirst().ack());assertEquals(1001,trace.get(1).ack());
            assertNull(trace.get(4).at());assertTrue(trace.get(4).reverse());
            assertTrue(a.timeline(8,8).isEmpty());
            assertEquals(a.summary(true).unique()+a.summary(false).unique()+56*8,a.cacheBytes());
        }
        try(var paths=Files.list(temp)){assertEquals(0,paths.count());}
    }

    @Test void outOfOrderAroundWrapRebasesOffsetsAndDuplicateRanges()throws Exception{
        try(var a=stream()){
            send(a,1,1,24,"DEF");
            send(a,2,0xfffffffeL,24,"ABC");
            send(a,3,0xfffffffdL,2,"");
            send(a,4,0xffffffffL,24,"BCDE");
            send(a,5,3,24,"FG");
            send(a,6,5,17,"");
            a.finish();
            var view=a.summary(false);
            assertEquals("CONTIGUOUS",view.state());
            assertEquals(12,view.observed());assertEquals(7,view.unique());
            assertEquals(5,view.overlaps());assertEquals(5,view.duplicate());
            assertEquals(1,view.retransmissions());assertEquals(0,view.conflicts());
            assertArrayEquals(text("ABCDEFG"),a.read(false,0,64));
            assertEquals(0xfffffffeL,a.timeline(1,1).getFirst().seq());
            assertEquals(3,a.timeline(0,1).getFirst().offset());
            assertEquals(2,a.sources(false,3,1,3).size());
            assertEquals(List.of(new Range(4,3,"AVAILABLE")),a.ranges(false,4,4));
            assertEquals("UNKNOWN",a.summary(true).state());
        }
    }

    @Test void overlapWithConflictingDataPreservesEvidenceAndFirstObservedBytes()throws Exception{
        try(var a=stream()){
            send(a,1,100,24,"ABCDE");
            send(a,2,102,24,"XDYFG");
            send(a,3,103,24,"ZZ");
            a.finish();
            var view=a.summary(false);
            assertEquals("CONFLICTING",view.state());
            assertEquals(4,view.conflicts());assertEquals(1,view.duplicate());assertEquals(5,view.overlaps());
            assertEquals(7,view.unique());assertEquals(12,view.observed());
            assertArrayEquals(text("ABCDEFG"),a.read(false,0,99));
            assertEquals(List.of(new Range(0,2,"AVAILABLE"),new Range(2,3,"CONFLICT"),new Range(5,2,"AVAILABLE")),
                    a.ranges(false,0,4));
            assertEquals(3,a.sources(false,3,2,4).size());
            assertEquals(2,a.timeline(1,1).getFirst().conflicts());
            assertEquals(2,a.timeline(2,1).getFirst().conflicts());
        }
    }

    @Test void gapsAtBeginningMiddleAndEndRemainAbsent()throws Exception{
        try(var a=stream()){
            send(a,1,99,2,"");
            send(a,2,105,24,"FG");
            send(a,3,102,24,"C");
            send(a,4,110,17,"");
            a.finish();
            var v=a.summary(false);
            assertEquals(7,v.missing());assertEquals(3,v.gaps());assertEquals(0.3,v.coverage());
            assertEquals("GAPPED",v.state());assertTrue(v.startKnown()&&v.endKnown());
            assertEquals(List.of(new Range(0,2,"GAP"),new Range(2,1,"AVAILABLE"),new Range(3,2,"GAP"),
                    new Range(5,2,"AVAILABLE"),new Range(7,3,"GAP")),a.ranges(false,0,5));
            assertArrayEquals(text("C"),a.read(false,2,8));assertEquals(0,a.read(false,3,8).length);
            assertEquals(0,a.read(false,10,8).length);assertTrue(a.sources(false,7,3,10).isEmpty());
            assertTrue(a.ranges(false,Long.MAX_VALUE,2).isEmpty());
        }
    }

    @Test void resetPartialAndFragmentedAreConservative()throws Exception{
        try(var a=stream()){
            send(a,1,100,24,"ABC");
            send(a,2,103,20,"");
            a.incomplete(false,true);a.finish();
            var v=a.summary(false);
            assertEquals("PARTIAL",v.state());assertTrue(v.reset()&&v.fragmented());
            assertFalse(v.startKnown()||v.endKnown());assertEquals(0,v.gaps());
        }
        try(var a=stream()){
            send(a,1,100,2,"");
            send(a,2,101,24,"ABC");
            a.finish();
            assertTrue(a.summary(false).startKnown());assertFalse(a.summary(false).endKnown());
            assertEquals("PARTIAL",a.summary(false).state());
        }
    }

    @Test void truncatedFinalPayloadIsVisibleAsMissingSuffix()throws Exception{
        try(var a=stream()){
            var packet=tcp(false,10,24,text("ABCDEF"));
            var clipped=Arrays.copyOf(packet,57);
            a.add(1,null,false,Frames.parse(1,clipped,packet.length),clipped);
            a.finish();
            assertEquals("GAPPED",a.summary(false).state());
            assertEquals(3,a.summary(false).missing());
            assertArrayEquals(text("ABC"),a.read(false,0,20));
            assertEquals(List.of(new Range(3,3,"GAP")),a.ranges(false,3,1));
        }
    }

    @Test void exactHalfSpaceIsAmbiguousAndReusedTupleFailsClosed()throws Exception{
        try(var a=stream()){
            send(a,1,7,2,"");
            assertEquals("STREAM_AMBIGUOUS_SEQ",assertThrows(IOException.class,
                    ()->send(a,2,0x80000008L,24,"a")).getMessage());
            assertThrows(IllegalStateException.class,a::finish);
        }
        try(var a=stream()){
            send(a,1,100,2,"");send(a,2,101,17,"");
            assertEquals("STREAM_REUSE",assertThrows(IOException.class,()->send(a,3,250,2,"")).getMessage());
        }
        try(var a=stream()){
            send(a,1,1,2,"");
            var packet=tcp(false,100,24,text("hidden"));
            assertEquals("STREAM_TUPLE",assertThrows(IOException.class,()->a.add(2,null,true,
                    Frames.parse(1,packet,packet.length),packet)).getMessage());
        }
    }

    @Test void handlesSparseLargeGapWithoutAllocatingIt()throws Exception{
        try(var a=stream()){
            send(a,1,100,24,"a");
            send(a,2,1_000_000_100,24,"b");
            a.finish();
            assertEquals(999_999_999,a.summary(false).missing());assertEquals(114,a.cacheBytes());
            assertArrayEquals(text("b"),a.read(false,1_000_000_000,256));
            assertEquals(0,a.read(false,5,1024).length);
        }
    }

    @Test void listenerReadsHaveNoNetworkSequenceOrArtificialZeros()throws Exception{
        try(var a=stream()){
            a.addRead(11,1L,false,text("ab"),2);
            a.addRead(12,2L,true,text("ok"),2);
            a.addRead(13,3L,false,null,5);
            a.addRead(14,null,false,text("cd"),2);
            a.finish();
            assertEquals(5,a.summary(false).missing());
            assertEquals("PARTIAL",a.summary(true).state());
            assertEquals("GAPPED",a.summary(false).state());
            assertArrayEquals(text("ab"),a.read(false,0,20));
            assertArrayEquals(text("cd"),a.read(false,7,20));
            assertArrayEquals(text("ok"),a.read(true,0,20));
            for(var record:a.timeline(0,10)){assertEquals(-1,record.seq());assertEquals(-1,record.ack());}
            assertEquals(14,a.sources(false,7,2,3).getFirst().packet());
        }
        try(var a=stream()){
            a.addRead(1,1L,false,text("a"),1);
            assertThrows(IOException.class,()->send(a,2,1,24,"b"));
        }
    }

    @Test void cancellationBoundsAndDeletion()throws Exception{
        var cancel=new AtomicBoolean();
        try(var a=new TcpAssembler(temp,cancel::get)){
            send(a,1,1,24,"a");cancel.set(true);
            assertThrows(CancellationException.class,()->send(a,2,2,24,"b"));
        }
        try(var files=Files.list(temp)){assertEquals(0,files.count());}
        try(var a=stream()){
            assertThrows(IllegalStateException.class,()->a.summary(false));
            a.finish();
            assertThrows(IllegalArgumentException.class,()->a.read(false,-1,2));
            assertThrows(IllegalArgumentException.class,()->a.read(false,0,(1<<20)+1));
            assertThrows(IllegalArgumentException.class,()->a.timeline(0,4097));
            assertThrows(IllegalArgumentException.class,()->a.ranges(false,0,0));
            assertThrows(IllegalStateException.class,()->send(a,1,1,2,""));
        }
    }

    @Test void diskSpillPagedReadsAndReverseMapping()throws Exception{
        var random=new Random(710);
        byte[] content=new byte[3000*128];
        random.nextBytes(content);
        try(var a=stream()){
            for(int i=0;i<3000;i++){
                var packet=tcp(false,100+128L*i,24,Arrays.copyOfRange(content,128*i,128*i+128));
                a.add(i+1,(long)i,false,Frames.parse(1,packet,packet.length),packet);
            }
            var packet=tcp(false,100+500,24,Arrays.copyOfRange(content,500,700));
            a.add(3001,null,false,Frames.parse(1,packet,packet.length),packet);
            a.finish();
            assertEquals(1,a.summary(false).retransmissions());
            assertArrayEquals(content,a.read(false,0,1<<20));
            assertArrayEquals(Arrays.copyOfRange(content,65_520,65_620),a.read(false,65_520,100));
            assertEquals(List.of(4L,5L,3001L),a.sources(false,510,4,12).stream().map(TcpAssembler.Segment::packet).toList());
            assertEquals(2048,a.timeline(2047,1).getFirst().packet());
            assertEquals(2049,a.sources(false,2048L*128,1,1).getFirst().packet());
        }
    }

    @Test void severalWrapsKeepLongLogicalOffsetsWithoutMaterializingHoles()throws Exception{
        try(var a=stream()){
            for(int i=0;i<11;i++)send(a,i+1,i*1_000_000_000L,24,Integer.toString(i));
            a.finish();
            assertEquals(10_000_000_002L,a.summary(false).length());
            assertEquals(10,a.summary(false).gaps());
            assertEquals(12,a.summary(false).unique());
            assertArrayEquals(text("10"),a.read(false,10_000_000_000L,10));
            assertEquals(11,a.sources(false,10_000_000_000L,2,1).getFirst().packet());
        }
    }

    @Test void independentAssemblersKeepReusedEndpointPairsSeparate()throws Exception{
        try(var one=stream();var two=stream()){
            send(one,1,1,2,"");send(two,1,1,2,"");
            send(one,2,2,24,"first");send(two,2,2,24,"other");
            send(one,3,7,17,"");send(two,3,7,17,"");
            one.finish();two.finish();
            assertArrayEquals(text("first"),one.read(false,0,10));
            assertArrayEquals(text("other"),two.read(false,0,10));
        }
    }

    @Test void finAndSynCanCarryContentButDoNotInjectControlBytes()throws Exception{
        try(var a=stream()){
            send(a,1,0xffffffffL,2,"hello ");
            send(a,2,6,17,"world");
            a.finish();
            assertEquals("CONTIGUOUS",a.summary(false).state());
            assertArrayEquals(text("hello world"),a.read(false,0,64));
            assertEquals(6,a.timeline(1,1).getFirst().offset());
        }
    }

    @Test void adversarialConflictFragmentationFailsWithExplicitLimit()throws Exception{
        byte[] source=new byte[33000],altered=source.clone();
        for(int i=0;i<altered.length;i+=2)altered[i]=1;
        try(var a=stream()){
            var first=tcp(false,101,24,source);
            var second=tcp(false,101,24,altered);
            a.add(1,1L,false,Frames.parse(1,first,first.length),first);
            assertEquals("STREAM_CONFLICT_LIMIT",assertThrows(IOException.class,
                    ()->a.add(2,2L,false,Frames.parse(1,second,second.length),second)).getMessage());
            assertThrows(IllegalStateException.class,a::finish);
        }
    }
}
