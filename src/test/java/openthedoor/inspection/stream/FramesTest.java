package openthedoor.inspection.stream;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import openthedoor.discovery.decode.ExampleFrames;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class FramesTest {
    private static Frames.Field field(Frames.Frame frame,String layer,String name){
        return frame.fields().stream().filter(f->f.layer().equals(layer)&&f.name().equals(name))
                .findFirst().orElseThrow();
    }
    private static void validate(byte[] bytes,int original,int link){
        var frame=Frames.parse(link,bytes,original);
        for(var f:frame.fields()){
            assertTrue(f.offset()>=0 && f.length()>0 && f.offset()+f.length()<=bytes.length);
        }
        assertTrue(frame.payloadLength()>=0 && frame.payloadLength()<=frame.declaredLength());
        if(frame.payloadOffset()>=0)assertTrue(frame.payloadOffset()+frame.payloadLength()<=bytes.length);
        else assertEquals(0,frame.payloadLength());
    }

    @Test void ethernetAndPaddingAreNotTransportData(){
        var frames=ExampleFrames.ethernet();
        var syn=Frames.parse(1,frames[2],frames[2].length);
        assertEquals(60,frames[2].length);
        assertEquals(0,syn.payloadLength());assertEquals(54,syn.payloadOffset());
        assertEquals(1000,syn.seq());assertEquals(-1,syn.ack());
        assertEquals(38,field(syn,"TCP","seq").offset());
        assertTrue(syn.fields().stream().noneMatch(f->f.name().equals("ack")));
    }

    @Test void udpDatagramDoesNotIncludeIpPadding(){
        var packet=ExampleFrames.ethernet()[0];
        var padded=Arrays.copyOf(packet,packet.length+16);
        ByteBuffer.wrap(padded).putShort(16,(short)(padded.length-14));
        var parsed=Frames.parse(1,padded,padded.length);
        assertEquals("UDP",parsed.transport());assertEquals(53,parsed.dport());
        assertEquals(42,parsed.payloadOffset());assertEquals(packet.length-42,parsed.payloadLength());
        assertEquals(42,field(parsed,"DNS","id").offset());assertEquals(46,field(parsed,"DNS","questions").offset());
        assertEquals(34,field(parsed,"UDP","sport").offset());
    }

    @Test void vlanAndTcpOptionsChangeOffsets(){
        byte[] source=ExampleFrames.ethernet()[5];
        var b=ByteBuffer.allocate(source.length+12);
        b.put(source,0,12).putShort((short)0x8100).putShort((short)3).put(source,12,22);
        b.putInt(0).put(source,34,20).putInt(0x01010101).put(source,54,source.length-54);
        b.put(18,(byte)0x46).putShort(20,(short)(b.capacity()-18)).put(54,(byte)0x60);
        var parsed=Frames.parse(1,b.array(),b.capacity());
        assertEquals(66,parsed.payloadOffset());
        assertEquals(38,field(parsed,"IPv4","options").offset());
        assertEquals(62,field(parsed,"TCP","options").offset());
        assertEquals(1001,parsed.seq());assertEquals(5001,parsed.ack());
        assertEquals("3",field(parsed,"VLAN","id").value());
        var shortHeader=Frames.parse(1,Arrays.copyOf(b.array(),62),b.capacity());
        assertEquals(-1,shortHeader.payloadOffset());assertTrue(shortHeader.truncated());
        assertEquals(0,shortHeader.payloadLength());assertEquals(parsed.declaredLength(),shortHeader.declaredLength());
    }

    @Test void ipv6WithExtensionsAndAtom(){
        var b=ByteBuffer.allocate(40+8+8+20+6);
        b.putInt(0x60000000).putShort((short)(b.capacity()-40)).put((byte)0).put((byte)64);
        b.position(40);
        b.put((byte)44).put(new byte[7]).put((byte)6).put(new byte[7]);
        b.putShort((short)23456).putShort((short)443).putInt(-3).putInt(-2).putShort((short)0x5018);
        var whole=Frames.parse(229,b.array(),b.capacity());
        assertEquals(76,whole.payloadOffset());assertEquals(6,whole.payloadLength());
        assertEquals(0xfffffffdL,whole.seq());assertEquals(0xfffffffeL,whole.ack());
        assertEquals(48,field(whole,"IPv6","fragment").offset());
        b.putShort(50,(short)1);
        var split=Frames.parse(229,b.array(),b.capacity());
        assertTrue(split.fragmented());assertEquals(-1,split.seq());assertEquals(-1,split.payloadOffset());
    }

    @Test void loopbackRawAndBothCookedHeaders(){
        var f=ExampleFrames.ethernet()[5];
        for(int link:List.of(0,108,101,228,113,276)){
            int length=switch(link){case 0,108->4;case 113->16;case 276->20;default->0;};
            var b=ByteBuffer.allocate(length+f.length-14);
            if(link==0)b.putInt(0,Integer.reverseBytes(2));
            if(link==108)b.putInt(0,2);
            if(link==113||link==276)b.putShort(link==113?14:0,(short)0x0800);
            b.position(length);b.put(f,14,f.length-14);
            var parsed=Frames.parse(link,b.array(),b.capacity());
            assertEquals(length+40,parsed.payloadOffset(),"link "+link);
            assertEquals(1001,parsed.seq());assertEquals(5001,parsed.ack());
        }
    }

    @Test void fragmentedIpv4HasNoTransportSpans(){
        var f=ExampleFrames.ethernet()[5];
        ByteBuffer.wrap(f).putShort(20,(short)0x2000);
        var parsed=Frames.parse(1,f,f.length);
        assertTrue(parsed.fragmented());assertEquals(-1,parsed.seq());assertEquals(-1,parsed.sport());
        assertTrue(parsed.fields().stream().noneMatch(i->i.layer().equals("TCP")));
    }

    @Test void structureExtractionStaysInsideTruncatedAndMutatedFrames(){
        var fixtures=ExampleFrames.ethernet();
        for(var f:fixtures)for(int n=0;n<f.length;n++)validate(Arrays.copyOf(f,n),f.length,1);
        var rng=new Random(731);
        for(int i=0;i<2048;i++){
            var source=fixtures[rng.nextInt(fixtures.length)];
            var packet=Arrays.copyOf(source,rng.nextInt(source.length+12)+1);
            packet[rng.nextInt(packet.length)]^=(byte)rng.nextInt(256);
            validate(packet,Math.max(source.length,packet.length),1);
            validate(packet,packet.length,101);
        }
    }
}
