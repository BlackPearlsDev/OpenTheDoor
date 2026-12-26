import java.io.*;
import java.util.*;
import java.util.function.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.zip.GZIPOutputStream;
import static java.nio.charset.StandardCharsets.UTF_8;
import static openthedoor.inspection.binary.BinaryTools.*;

/** Deterministic local checks on byte windows. No capture, application or external input. */
public class BinaryBench {
    static final Random random=new Random(7007);
    static final Runtime runtime=Runtime.getRuntime();
    static final AtomicLong peak=new AtomicLong();
    static void sample(){peak.accumulateAndGet(runtime.totalMemory()-runtime.freeMemory(),Math::max);}
    static void require(boolean good){if(!good)throw new AssertionError();}
    static byte[] random(int n){
        var bytes=new byte[n];random.nextBytes(bytes);return bytes;
    }
    static void run(String name,int count,int bytes,Runnable task){
        for(int i=0;i<4;i++)task.run();
        peak.set(0);sample();
        long t=System.nanoTime();
        for(int i=0;i<count;i++)task.run();
        double ms=(System.nanoTime()-t)*1e-6;
        sample();
        System.out.printf(Locale.ROOT,"%s,%d,%d,%.3f,%.2f,%d,PASS%n",name,count,bytes,ms,
                1000.0*bytes*count/1048576/ms,peak.get());
    }
    public static void main(String[] args)throws Exception{
        try(var stats=Executors.newSingleThreadScheduledExecutor()){
            stats.scheduleAtFixedRate(BinaryBench::sample,0,2,TimeUnit.MILLISECONDS);
            try{
                System.out.println("case,iterations,bytes_per_iteration,elapsed_ms,MiB_per_s,sampled_peak_heap,check");
                var block=random(MAX_BYTES);
                int start=block.length-28;
                String pattern=copy(Arrays.copyOfRange(block,start,start+12),"HEX");
                var exact=compile("HEX",pattern);
                var wildcard=compile("HEX",pattern.substring(0,6)+"??"+pattern.substring(8));
                for(var query:List.of(exact,wildcard)){
                    run(query==exact?"search":"wildcard",128,block.length,()->{
                        var hits=query.find(block,10,()->false);
                        require(hits.size()==1 && hits.getFirst().offset()==start && hits.getFirst().length()==12);
                    });
                }
                var calls=new AtomicInteger();
                long at=System.nanoTime();
                try{wildcard.find(block,5,()->calls.incrementAndGet()==4);throw new AssertionError();}
                catch(CancellationException ok){
                    System.out.printf(Locale.ROOT,"cancel,1,8192,%.3f,,%d,PASS%n",(System.nanoTime()-at)*1e-6,peak.get());
                }
                var b=block.clone();b[b.length/2]^=127;
                run("position",32,b.length,()->{
                    var diff=compare(block,b,false);
                    require(diff.identical()==b.length-1 && diff.modified()==1 && diff.changes().size()==3);
                });
                var left=random(1500);
                var right=new byte[left.length+1];
                System.arraycopy(left,0,right,1,left.length);
                right[left.length]=(byte)(left[left.length-1]^127);
                right[0]=(byte)(left[0]^127);
                run("alignment",24,left.length,()->{
                    var diff=compare(left,right,true);
                    require(diff.mode().equals("ALIGNED") && diff.inserted()==1 && diff.modified()==1 && diff.deleted()==0);
                });
                var plain=random(MAX_BYTES/2);
                for(int i=0;i<plain.length;i+=2)plain[i]=0;
                var encoded=new ByteArrayOutputStream();
                try(var gzip=new GZIPOutputStream(encoded)){gzip.write(plain);}
                var gz=encoded.toByteArray();
                run("gzip_output",32,plain.length,()->{
                    var output=inflate(gz,"AUTO",0,()->false);
                    require(output.status().equals("VALID") && Arrays.equals(plain,output.bytes()));
                });
                var http=("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n3\r\nabc\r\n0\r\n\r\n"
                        +"HTTP/1.1 204 No Content\r\n\r\n").getBytes(UTF_8);
                run("http_pipeline",5000,http.length,()->{
                    var result=decode(http,"HTTP");
                    require(result.status().equals("VALID") && result.messages().size()==2 &&
                            Arrays.equals("abc".getBytes(UTF_8),result.messages().getFirst().body()));
                });
            }finally{stats.shutdownNow();}
        }
    }
}
