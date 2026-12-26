package openthedoor.discovery.decode;

import java.io.*;
import java.util.*;
import java.util.zip.GZIPOutputStream;
import static java.nio.charset.StandardCharsets.US_ASCII;
import static openthedoor.discovery.decode.ExampleFrames.tcp;

/** Real Ethernet/IP/TCP frames, documentation-only addresses. No sockets or external source. */
public final class InspectionFrames {
    private InspectionFrames(){}
    public static String body(int n){return "{\"round\":"+n+",\"move\":\"north\"}";}
    public static String request(int n){
        return "POST /move HTTP/1.1\r\nHost: api.game.example\r\nContent-Type: application/json\r\nContent-Length: "
                +body(n).length()+"\r\n\r\n"+body(n);
    }
    public static byte[][] ethernet()throws IOException{
        var frames=new ArrayList<byte[]>();
        var empty=new byte[0];
        var one=request(1).getBytes(US_ASCII);
        var two=request(2).getBytes(US_ASCII);
        var ok="HTTP/1.1 204 No Content\r\n\r\n".getBytes(US_ASCII);
        frames.add(tcp(false,1000,0,2,empty));
        frames.add(tcp(true,5000,1001,18,empty));
        frames.add(tcp(false,1001,5001,16,empty));
        int cut=38;
        frames.add(tcp(false,1001+cut,5001,24,Arrays.copyOfRange(one,cut,one.length)));
        frames.add(tcp(false,1001,5001,16,Arrays.copyOf(one,cut)));
        frames.add(tcp(false,1001,5001,16,Arrays.copyOf(one,cut)));
        int next=1001+one.length;
        frames.add(tcp(true,5001,next,24,ok));
        frames.add(tcp(false,next,5001+ok.length,24,two));
        next+=two.length;
        frames.add(tcp(true,5001+ok.length,next,24,ok));
        int end=5001+ok.length*2;
        frames.add(tcp(false,next,end,17,empty));
        frames.add(tcp(true,end,next+1,17,empty));
        frames.add(tcp(false,next+1,end+1,16,empty));
        var compressed=new ByteArrayOutputStream();
        try(var gzip=new GZIPOutputStream(compressed)){gzip.write(body(1).getBytes(US_ASCII));}
        frames.add(tcp(51002,9040,false,300,0,2,empty));
        frames.add(tcp(51002,9040,true,900,301,18,empty));
        frames.add(tcp(51002,9040,false,301,901,24,new byte[]{0,3,7,8,9,0,3,7,8,10}));
        frames.add(tcp(51002,9040,true,901,311,24,compressed.toByteArray()));
        frames.add(tcp(51003,9041,false,401,21,24,"alpha".getBytes(US_ASCII)));
        frames.add(tcp(51003,9041,false,411,21,24,"omega".getBytes(US_ASCII)));
        return frames.toArray(byte[][]::new);
    }
}
