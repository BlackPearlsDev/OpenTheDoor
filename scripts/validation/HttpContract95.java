package openthedoor.storage;

import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.Arrays;
import openthedoor.discovery.CaptureService;
import openthedoor.discovery.Wire;
import openthedoor.discovery.decode.ExampleFrames;
import openthedoor.discovery.pcap.PcapWriter;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Offline transport check only. No account data, no server, no Android provider. */
public final class HttpContract95 {
    static byte[] frame(boolean reply,int offset,String text){
        var bytes=text.getBytes(UTF_8);
        var frame=Arrays.copyOf(ExampleFrames.ethernet()[reply?6:5],54+bytes.length);
        ByteBuffer.wrap(frame).putShort(16,(short)(40+bytes.length)).putInt(38,(reply?5001:1001)+offset);
        System.arraycopy(bytes,0,frame,54,bytes.length);
        return frame;
    }

    public static void main(String[] args)throws Exception{
        if(args.length!=1)throw new IllegalArgumentException("Fresh scratch directory");
        var root=Files.createDirectory(Path.of(args[0]));
        var capture=root.resolve("generated.pcap");
        String body="probe=42";
        String json="{\"probe\":42}";
        String outgoing="POST /login HTTP/1.1\r\nHost: api.game.example\r\nContent-Type: application/x-www-form-urlencoded\r\n"
                +"Content-Length: "+body.length()+"\r\n\r\n"+body;
        String incoming="HTTP/1.1 200 OK\r\nContent-Type: application/json; charset=UTF-8\r\n"
                +"Connection: keep-alive\r\nContent-Length: "+json.length()+"\r\n\r\n"+json;
        try(var writer=new PcapWriter(Files.newOutputStream(capture,StandardOpenOption.CREATE_NEW),false)){
            var link=new Wire.Link(0,0,1,65535,6,0,"","");
            writer.link(link);
            long now=1700000000000000L;
            for(var side:new boolean[]{false,true}){
                String text=side?incoming:outgoing;
                for(int start=0;start<text.length();start+=19){
                    var packet=frame(side,start,text.substring(start,Math.min(text.length(),start+19)));
                    writer.packet(new Wire.Packet(link,now++,packet.length,-1,packet));
                }
            }
        }
        try(var store=new ProjectStore(root.resolve("workspace"))){
            var project=store.create("Generated transport","");
            try(var service=new CaptureService(store,project)){
                var result=service.file(capture,true).await();
                var source=new InspectionService.Source(true,result.id());
                var page=new AutoMessages(store,project,source).page(false,0);
                var rows=page.rows();
                if(rows.size()!=2 || page.stats().gaps()!=0 || page.stats().conflicts()!=0
                        || rows.stream().anyMatch(r->!r.category().equals("READABLE") || !r.stage().equals("REASSEMBLED"))
                        || !rows.getFirst().content().contains(body) || !rows.getLast().format().contains("JSON")
                        || !rows.getLast().content().contains("42") || rows.getFirst().size()!=outgoing.length()
                        || rows.getLast().size()!=incoming.length())throw new AssertionError("HTTP evidence");
                System.out.printf("PASS synthetic only. %d pieces, %d HTTP bytes, visible test form and JSON reply, two directions%n",
                        result.stored(),incoming.length()+outgoing.length());
            }
        }
    }
}
