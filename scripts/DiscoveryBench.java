import java.io.*;
import java.util.*;
import java.nio.file.*;
import openthedoor.storage.*;
import openthedoor.discovery.*;
import openthedoor.discovery.Discovery.*;
import openthedoor.discovery.Wire.*;
import openthedoor.discovery.decode.ExampleFrames;
import openthedoor.discovery.pcap.PcapWriter;

/** Only generated data. Run in a new directory. No native capture. */
public class DiscoveryBench {
    static void check(boolean ok,Object info){if(!ok)throw new AssertionError(info);}
    static long heap(){var r=Runtime.getRuntime();return r.totalMemory()-r.freeMemory();}
    static void generate(Path file,int count,boolean ng)throws Exception{
        byte[] ack=ExampleFrames.ethernet()[4];
        try(var writer=new PcapWriter(Files.newOutputStream(file,StandardOpenOption.CREATE_NEW),ng)){
            for(int s=0;s<(ng?2:1);s++){
                var a=new Link(s,0,1,65535,6,0,"","");
                var b=new Link(s,1,1,65535,9,0,"","");
                writer.link(a);if(ng)writer.link(b);
                for(int i=0;i<count/(ng?2:1);i++){
                    var link=ng && i%2==1?b:a;
                    long time=(1700000000000000L+i*1000L)*(link==a?1:1000);
                    writer.packet(new Packet(link,time,ack.length,-1,ack));
                }
            }
        }
    }
    static void sample(Path root)throws Exception{
        try(var store=new ProjectStore(root.resolve("sample"));var service=new CaptureService(store,store.create("Sample",""))){
            var data=service.data();
            var progress=service.demo().await();
            System.out.println(progress);
            check(progress.stored()==10,progress);
            for(var view:View.values()){
                var rows=data.page(progress.id(),view,Filter.all(),0,100);
                if(Set.of(View.PACKETS,View.DNS,View.FLOWS).contains(view)){
                    var lines=new ArrayList<String>();
                    lines.add(String.join("\t",view.columns));
                    for(var row:rows)lines.add(String.join("\t",row.fields()));
                    Files.write(root.resolve(view.name().toLowerCase(Locale.ROOT)+".tsv"),lines);
                }
            }
            for(var format:List.of(Export.PCAP,Export.PCAPNG))
                data.export(progress.id(),format,root.resolve("demo."+format.name().toLowerCase(Locale.ROOT)),true);
        }
    }
    static void run(Path root,int n,boolean ng)throws Exception{
        String tag=n+(ng?".pcapng":".pcap");
        Path input=root.resolve(tag),output=root.resolve("copy-"+tag),home=root.resolve("workspace-"+tag);
        generate(input,n,ng);
        String project;
        Progress p;
        long ms,peak=heap(),disk;
        try(var store=new ProjectStore(home)){
            var local=store.create("Bench","");
            project=local.id();
            try(var service=new CaptureService(store,local)){
                long start=System.nanoTime();
                var job=service.file(input,false);
                while(job.progress().active()){peak=Math.max(peak,heap());Thread.sleep(10);}
                p=job.await();
                ms=(System.nanoTime()-start)/1000000;
                check(p.stored()==n && p.delivered()==n && p.accepted()==n && p.state().equals("COMPLETE") &&
                        p.incomplete()+p.rejected()+p.truncated()==0,p);
                check(service.data().summary(p.id()).interfaces()==(ng?4:1),p);
            }
            disk=Files.size(local.database());
        }
        try(var store=new ProjectStore(home)){
            var local=store.open(project);
            check(store.integrity(local),"integrity");
            try(var service=new CaptureService(store,local)){
                var data=service.data();
                check(data.summary(p.id()).progress().equals(p),p);
                check(data.page(p.id(),View.PACKETS,Filter.all(),n-1,1).getFirst().seq()==n,"page");
                data.export(p.id(),ng?Export.PCAPNG:Export.PCAP,output,true);
                check(Files.mismatch(input,output)==-1,"binary "+tag);
            }
        }
        System.out.printf(Locale.ROOT,"%s,%d,%.2f,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%s,PASS%n",
            tag,ms,1000.0*n/ms,peak,disk,Files.size(input),p.delivered(),p.accepted(),p.stored(),p.truncated(),
            p.rejected(),p.incomplete(),p.flows(),Objects.toString(p.dropped(),"UNKNOWN"));
    }
    public static void main(String[] args)throws Exception{
        var root=Files.createDirectory(Path.of(args[0]));
        sample(root);
        System.out.println("input,ms,packets_s,heap_peak,db_bytes,file_bytes,delivered,accepted,stored,truncated,rejected,incomplete,flows,drops,integrity");
        run(root,10000,false);run(root,10000,true);run(root,100000,false);run(root,1000000,false);
    }
}
