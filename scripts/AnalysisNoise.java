import openthedoor.scan.*;
import java.util.*;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicLong;

/** Deterministic background noise with one labelled suffix. No external files required. */
public class AnalysisNoise {
    public static void main(String[] args) throws Exception {
        Path input=Files.createTempFile("analysis-noise-",".bin");
        try {
            int mib=32;
            var random=new Random(311L);
            byte[] block=new byte[32768];
            try(var out=Files.newOutputStream(input)) {
                for(int i=0;i<32*mib;i++){random.nextBytes(block);out.write(block);}
                out.write(new byte[8]);
                out.write("https://late.example.org/api/service\0".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            }
            AtomicLong heap=new AtomicLong();
            var vm=Runtime.getRuntime();
            long start=System.nanoTime();
            var data=new UniversalAnalyzer().analyze(input,Analysis.Options.DEFAULT,n->
                    heap.accumulateAndGet(vm.totalMemory()-vm.freeMemory(),Math::max));
            boolean end=data.facts().stream().anyMatch(f->f.kind().equals("ENDPOINT")
                    && f.value().equals("https://late.example.org/api/service") && f.offset()==(mib<<20)+8);
            long count=data.facts().stream().filter(f->f.kind().equals("STRING")).count();
            long fp=data.endpoints().stream().filter(e->!e.value().equals("https://late.example.org/api/service")
                    && !e.value().equals("late.example.org")).count();
            long weak=data.endpoints().stream().filter(e->e.reason().equals("SHORT_LITERAL")).count();
            long visible=fp-weak;
            System.out.println("SHORT_LITERAL="+weak+" visible_FP="+visible);
            System.out.printf(Locale.ROOT,"NOISE bytes=%d elapsed_ms=%.2f peak_at_read=%d strings=%d limited=%s FP=%d suffix=%s sha=%s%n",
                    data.expandedBytes(),(System.nanoTime()-start)/1e6,heap.get(),count,data.limited(),fp,end,data.sha256());
            if (!end) throw new AssertionError("Suffix missed");
        } finally {Files.delete(input);}
    }
}
