package openthedoor.lab;

import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.io.*;
import java.util.zip.GZIPOutputStream;
import java.nio.charset.StandardCharsets;
import openthedoor.storage.*;
import openthedoor.storage.InspectionService.*;
import static openthedoor.lab.Protocol.*;

/** Receives a private, already persisted selection or a synthetic sample. No socket access. */
public final class LabService {
    public static final String ENGINE="lab/1.0";
    private final ProjectStore store;
    private final Project project;
    public final LabStore db;
    private final InspectionService inspection;
    private final InspectionBook book;

    public LabService(ProjectStore store,Project project){
        this.store=store;this.project=project;
        db=new LabStore(store,project);
        inspection=new InspectionService(store,project);
        book=new InspectionBook(inspection);
    }
    public static Profile blank(){
        return new Profile(FORMAT,UUID.randomUUID().toString(),"Protocol","","Local",1,"ANY",Framing.single(),
                List.of(new Message("Message","","BOTH",List.of(Field.of("data","BYTES")))),List.of());
    }

    private static Field scalar(String name,String type,String order,String from,String constant){
        return new Field(name,type,-1,-1,order,from,"",1,"",constant,"","","",0,Map.of(),"",List.of());
    }
    public static Profile demo(){
        return new Profile(FORMAT,UUID.randomUUID().toString(),"Orbite","OTD • 01 / 02","OpenTheDoor",1,"TCP",
            new Framing("LENGTH",0,0,2,"BE",0,false,3,4096,""),
            List.of(new Message("Beacon","1","BOTH",List.of(scalar("kind","UINT8","BE","","1"),
                scalar("level","UINT16","LE","",""),Field.of("nameLength","UINT8"),scalar("name","UTF8","BE","nameLength","")))), List.of());
    }
    public static Profile second(Profile p){
        var messages=new ArrayList<>(p.messages());
        messages.add(new Message("Orbit","2","BOTH",List.of(scalar("kind","UINT8","BE","","2"),Field.of("radius","UINT32"))));
        return new Profile(FORMAT,p.id(),p.name(),p.description(),p.author(),p.version(),p.transport(),p.framing(),messages,p.pipeline());
    }
    public static List<Sample> fixtures(){
        var out=new ArrayList<Sample>();
        class Fixture {
            void add(String name,String group,String sequence,String direction,String integrity,String hex){
                out.add(new Sample(0,name,group,sequence,direction,1700000000000L+out.size()*125L,integrity,null,HexFormat.of().parseHex(hex)));
            }
        }
        var add=new Fixture();
        // These literal vectors are independent of the encoder.
        add.add("Nova","DEVELOPMENT","I","A","COMPLETE","0008011100044e6f7661");
        add.add("Orbit 42","DEVELOPMENT","I","B","COMPLETE","0005020000002a");
        add.add("Véga","VALIDATION","II","A","COMPLETE","00090101010556c3a96761");
        add.add("Orbit 256","VALIDATION","II","B","COMPLETE","00050200000100");
        var chunks=List.of(new LabFraming.Fragment(0,new byte[]{0},false),
             new LabFraming.Fragment(1,HexFormat.of().parseHex("0801110004"),false),
             new LabFraming.Fragment(6,HexFormat.of().parseHex("4e6f76610005020000002a"),false));
        var split=LabFraming.splitFragments(demo().framing(),chunks,()->false);
        if(split.parts().size()!=2||split.remaining()!=0)throw new IllegalStateException("FRAGMENTS");
        var data=new ByteArrayOutputStream();
        chunks.forEach(c->data.writeBytes(c.bytes()));
        add.add("1 + 5 + 11","DEVELOPMENT","III","A","FRAGMENTED",HexFormat.of().formatHex(data.toByteArray()));
        add.add("…","INCOMPATIBLE","III","B","INCOMPLETE","00080111");
        add.add("0xFF","COUNTEREXAMPLE","IV","B","COMPLETE","0001ff");
        add.add("0xFFFF","INCOMPATIBLE","IV","A","COMPLETE","ffff01");
        var zip=new ByteArrayOutputStream();
        try(var gzip=new GZIPOutputStream(zip)){gzip.write("{\"level\":17}".getBytes(StandardCharsets.UTF_8));}
        catch(IOException e){throw new UncheckedIOException(e);}
        add.add("GZIP → JSON","INCOMPATIBLE","V","A","COMPLETE",HexFormat.of().formatHex(zip.toByteArray()));
        return List.copyOf(out);
    }
    public Profile installDemo(){
        var v1=db.create(demo(),fixtures());
        return db.save(second(v1));
    }

    public Sample selection(Slice s,BooleanSupplier cancel)throws Exception{
        if(s.length()==0)throw new IOException("EMPTY");
        String integrity="COMPLETE";
        long at=-1;
        InspectionBook.Anchor anchor;
        if(s.stream()){
            try(var engine=inspection.follow(s.source(),s.flow(),cancel,n->{})){
                var summary=engine.summary(s.reverse());
                integrity=switch(summary.state()){
                    case "CONTIGUOUS"->"COMPLETE";
                    case "CONFLICTING"->"CONFLICT";
                    default->"PARTIAL";
                };
                byte[] data=engine.read(s.reverse(),s.offset(),s.length());
                if(data.length!=s.length())throw new IOException("GAP");
                anchor=new InspectionBook.Anchor(s,InspectionService.proof(data));
            }
        }else{
            var e=inspection.entry(s.source(),s.seq());
            if(e.at()!=null)at=e.at();
            if(Set.of("TRUNCATED","INVALID","INCOMPLETE","PARTIAL").contains(e.status()))integrity=e.status();
            if(Set.of("TLS","QUIC","DTLS").contains(e.protocol()))integrity="ENCRYPTED";
            anchor=book.anchor(s,cancel);
        }
        if(LabLinks.encrypted(store,project,s))integrity="ENCRYPTED";
        return new Sample(0,"#"+(s.stream()?s.flow():s.seq())+" @"+s.offset()+" +"+s.length(),"DEVELOPMENT",
                key(s.source())+"/"+s.flow(),s.reverse()?"B":"A",at,integrity,anchor,null);
    }

    public byte[] bytes(Sample sample,BooleanSupplier cancel)throws Exception{
        check(cancel);
        return sample.anchor()==null?sample.fixture():book.verify(sample.anchor(),cancel);
    }

    public static byte[] encode(Profile profile,String message,Map<String,String> values,BooleanSupplier cancel){
        check(cancel);
        if(!profile.pipeline().isEmpty())throw new IllegalArgumentException("NON_INVERTIBLE");
        return LabFraming.wrap(profile.framing(),LabCodec.encode(profile,message,values,cancel));
    }

    static void check(BooleanSupplier cancel){
        if(cancel.getAsBoolean()||Thread.currentThread().isInterrupted())throw new CancellationException();
    }

    public static Trial decode(Profile profile,String message,String direction,byte[] source,String integrity,BooleanSupplier cancel){
        check(cancel);
        ProfileJson.validate(profile);
        if(!Set.of("COMPLETE","FRAGMENTED","PARTIAL","INCOMPLETE","TRUNCATED","UNKNOWN").contains(integrity))
            return new Trial("UNSUPPORTED",List.of(),source.length,integrity);
        if(source.length>1048576)throw new IllegalArgumentException("LIMIT");
        long deadline=System.nanoTime()+10_000_000_000L;
        BooleanSupplier stop=()->cancel.getAsBoolean()||System.nanoTime()-deadline>=0;
        var frames=LabFraming.split(profile.framing(),source,stop);
        List<Readout> messages=new ArrayList<>();
        String status=frames.status();
        if(status.equals("SUCCESS")&&!Set.of("COMPLETE","FRAGMENTED").contains(integrity))status="PARTIAL";
        int volume=0,fields=0,end=0;
        for(var part:frames.parts()){
            check(stop);
            if(messages.size()>=1024||volume>=8*1048576||fields>=16384)
                return new Trial("LIMIT",messages,source.length-end,integrity);
            int start=part.bodyOffset(),length=part.bodyLength();
            Objects.checkFromIndexSize(start,length,source.length);
            var body=Arrays.copyOfRange(source,start,start+length);
            var derived=LabPipeline.run(profile.pipeline(),body,stop);
            for(var stage:derived.stages())volume+=stage.input().length+stage.output().length;
            var raw=derived.bytes();
            volume+=raw.length;
            var decode=derived.status().equals("SUCCESS")?LabCodec.decode(profile,message,direction,raw,stop):
                new Decoded(derived.status(),"",List.of(),0,length,List.of("PIPELINE"),List.of());
            fields+=decode.fields().size();
            messages.add(new Readout(decode.status(),part.offset(),part.length(),start,length,derived,decode));
            end=part.offset()+part.length();
            if(decode.status().equals("UNSUPPORTED")||!decode.status().equals("SUCCESS")&&status.equals("SUCCESS"))
                status=decode.status();
        }
        if(status.endsWith("_LIMIT"))status="LIMIT";
        if(messages.isEmpty()&&status.equals("SUCCESS"))status="INCOMPLETE";
        return new Trial(status,messages,frames.remaining(),integrity);
    }

    public static String key(Source src){return (src.capture()?"C/":"L/")+src.id();}
    public Map<String,String> targets(Slice s){
        var map=new LinkedHashMap<String,String>();
        if(s!=null){
            String key=key(s.source());
            if(s.flow()>0)map.put("FLOW",key+"/"+s.flow());
            map.put("SESSION",key);
            String listener=LabLinks.listener(store,project,s.source());
            if(!listener.isEmpty())map.put("LISTENER",listener);
        }
        map.put("PROJECT",project.id());
        return map;
    }
    private Profile resolve(Map<String,String> targets){
        var bindings=db.bindings();
        for(var target:targets.entrySet())for(var b:bindings)
            if(b.scope().equals(target.getKey())&&b.target().equals(target.getValue()))return db.get(b.profile(),b.version());
        return null;
    }
    public Profile associated(Slice range){return resolve(targets(range));}
    public Profile client(String listener){return resolve(Map.of("CLIENT",listener));}
    public record Association(String name,int version,String decision){}
    public Association association(Slice range){
        Profile p=associated(range);
        return p==null?null:new Association(p.name(),p.version(),db.decision(p.id(),p.version()));
    }
    public long annotate(Sample sample,Readout result,Value value,String text)throws Exception{
        if(sample.anchor()==null||!result.derived().stages().isEmpty()||!result.decoded().fields().contains(value)
                ||value.length()<=0)throw new IllegalArgumentException("SOURCE");
        var range=sample.anchor().range();
        var original=bytes(sample,()->false);
        Objects.checkFromIndexSize(value.offset(),value.length(),result.bodyLength());
        Objects.checkFromIndexSize(result.bodyOffset(),result.bodyLength(),original.length);
        if(!Arrays.equals(original,result.bodyOffset(),result.bodyOffset()+result.bodyLength(),
                result.derived().bytes(),0,result.bodyLength()))throw new IOException("STALE");
        var s=new Slice(range.source(),range.seq(),range.flow(),range.reverse(),range.stream(),
                range.offset()+result.bodyOffset()+value.offset(),value.length());
        return book.annotate(s,"FIELD","Local",value.path()+" · "+text,"UNKNOWN");
    }
}
