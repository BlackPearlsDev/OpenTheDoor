import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import openthedoor.storage.*;
import openthedoor.lab.*;
import static openthedoor.lab.Protocol.*;

public class BenchProfiles {
    private static void require(boolean valid){if(!valid)throw new AssertionError();}
    private static long heap(){return Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory();}
    private static void line(String task,int count,long start,long peak){
        double seconds=(System.nanoTime()-start)/1e9;
        System.out.printf(Locale.ROOT,"%s,%d,%.6f,%.2f,%d,0%n",task,count,seconds,count/seconds,peak);
    }
    public static void main(String[] args)throws Exception{
        Path root=Files.createDirectory(Path.of(args[0]));
        try(var store=new ProjectStore(root.resolve("workspace"))){
            var lab=new LabService(store,store.create("Orbite",""));
            var p=lab.installDemo();var samples=lab.db.samples(p.id());
            var bench=new LabWorkbench(lab);
            var first=bench.run(p,1,samples,"A","B",()->false,n->{});
            System.out.println(first.report().decision()+" "+LabWorkbench.totals(first.report()));
            for(var o:first.report().outcomes())System.out.println(o.sample()+" "+o.status()+" +"+o.remaining());
            require(first.report().decision().equals("VALIDATED_ON_CORPUS")&&first.sequence().size()==10);
            String json=ProfileJson.write(p);
            long start=System.nanoTime(),peak=0;
            for(int i=0;i<1000;i++){
                require(ProfileJson.parse(json).equals(p));peak=Math.max(peak,heap());
            }
            line("parse",1000,start,peak);
            start=System.nanoTime();peak=0;
            for(int i=0;i<50;i++){
                var test=bench.run(p,1,samples,"A","B",()->false,n->{});
                require(test.report().outcomes().equals(first.report().outcomes())&&test.report().diff().equals(first.report().diff()));
                peak=Math.max(peak,heap());
            }
            line("compare+persist",50,start,peak);
            start=System.nanoTime();peak=0;
            for(int i=0;i<50;i++){
                Path zip=root.resolve(i+".zip");
                LabFiles.write(zip,"ZIP",p,samples);
                var bundle=LabFiles.readArchive(zip);
                require(bundle.profile().equals(p)&&bundle.samples().size()==samples.size());
                for(int n=0;n<samples.size();n++)require(Arrays.equals(samples.get(n).fixture(),bundle.samples().get(n).fixture()));
                peak=Math.max(peak,heap());
            }
            line("zip-export+import",50,start,peak);
            start=System.nanoTime();
            for(int i=0;i<100;i++){
                try{bench.run(p,1,samples,"","",()->true,n->{});throw new AssertionError();}
                catch(CancellationException expected){}
            }
            line("cancel-before",100,start,heap());
            require(lab.db.history(p.id()).size()==51);
        }
    }
}
