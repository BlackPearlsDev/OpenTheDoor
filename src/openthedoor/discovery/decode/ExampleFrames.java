package openthedoor.discovery.decode;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Deterministic local example using documentation-only addresses and a reserved name. No I/O. */
public final class ExampleFrames {
    private static final int CLIENT=0xc000020a, RESOLVER=0xc0000235, SERVICE=0xc633642a;
    private static final byte[] EMPTY={};

    private ExampleFrames() {}

    public static byte[][] ethernet() {
        byte[] get=ascii("GET / HTTP/1.1\r\nHost: api.game.example\r\n\r\n");
        byte[] reply=ascii("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n");
        int a=1001+get.length, b=5001+reply.length;
        return new byte[][] {
                dns(false),dns(true),
                tcp(false,1000,0,2,EMPTY),
                tcp(true,5000,1001,18,EMPTY),
                tcp(false,1001,5001,16,EMPTY),
                tcp(false,1001,5001,24,get),
                tcp(true,5001,a,24,reply),
                tcp(true,b,a,17,EMPTY),
                tcp(false,a,b+1,17,EMPTY),
                tcp(true,b+1,a+1,16,EMPTY)
        };
    }

    private static byte[] ascii(String s) { return s.getBytes(StandardCharsets.US_ASCII); }

    private static byte[] dns(boolean answer) {
        var b=ByteBuffer.allocate(96);
        b.putShort((short)0x035a).putShort((short)(answer?0x8180:0x0100))
                .putShort((short)1).putShort((short)(answer?1:0)).putInt(0)
                .put(ascii("\3api\4game\7example\0")).putShort((short)1).putShort((short)1);
        if(answer)b.putShort((short)0xc00c).putShort((short)1).putShort((short)1)
                .putInt(120).putShort((short)4).putInt(SERVICE);
        var udp=ByteBuffer.allocate(8+b.position());
        udp.putShort((short)(answer?53:51002)).putShort((short)(answer?51002:53))
                .putShort((short)udp.capacity()).putShort((short)0).put(b.flip());
        return frame(answer,RESOLVER,17,udp.array());
    }

    static byte[] tcp(boolean answer,int seq,int ack,int flags,byte[] content) {
        return tcp(51001,80,answer,seq,ack,flags,content);
    }

    static byte[] tcp(int local,int remote,boolean answer,int seq,int ack,int flags,byte[] content) {
        var tcp=ByteBuffer.allocate(20+content.length);
        tcp.putShort((short)(answer?remote:local)).putShort((short)(answer?local:remote))
                .putInt(seq).putInt(ack).putShort((short)(0x5000|flags))
                .putShort((short)16384).putInt(0).put(content);
        return frame(answer,SERVICE,6,tcp.array());
    }

    private static byte[] frame(boolean answer,int peer,int protocol,byte[] segment) {
        int src=answer?peer:CLIENT, dst=answer?CLIENT:peer;
        int ipSize=20+segment.length;
        var buffer=ByteBuffer.allocate(14+ipSize);
        buffer.putShort((short)0x0200).putInt(dst).putShort((short)0x0200).putInt(src)
                .putShort((short)0x0800).putShort((short)0x4500).putShort((short)ipSize)
                .putInt(0x4000).put((byte)64).put((byte)protocol).putShort((short)0)
                .putInt(src).putInt(dst).put(segment);
        buffer.putShort(24,checksum(buffer.array(),14,34,0));
        short sum=checksum(buffer.array(),26,buffer.capacity(),protocol+segment.length);
        buffer.putShort(34+(protocol==6?16:6),sum==0?(short)-1:sum);
        // Ethernet minimum size without FCS. Padding is outside the IP datagram.
        return Arrays.copyOf(buffer.array(),Math.max(60,buffer.capacity()));
    }

    private static short checksum(byte[] bytes,int from,int end,int sum) {
        for(int i=from;i<end;i+=2){
            sum+=(bytes[i]&255)<<8;
            if(i+1<end)sum+=bytes[i+1]&255;
        }
        while(sum>>>16!=0)sum=(sum&65535)+(sum>>>16);
        return (short)~sum;
    }
}
