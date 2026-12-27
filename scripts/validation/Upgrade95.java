package openthedoor.storage;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import openthedoor.android.*;
import openthedoor.discovery.*;
import openthedoor.discovery.decode.ExampleFrames;
import openthedoor.discovery.pcap.PcapWriter;

/** Compare the same synthetic dev.9.4 Android session before and after the schema 12 migration. */
public final class Upgrade95 {
    private static final String PKG="org.openthedoor.lab.game";

    private static void create(ProjectStore store)throws Exception{
        var output=new ByteArrayOutputStream();
        try(var writer=new PcapWriter(output,false)){
            var link=new Wire.Link(0,0,1,32768,6,0,"","");
            writer.link(link);
            var input=ExampleFrames.ethernet();
            for(int i=0;i<12;i++){
                var bytes=LabProvider.record(input[i%10],i==10?-1:i==11?10608:10606,i==10?"":"Game");
                writer.packet(new Wire.Packet(link,1700000000000000L+i,bytes.length,-1,bytes));
            }
        }
        try(var provider=new LabProvider();var service=new CaptureService(store,store.create("Schema test",""))){
            provider.absent=false;
            var target=provider.inventory(PKG).devices().getFirst();
            var job=service.android(target.pseudonym(),PKG,new Discovery.Options(true,false,65535,20,1<<20,65536),
                    new AndroidPcap.WithResolver(){
                        public AndroidResolver resolver(){return AndroidResolver.forDevice(target,PKG);}
                        public InputStream call(){return new ByteArrayInputStream(output.toByteArray());}
                    });
            var p=job.await();
            if(p.stored()!=11 || p.rejected()!=1)throw new AssertionError("counts");
        }
    }

    public static void main(String[] args)throws Exception{
        if(args.length!=2 || !Set.of("create","verify").contains(args[0]))throw new IllegalArgumentException();
        boolean before=args[0].equals("create");
        var root=Path.of(args[1]);
        if(before)Files.createDirectory(root);
        else if(!Files.isRegularFile(root.resolve("generated")))throw new IllegalStateException("Use generated data");
        try(var store=new ProjectStore(root)){
            if(before)create(store);
            var p=store.list().getFirst();
            if(!store.integrity(p))throw new AssertionError("integrity");
            try(var service=new CaptureService(store,p);var db=store.connect(p)){
                if(Database.number(db,"PRAGMA user_version")!=(before?11:12))throw new AssertionError("schema");
                var run=service.data().history().getFirst().progress();
                var source=new InspectionService.Source(true,run.id());
                var rows=new AutoMessages(store,p,source).refresh(false);
                if(rows.size()!=5 || rows.stream().filter(r->r.identity().display().equals("Game")).count()!=4)
                    throw new AssertionError("projection");
                if(before)Files.createFile(root.resolve("generated"));
                else {
                    if(Database.number(db,"SELECT count(*) FROM capture_diagnostics")!=0)throw new AssertionError("backfill");
                    var r=service.data().diagnostics(run.id(),null);
                    if(!r.historic() || r.count("VALID")!=11 || r.count("MATCH")!=10 || r.count("UID_MINUS_ONE")!=1
                            || r.count("excluded")!=1 || r.count("rejected")!=1 || r.count("stored")!=11)
                        throw new AssertionError("historical diagnostic");
                    try(var backups=Files.list(root.resolve("backups"))){
                        if(backups.filter(b->b.getFileName().toString().contains("-before-v12-")).count()!=1)
                            throw new AssertionError("backup");
                    }
                }
            }
        }
        System.out.println(before?"PASS generated schema 11":"PASS schema 11 to 12, 1 backup, 11 saved, 4 named rows, 1 unknown, no invented diagnostics");
    }
}
