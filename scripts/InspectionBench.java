import java.nio.file.*;
import java.util.*;
import openthedoor.storage.*;
import openthedoor.discovery.Wire.*;
import openthedoor.discovery.Discovery.Options;
import openthedoor.discovery.pcap.PcapWriter;

/** End-to-end generated PCAPNG benchmark. Compile with StreamBench. Uses a new directory. */
public final class InspectionBench {
    private static double elapsed(long at){return (System.nanoTime()-at)/1e6;}
    private static void require(boolean success){if(!success)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        Locale.setDefault(Locale.ROOT);
        var root=Files.createDirectory(Path.of(args[0]));
        var home=root.resolve("workspace");var input=root.resolve("trial.pcapng");
        int count=100000;
        int split=(1<<20)/128;
        String hash=StreamBench.reference(count,0);
        String needle;
        var hex=HexFormat.of();
        needle=hex.formatHex(StreamBench.frame(0,split-1,24),174,182)
                +hex.formatHex(StreamBench.frame(0,split,24),54,62);
        try(var writer=new PcapWriter(Files.newOutputStream(input),true)){
            var link=new Link(0,0,1,65535,6,0,"","");
            writer.link(link);
            long time=1_700_000_000_000_000L;
            for(int i=-1;i<=count;i++){
                int part=i>=0&&i<count&&(i%256<2)?i^1:i;
                byte[] data=StreamBench.frame(0,Math.max(0,part),i<0?2:i==count?17:24);
                writer.packet(new Packet(link,time++,data.length,-1,data));
            }
        }
        String id;
        var peak=new java.util.concurrent.atomic.AtomicLong();
        Thread sampler=Thread.ofPlatform().daemon().start(()->{
            var vm=Runtime.getRuntime();
            try{while(true){peak.accumulateAndGet(vm.totalMemory()-vm.freeMemory(),Math::max);Thread.sleep(10);}}
            catch(InterruptedException end){Thread.currentThread().interrupt();}
        });
        try(var store=new ProjectStore(home)){
            var project=store.create("fixture","");id=project.id();
            var data=new DiscoveryStore(store,project);
            long at=System.nanoTime();
            var progress=data.start("FILE",input,"","",Options.file(false),"").await();
            System.out.printf("import_ms=%.2f frames=%d flows=%d state=%s%n",elapsed(at),progress.stored(),progress.flows(),progress.state());
            require(progress.stored()==count+2&&progress.flows()==1&&progress.rejected()+progress.incomplete()==0);
            var source=new InspectionService.Source(true,progress.id());
            var inspect=new InspectionService(store,project);
            at=System.nanoTime();
            try(var stream=inspect.follow(source,1,()->false,n->{})){
                System.out.printf("follow_ms=%.2f unique=%d cache=%d state=%s%n",elapsed(at),stream.summary(false).unique(),
                    stream.cacheBytes(),stream.summary(false).state());
                require(hash.equals(StreamBench.actual(stream,count)));
                require(stream.summary(false).state().equals("CONTIGUOUS"));
            }
            at=System.nanoTime();
            var search=new InspectionSearch(inspect,"HEX",needle,10);
            var result=search.stream(source,1,false,"",()->false,n->{});
            System.out.printf("search_with_follow_ms=%.2f matches=%d%n",elapsed(at),result.matches().size());
            require(result.matches().size()==1&&result.matches().getFirst().range().offset()==1048568L);
            require(search.packets(source,InspectionSearch.Filter.all(),()->false,n->{}).matches().isEmpty());
            new InspectionBook(inspect).annotate(result.matches().getFirst().range(),"RANGE","bench","marker","POSSIBLE");
        }
        long at=System.nanoTime();
        try(var store=new ProjectStore(home)){
            var project=store.open(id);
            var book=new InspectionBook(new InspectionService(store,project));
            var note=book.notes().getFirst();
            double reopen=elapsed(at);
            require(hex.formatHex(book.verify(note.anchor(),()->false)).equals(needle));
            System.out.printf("reopen_ms=%.2f reopen_and_verify_ms=%.2f db=%d heap=%d sha256=%s%n",
                    reopen,elapsed(at),Files.size(project.database()),peak.get(),hash);
            require(store.integrity(project));
        }
        sampler.interrupt();
        System.out.println("PASS");
    }
}
