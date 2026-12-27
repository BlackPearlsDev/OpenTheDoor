package openthedoor.storage;

import com.google.gson.Gson;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipFile;
import openthedoor.android.AndroidDevices.*;
import openthedoor.android.AndroidResolver;
import openthedoor.discovery.*;
import openthedoor.discovery.Discovery.Options;
import openthedoor.discovery.decode.ExampleFrames;
import openthedoor.discovery.pcap.PcapWriter;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class ApplicationEvidenceTest {
    private static final String PKG="org.example.canary";
    private static final Device DEVICE=new Device("lab-01","Private device","device","7.1.2",25,
            new App(Presence.INSTALLED,"1.0",1,10606,false),new App(Presence.INSTALLED,"2.0.5",98,10607,false));
    @TempDir Path temp;

    private static byte[] extended(byte[] source,int uid,String label){
        int length=14+Short.toUnsignedInt(java.nio.ByteBuffer.wrap(source).getShort(16));
        var bytes=Arrays.copyOf(source,((length+3)&~3)+32);
        Arrays.fill(bytes,0,12,(byte)0);
        int address=java.nio.ByteBuffer.wrap(source).getInt(26)==0xc000020a?26:30;
        var data=java.nio.ByteBuffer.wrap(bytes);
        data.putInt(address,0x0ad7ad01);
        data.position(bytes.length-32);
        data.putInt(0x01072021).putInt(uid).put(label.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var crc=new java.util.zip.CRC32();
        crc.update(bytes,0,bytes.length-4);
        data.putInt(bytes.length-4,Integer.reverseBytes((int)crc.getValue()));
        return bytes;
    }

    private static AndroidPcap.WithResolver feed(int count)throws IOException{
        var output=new ByteArrayOutputStream();
        try(var writer=new PcapWriter(output,false)){
            var link=new Wire.Link(0,0,1,65535,6,0,"","");
            writer.link(link);
            var input=ExampleFrames.ethernet();
            for(int i=0;i<count;i++){
                var bytes=extended(input[i<10?i:i%2],i==10?-1:i==11?10608:10606,
                        i==10?"":i==11?"Foreign":"Lab Name");
                writer.packet(new Wire.Packet(link,1700000000000000L+i,bytes.length,-1,bytes));
            }
        }
        return new AndroidPcap.WithResolver(){
            public InputStream call(){return new ByteArrayInputStream(output.toByteArray());}
            public AndroidResolver resolver(){return AndroidResolver.forDevice(DEVICE,PKG);}
        };
    }

    private static InspectionService.Source observe(ProjectStore store,Project project,int n,boolean raw)throws Exception{
        try(var capture=new CaptureService(store,project)){
            var options=new Options(raw,false,65535,20,1<<20,65536);
            var p=capture.android(DEVICE.pseudonym(),PKG,options,feed(n)).await();
            assertEquals(n-1,p.stored());
            assertEquals(1,p.rejected());
            return new InspectionService.Source(true,p.id());
        }
    }

    @Test void countsSurviveReopeningEvenWithoutRawStorage()throws Exception{
        InspectionService.Source source;
        String id;
        try(var store=new ProjectStore(temp)){
            var project=store.create("Counts","");
            id=project.id();
            source=observe(store,project,12,false);
        }
        try(var store=new ProjectStore(temp);var service=new CaptureService(store,store.open(id))){
            var r=service.data().diagnostics(source.id(),null);
            assertFalse(r.historic());
            assertFalse(r.active());
            for(var key:List.of("delivered","VALID"))assertEquals(12,r.count(key),key);
            for(var key:List.of("accepted","stored","identities"))assertEquals(11,r.count(key),key);
            for(var key:List.of("FOREIGN","OTHER_APP_RANGE","rejected","UID_MINUS_ONE","LABEL_EMPTY"))assertEquals(1,r.count(key),key);
            for(var key:List.of("MATCH","owners","QUEUED_OWNER"))assertEquals(10,r.count(key),key);
            assertFalse(r.counts().containsKey("dropped"));
        }
    }

    @Test void liveFailureReasonsPreserveIntegrityAndDoNotTrustTheFilter(){
        var counts=new CaptureDiagnostics.Counter();
        var link=new Wire.Link(0,0,1,65535,6,0,"","");
        var original=ExampleFrames.ethernet()[5];
        var bytes=extended(original,10606,"Lab");
        var resolver=AndroidResolver.forDevice(DEVICE,PKG);
        var frames=List.of(original,Arrays.copyOf(bytes,bytes.length-4),bytes);
        bytes[bytes.length-1]^=1;
        for(int i=0;i<frames.size();i++){
            var frame=frames.get(i);
            var app=ApplicationEvidence.fromLive(new Wire.Packet(link,0L,frame.length,-1,frame),resolver,counts);
            assertEquals("UNKNOWN",app.confidence());
            assertEquals(List.of("MISSING","SHORT","INVALID").get(i),app.explanation());
        }
        var stats=counts.snapshot(resolver,new AndroidPcap(()->InputStream.nullInputStream()));
        for(String k:List.of("MISSING","SHORT","INVALID"))assertEquals(1L,stats.get(k),k);
        assertFalse(stats.containsKey("MATCH"));
    }

    @Test void ownerSurvivesReopeningAndDoesNotReverseOnReply()throws Exception{
        InspectionService.Source source;
        String id;
        try(var store=new ProjectStore(temp)){
            var p=store.create("Lab","");
            id=p.id();
            source=observe(store,p,12,true);
        }
        try(var store=new ProjectStore(temp)){
            var p=store.open(id);
            var inspector=new InspectionService(store,p);
            var bytes=inspector.frameBytes(inspector.entry(source,6)).content();
            assertArrayEquals(extended(ExampleFrames.ethernet()[5],10606,"Lab Name"),bytes);
            var rows=new AutoMessages(store,p,source).refresh(false);
            var get=rows.stream().filter(r->r.seq()==6).findFirst().orElseThrow();
            var reply=rows.stream().filter(r->r.seq()==7).findFirst().orElseThrow();
            assertEquals("SENT",get.direction());
            assertEquals("RECEIVED",reply.direction());
            assertEquals("api.game.example:80",reply.destination());
            assertEquals("HTTP",reply.serverOrigin());
            assertEquals(get.destination(),reply.destination());
            assertEquals(reply.targetEndpoint(),get.sourceEndpoint());
            assertTrue(reply.identity().sameOwner(get.identity()));
            assertEquals("Lab Name",reply.identity().display());
            assertEquals("GAME",reply.identity().group());
            assertEquals(PKG,reply.identity().packageName());
            assertEquals("1.0",reply.identity().version());
            assertEquals(10606,reply.identity().uid());
            assertEquals("GET / HTTP/1.1\r\nHost: api.game.example\r\n\r\n".length(),get.size());
            assertEquals("UNKNOWN",rows.getLast().identity().group());
            assertEquals("",rows.getLast().identity().display());
            assertFalse(rows.stream().anyMatch(r->r.identity().uid()==10608));
        }
    }

    @Test void privateIdentityIndependentOfBodyAndCursorDoesNotRepeat()throws Exception{
        try(var store=new ProjectStore(temp)){
            var p=store.create("Lab","");
            var source=observe(store,p,532,false);
            var auto=new AutoMessages(store,p,source);
            var current=auto.page(false,0);
            assertTrue(current.earlier());
            assertEquals(512,current.rows().size());
            var previous=auto.page(false,current.oldest());
            assertFalse(previous.earlier());
            assertEquals(1,previous.oldest());
            assertEquals(current.oldest()-1,previous.newest());
            assertEquals("Lab Name",previous.rows().getFirst().identity().display());
            var inspector=new InspectionService(store,p);
            assertThrows(IOException.class,()->inspector.frameBytes(inspector.entry(source,1)));
            assertThrows(IllegalArgumentException.class,()->auto.page(false,-1));
        }
    }

    @Test void sharingPrivateValuesNeedsASeparateOptIn()throws Exception{
        try(var store=new ProjectStore(temp.resolve("workspace"))){
            var p=store.create("Lab","");
            var rows=new AutoMessages(store,p,observe(store,p,12,true)).refresh(true);
            var row=rows.stream().filter(r->r.seq()==6).findFirst().orElseThrow();
            assertEquals("READABLE",row.category());
            for(boolean optIn:List.of(false,true)){
                var zip=temp.resolve(optIn+".zip");
                SimpleExport.write(zip,null,rows,List.of(row),false,optIn);
                try(var z=new ZipFile(zip.toFile())){
                    assertEquals(optIn,z.getEntry("PRIVATE_MESSAGES.json")!=null);
                    for(var item:Collections.list(z.entries())){
                        var text=new String(z.getInputStream(item).readAllBytes(),UTF_8);
                        assertFalse(text.contains(PKG) || text.contains("Lab Name") || text.contains("Private device"));
                        if(item.getName().equals("PRIVATE_MESSAGES.json"))assertTrue(text.contains("api.game.example"));
                        else assertFalse(text.contains("api.game.example") || text.contains("10.215.173.1"));
                        if(item.getName().equals("APPLICATIONS.json"))assertTrue(text.contains("PCAPDROID_UID"));
                    }
                    assertNotNull(z.getEntry("RECONSTRUCTION.json"));
                }
            }
        }
    }

    @Test void competingHttpAuthoritiesDoNotLabelTheEntireStream(){
        var first="GET / HTTP/1.1\r\nHost: api.example\r\n\r\n";
        var second="GET / HTTP/1.1\r\nhOST: cdn.example\r\n\r\n";
        assertEquals("api.example",openthedoor.discovery.decode.ServerHint.parse(first.getBytes(UTF_8),true).host());
        assertTrue(openthedoor.discovery.decode.ServerHint.parse((first+second).getBytes(UTF_8),true).host().isBlank());
    }

    @Test void suppliedLogIsStrictBoundedAndExact()throws Exception{
        var row=new AutoMessages.Row(12,1,null,"SENT","","JSON","READABLE",2,"","{}","DECODED");
        var file=temp.resolve("custom.jsonl");
        var entry=new Gson().toJson(Map.of("seq",12,"format","JSON","content","{}"));
        assertEquals(ClientLog.Result.MATCH,ClientLog.compare(Files.writeString(file,entry),row));
        assertEquals(ClientLog.Result.DIFFERENT,ClientLog.compare(Files.writeString(file,entry.replace("{}","[]")),row));
        assertEquals(ClientLog.Result.ABSENT,ClientLog.compare(Files.writeString(file,entry.replace("12","22")),row));
        for(var invalid:List.of(entry+"\n"+entry,entry+entry,"{}"," ".repeat(1<<20)+entry,
                entry.replaceFirst("\\{","{\"seq\":12,")))
            assertEquals(ClientLog.Result.INVALID,ClientLog.compare(Files.writeString(file,invalid),row));
    }
}
