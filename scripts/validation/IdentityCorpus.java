package openthedoor.discovery.decode;

import java.nio.file.*;
import java.util.*;
import openthedoor.discovery.*;
import openthedoor.discovery.pcap.PcapWriter;
import openthedoor.storage.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Compile once against 00.9.3. Only generated evidence in a new directory. No ADB or network. */
public final class IdentityCorpus {
    private static byte[] extended(byte[] source,int uid,String label){
        int length=14+Short.toUnsignedInt(java.nio.ByteBuffer.wrap(source).getShort(16));
        var bytes=Arrays.copyOf(source,((length+3)&~3)+32);
        Arrays.fill(bytes,0,12,(byte)0);
        var data=java.nio.ByteBuffer.wrap(bytes);
        data.position(bytes.length-32);
        data.putInt(0x01072021).putInt(uid).put(label.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var crc=new java.util.zip.CRC32();
        crc.update(bytes,0,bytes.length-4);
        data.putInt(bytes.length-4,Integer.reverseBytes((int)crc.getValue()));
        return bytes;
    }

    private static void create(Path path)throws Exception{
        var data=new ArrayList<>(Arrays.asList(ExampleFrames.ethernet()));
        var score=HexFormat.of().parseHex("81a573636f72652a");
        data.add(ExampleFrames.tcp(52101,6300,false,2000,0,24,score));
        var json="\f{\"score\":42}\f{\"score\":43}".getBytes(UTF_8);
        var first=ExampleFrames.tcp(52102,6300,false,5000,0,24,Arrays.copyOf(json,8));
        data.add(first);
        data.add(first.clone());
        data.add(ExampleFrames.tcp(52102,6300,false,5008,0,24,Arrays.copyOfRange(json,8,json.length)));
        var link=new Wire.Link(0,0,1,65535,6,0,"","");
        try(var writer=new PcapWriter(Files.newOutputStream(path,StandardOpenOption.CREATE_NEW),false)){
            writer.link(link);
            int i=0;
            for(var f:data){
                var b=extended(f,10606,"Lab Name");
                writer.packet(new Wire.Packet(link,1700000000000000L+i++,b.length,-1,b));
            }
        }
    }

    private static void verifyMigration(Path root)throws Exception{
        var previous=root.resolve("before");
        try(var store=new ProjectStore(previous)){
            var project=store.list().getFirst();
            try(var service=new CaptureService(store,project);
                var backups=Files.list(previous.resolve("backups"))){
                if(!store.integrity(project) || backups.filter(p->p.getFileName().toString().contains("-before-v12-")).count()!=1)
                    throw new AssertionError("Migration or backup");
                var run=service.data().history().getFirst().progress();
                if(run.stored()!=14)throw new AssertionError("Capture lost");
                var source=new InspectionService.Source(true,run.id());
                var rows=new AutoMessages(store,project,source).refresh(false);
                if(rows.size()!=7)throw new AssertionError("Projection");
                for(var row:rows){
                    var id=row.getClass().getMethod("identity").invoke(row);
                    if(!id.getClass().getMethod("origin").invoke(id).equals("UNKNOWN"))
                        throw new AssertionError("Invented historical identity");
                }
                System.out.println("PASS dev.9.3 migration 10 to 12, 1 backup, 14 retained packets, 7 interpreted rows, 0 fabricated names");
            }
        }
    }

    public static void main(String[] args)throws Exception{
        if(args.length!=2 || !Set.of("--baseline","--verify").contains(args[0]))throw new IllegalArgumentException();
        boolean current=args[0].equals("--verify");
        Path root=Path.of(args[1]), file=root.resolve("generated.pcap");
        if(!current)create(file);
        else verifyMigration(root);
        try(var store=new ProjectStore(Files.createDirectory(root.resolve(current?"after":"before")))){
            var project=store.create("Reference","");
            try(var service=new CaptureService(store,project)){
                var result=service.file(file,true).await();
                if(result.stored()!=14 || result.rejected()!=0)throw new AssertionError(result.state());
                var source=new InspectionService.Source(true,result.id());
                var rows=new AutoMessages(store,project,source).refresh(false);
                var labels=new TreeMap<String,Integer>();
                int named=0;
                for(var row:rows){
                    labels.merge(row.format(),1,Integer::sum);
                    if(current){
                        Object id=row.getClass().getMethod("identity").invoke(row);
                        if(id.getClass().getMethod("display").invoke(id).equals("Lab Name") &&
                                id.getClass().getMethod("confidence").invoke(id).equals("LOW"))named++;
                    }
                    System.out.println(row.seq()+" "+row.direction()+" "+row.destination()+" "+row.format()+" "+row.note());
                }
                System.out.println("packets="+result.stored()+" rows="+rows.size()+" labels="+labels+" lowConfidenceNames="+named);
                if(current && (named!=rows.size() || !labels.equals(Map.of("MSGPACK",1,"JSON",2,"HTTP",2,"DNS",2))
                    || rows.stream().noneMatch(r->r.seq()==7 && r.destination().equals("api.game.example:80"))))
                    throw new AssertionError("Unexpected offline evidence");
            }
        }
    }
}
