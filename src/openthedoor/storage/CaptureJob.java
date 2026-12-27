package openthedoor.storage;

import java.io.*;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;
import openthedoor.discovery.AndroidPcap;
import openthedoor.discovery.Discovery.*;
import openthedoor.discovery.Wire;
import openthedoor.discovery.Wire.*;
import openthedoor.discovery.decode.ExampleFrames;
import openthedoor.discovery.nativecap.Npcap;
import openthedoor.discovery.pcap.PcapReader;
import static openthedoor.storage.Database.*;

/** Explicit start. File work is pulled by the writer; passive traffic uses a bounded nonblocking handoff. */
public final class CaptureJob {
    final DiscoveryStore data;
    final String source,id,device,filter;
    final boolean resuming;
    Options options;
    Path file;
    Path selectedExecutable;
    final long started=System.currentTimeMillis();
    private final long startNanos=System.nanoTime();
    private final CompletableFuture<Progress> result=new CompletableFuture<>();
    volatile String state="STARTING",format="",digest="",issue="";
    volatile long position,total,delivered,accepted,stored,bytes,truncated,rejected,incomplete,pressure,flows,destinations,domains,warnings;
    volatile Long observed,dropped,first,last;
    volatile boolean stopped;
    private volatile long duration=-1;
    private volatile String limit="";
    private final ArrayBlockingQueue<Packet> queue=new ArrayBlockingQueue<>(4096);
    private final AtomicLong queuedBytes=new AtomicLong();
    private final AtomicReference<Link> liveLink=new AtomicReference<>();
    private final AtomicReference<Stats> liveStats=new AtomicReference<>();
    private final AndroidPcap android;
    final CaptureDiagnostics.Counter diagnostics=new CaptureDiagnostics.Counter();
    private volatile String nativeWarning="";
    private volatile boolean producerDone;
    private volatile Exception producerFailure;
    private long emittedBytes;
    private long skip;
    private volatile boolean registered;
    /** True once the capture ID is durable and safe to bookmark. */
    public boolean registered(){return registered;}
    private long originalModified;

    CaptureJob(DiscoveryStore data,String source,Path path,String device,String filter,Options options,String resume){
        this(data,source,path,device,filter,options,resume,null);
    }
    CaptureJob(DiscoveryStore data,String source,Path path,String device,String filter,Options options,String resume,AndroidPcap android){
        this.android=android;
        this.data=data;this.source=source;this.file=path;this.device=device;this.filter=filter;this.options=options;
        resuming=!resume.isEmpty();
        id=resuming?resume:Long.toString(ThreadLocalRandom.current().nextLong(1,Long.MAX_VALUE));
    }
    boolean liveSource(){return android!=null || source.equals("LIVE");}
    CaptureJob start(){Thread.ofPlatform().name("otd-capture-"+source).start(this::run);return this;}
    public void stop(){stopped=true;}
    public Progress await(){return result.join();}
    public Progress progress(){
        long elapsed=duration>=0?duration:(System.nanoTime()-startNanos)/1_000_000;
        return new Progress(id,source,state,started,elapsed,position,total,delivered,accepted,stored,bytes,truncated,
                rejected,incomplete,observed,dropped,flows,destinations,domains,queue.size(),pressure,issue);
    }
    private static String code(Exception ex){
        Throwable e=ex;
        while(e.getCause()!=null && e.getCause()!=e)e=e.getCause();
        if(e instanceof EOFException)return "TRUNCATED_FILE";
        if(e instanceof NoSuchFileException)return "MISSING";
        if(e instanceof AccessDeniedException)return "PERMISSION";
        if(e instanceof SQLException sql){
            if((sql.getErrorCode()&255)==13)return "SQLITE_FULL";
            if("QUOTA".equals(sql.getSQLState()) || "Project quota exceeded".equals(sql.getMessage()))return "QUOTA";
            return "STORAGE";
        }
        String text=Objects.toString(e.getMessage(),"");
        return text.matches("[A-Z][A-Z_0-9]{1,63}")?text:"READ";
    }
    Map<String,Long> measurements(){
        if(android==null)return Map.of();
        var resolver=android.resolver();
        return diagnostics.snapshot(resolver,android);
    }
    private void run(){
        String end="COMPLETE";
        try{
            if(resuming)loadPrevious();
            if(file!=null){
                file=CaptureFiles.input(file);
                total=Files.size(file);
                originalModified=Files.getLastModifiedTime(file).toMillis();
                if(resuming){
                    state="VERIFYING";
                    if(!digest.equals(CaptureFiles.digest(file,()->stopped,n->position=n)))throw new IOException("CHANGED");
                    position=0;
                }
            }
            data.begin(this);
            registered=true;
            if(file!=null && !resuming){
                state="HASHING";
                digest=CaptureFiles.digest(file,()->stopped,n->position=n);
                data.identify(this);
                position=0;
            }
            try(var writer=new CaptureBatch(this,skip)){
                if(liveSource())live(writer);
                else offline(writer);
                state="SAVING";
                writer.flush();
            }
            if(file!=null && (Files.size(file)!=total || Files.getLastModifiedTime(file).toMillis()!=originalModified))
                throw new IOException("CHANGED");
            if(file!=null && !stopped){
                state="VERIFYING";
                if(!digest.equals(CaptureFiles.digest(file,()->stopped,n->position=n)))throw new IOException("CHANGED");
            }
            if(!limit.isEmpty()){end="LIMIT";issue=limit;}
            else if(stopped && !liveSource())end="CANCELLED";
            else if(rejected>0 || truncated>0 || warnings>0 || dropped!=null && dropped>0)end="PARTIAL";
        }catch(CancellationException cancelled){end="CANCELLED";}
        catch(Exception | LinkageError failure){
            issue=failure instanceof Exception e?code(e):"LOAD_ERROR";
            boolean storage=Set.of("STORAGE","QUOTA","SQLITE_FULL","CHANGED").contains(issue);
            end=stored>0 && failure instanceof IOException && !storage?"PARTIAL":"ERROR";
        }finally{
            duration=(System.nanoTime()-startNanos)/1_000_000;
            state="SAVING";
            incomplete=accepted-stored;
            queue.clear();queuedBytes.set(0);
            if(registered){
                try{data.finish(this,end);}
                catch(RuntimeException failure){
                    issue=code(failure);end="ERROR";
                    try{data.failure(this);}catch(RuntimeException ignored){issue="FINALIZE_FAILED";}
                }
            }
            state=end;
            result.complete(progress());
        }
    }

    private void loadPrevious(){
        var s=data.summary(id);
        if(!s.resumable())throw new IllegalArgumentException("NOT_RESUMABLE");
        file=data.sourceFile(id);
        digest=s.sha256();format=s.format();
        options=Options.file(s.keepBytes());
        var p=s.progress();
        stored=accepted=delivered=skip=p.stored();bytes=p.bytes();truncated=p.truncated();
        first=s.first();last=s.last();flows=p.flows();domains=p.domains();destinations=p.destinations();
    }

    private void offline(CaptureBatch writer)throws Exception{
        state="IMPORTING";
        try{
            if(source.equals("DEMO")){
                writer.format("SYNTHETIC");
                var link=new Link(0,0,1,65535,6,0,"DEMO","");
                writer.link(link);
                long time=1_700_000_000_000_000L;
                var frames=device.equals("INSPECT")?openthedoor.discovery.decode.InspectionFrames.ethernet():ExampleFrames.ethernet();
                total=frames.length;
                for(var b:frames){
                    if(stopped)throw new CancellationException();
                    writer.packet(new Packet(link,time,b.length,-1,b));
                    position++;time+=25000;
                }
            }else PcapReader.read(file,writer,()->stopped,n->position=n);
        }catch(IOException|CancellationException interrupted){
            state="SAVING";
            writer.flush();
            throw interrupted;
        }
    }

    private void live(CaptureBatch writer)throws Exception{
        if(android==null)state="RUNNING";
        long start=System.nanoTime(),budget=TimeUnit.SECONDS.toNanos(options.seconds());
        BooleanSupplier finished=()->{
            if(!stopped && System.nanoTime()-start>=budget){limit="DURATION";stopped=true;}
            return stopped;
        };
        var sink=new Wire.Sink(){
            public void format(String name){format=name;}
            public void link(Link link){
                liveLink.set(link);
                if(android!=null && !stopped)state="RUNNING";
            }
            public void warning(String code){nativeWarning=code;}
            public void stats(Stats value){
                observed=value.received();dropped=value.dropped();liveStats.set(value);
            }
            public void packet(Packet packet){
                int n=packet.bytes().length;
                delivered++;
                if(n>options.maxBytes()-emittedBytes){
                    rejected++;limit="VOLUME";stopped=true;return;
                }
                emittedBytes+=n;
                if(android!=null){
                    var resolver=android.resolver();
                    var identity=ApplicationEvidence.fromLive(packet,resolver,diagnostics);
                    if(identity==null){
                        rejected++;
                        nativeWarning="ANDROID_OUT_OF_SCOPE";
                        if(emittedBytes>=options.maxBytes()){limit="VOLUME";stopped=true;}
                        return;
                    }
                    packet=new Packet(packet.link(),packet.ticks(),packet.original(),packet.dataOffset(),packet.bytes(),identity);
                }
                if(queuedBytes.addAndGet(n)>8L<<20 || !queue.offer(packet)){
                    queuedBytes.addAndGet(-n);rejected++;pressure++;
                }else {
                    accepted++;
                    if(android!=null && !packet.identity().confidence().equals("UNKNOWN"))diagnostics.mark("QUEUED_OWNER");
                }
                if(emittedBytes>=options.maxBytes()){limit="VOLUME";stopped=true;}
            }
        };
        Runnable receive=()->{
            try{
                var provider=android==null?data.provider:android;
                provider.capture(device,filter,options.snaplen(),sink,finished);
            }catch(Exception e){producerFailure=e;}
            catch(LinkageError ex){producerFailure=new IOException("LOAD_ERROR");}
            finally{producerDone=true;}
        };
        var worker=android==null?Thread.ofPlatform().name("otd-npcap").start(receive)
                :Thread.ofVirtual().name("otd-android-pcap").start(receive);
        try{
            boolean linked=false;
            while(!producerDone || !queue.isEmpty()){
                var packet=queue.poll(125,TimeUnit.MILLISECONDS);
                // A quiet stream may block indefinitely, including before its first PCAP header.
                if(android!=null && !producerDone && finished.getAsBoolean())android.close();
                if(!linked && liveLink.get()!=null){writer.link(liveLink.get());linked=true;}
                if(packet!=null){
                    queuedBytes.addAndGet(-packet.bytes().length);
                    writer.packet(packet);
                }
                if(stopped || producerDone)state="SAVING";
                writer.flushIfDue();
            }
            if(!linked && liveLink.get()!=null)writer.link(liveLink.get());
            if(!nativeWarning.isEmpty())writer.warning(nativeWarning);
            if(liveStats.get()!=null)writer.stats(liveStats.get());
            writer.flush();
            if(producerFailure!=null)throw producerFailure;
        }finally{
            stopped=true;
            if(android!=null)android.close();
            boolean interrupted=false;
            while(worker.isAlive())try{worker.join();}catch(InterruptedException ex){interrupted=true;}
            if(interrupted)Thread.currentThread().interrupt();
        }
    }
}
