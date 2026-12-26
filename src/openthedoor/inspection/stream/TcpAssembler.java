package openthedoor.inspection.stream;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import openthedoor.inspection.stream.Frames.Frame;

/**
 * One selected capture, observation point and flow (or one ordered listener
 * connection) per instance. First observation wins. Original packets remain
 * addressable by packet number, including retransmissions and disagreements.
 */
public final class TcpAssembler implements AutoCloseable {
    public record Summary(String state,long observed,long unique,long duplicate,long retransmissions,long gaps,
                          long missing,long overlaps,long conflicts,long length,boolean startKnown,
                          boolean endKnown,boolean reset,boolean fragmented,long segments) {
        public double coverage(){return length==0?Double.NaN:(double)unique/length;}
    }
    public record Range(long offset,long length,String kind){}
    public record Segment(long packet,Long at,boolean reverse,long seq,long ack,int flags,long offset,
                          int frameOffset,int length,long duplicate,long conflicts){}

    private record Pair(String source,int sport,String destination,int dport){
        boolean matches(Frame frame,boolean reverse){
            return reverse ? source.equals(frame.destination()) && sport==frame.dport() &&
                    destination.equals(frame.source()) && dport==frame.sport()
                    : source.equals(frame.source()) && sport==frame.sport() &&
                    destination.equals(frame.destination()) && dport==frame.dport();
        }
    }

    private static final long MAX_CACHE=4L<<30;
    private static final int MAX_SEGMENTS=8_000_000;
    private final BooleanSupplier cancelled;
    private final List<ScratchFile> files=new ArrayList<>(3);
    private final StreamSide forward,back;
    private final StreamTimeline timeline;
    private final ScratchFile records;
    private boolean closed,ready,failed,listener;
    private int count;
    private Pair pair;

    /** directory must already exist and be private to the application. */
    public TcpAssembler(Path directory,BooleanSupplier cancelled)throws IOException{
        this.cancelled=Objects.requireNonNull(cancelled);
        try{
            check();
            forward=new StreamSide(this,create(directory));
            back=new StreamSide(this,create(directory));
            records=create(directory);
            timeline=new StreamTimeline(this,records);
        }catch(IOException|RuntimeException ex){
            try{close();}catch(IOException cleanup){ex.addSuppressed(cleanup);}
            throw ex;
        }
    }
    private ScratchFile create(Path directory)throws IOException{
        var file=new ScratchFile(directory);files.add(file);return file;
    }
    StreamSide side(boolean reverse){return reverse?back:forward;}
    void check(){
        if(Thread.currentThread().isInterrupted()||cancelled.getAsBoolean())throw new CancellationException();
    }
    private void state(boolean expectReady){
        if(closed||failed||ready!=expectReady)throw new IllegalStateException("STREAM_STATE");
    }
    private void begin(boolean read,int bytes)throws IOException{
        state(false);failed=true;
        check();
        if(count>0 && listener!=read)throw new IOException("STREAM_MODE");
        if(count>=MAX_SEGMENTS||cacheBytes()+56L+bytes>MAX_CACHE)throw new IOException("STREAM_LIMIT");
        listener=read;count++;
    }

    /** packet is the capture ordinal, reverse reflects the persisted flow's pair ordering. */
    public synchronized void add(long packet,Long at,boolean reverse,Frame frame,byte[] bytes)throws IOException{
        Objects.requireNonNull(frame);
        int size=frame.payloadLength(),declared=frame.declaredLength(),from=frame.payloadOffset();
        begin(false,size);
        var side=side(reverse);
        if(frame.fragmented()||frame.seq()<0){
            if(!frame.fragmented()&&!"TCP".equals(frame.transport()))throw new IOException("STREAM_TRANSPORT");
            side.incomplete(frame.fragmented());
            timeline.record(packet,at,reverse,-1,-1,0,0,-1,0,0,0,0);
            failed=false;return;
        }
        if(!"TCP".equals(frame.transport()))throw new IOException("STREAM_TRANSPORT");
        if(frame.seq()>0xffffffffL||frame.ack()<-1||frame.ack()>0xffffffffL||
                (frame.flags()&~255)!=0||size<0||declared<size||declared>65535||
                bytes==null || from<-1||from>bytes.length-size||from<0&&size>0)
            throw new IOException("STREAM_HEADER");
        if(pair==null)pair=reverse?new Pair(frame.destination(),frame.dport(),frame.source(),frame.sport()):
                new Pair(frame.source(),frame.sport(),frame.destination(),frame.dport());
        if(!pair.matches(frame,reverse))throw new IOException("STREAM_TUPLE");
        long oldDuplicate=side.duplicate(),oldConflicts=side.conflicts();
        long offset=side.segment(frame.seq(),frame.flags(),bytes,from,size,declared);
        timeline.record(packet,at,reverse,frame.seq(),frame.ack(),frame.flags(),offset,from,size,
                side.duplicate()-oldDuplicate,side.conflicts()-oldConflicts,declared);
        failed=false;
    }

    /** Ordered listener fragments have no wire sequence numbers. Missing bytes occupy explicit holes. */
    public synchronized void addRead(long packet,Long at,boolean reverse,byte[] bytes,int original)throws IOException{
        int size=bytes==null?0:bytes.length;
        begin(true,size);
        if(original<size)throw new IOException("STREAM_LENGTH");
        long pos=side(reverse).listener(bytes,original);
        timeline.record(packet,at,reverse,-1,-1,0,pos,0,size,0,0,original);
        failed=false;
    }

    /** Unknown extent, e.g. a possible IP fragment or a capture drop. Does not fabricate a gap size. */
    public synchronized void incomplete(boolean reverse,boolean fragmented){
        state(false);side(reverse).incomplete(fragmented);
    }

    public synchronized void finish()throws IOException{
        state(false);failed=true;
        check();
        forward.finish();back.finish();records.flush();
        ready=true;failed=false;
    }

    public synchronized Summary summary(boolean reverse){
        state(true);return side(reverse).summary();
    }

    /** Reads at most 1 MiB. Stops at a gap. A disputed offset returns the first observed byte. */
    public synchronized byte[] read(boolean reverse,long offset,int max)throws IOException{
        state(true);check();
        if(offset<0||max<0||max>1<<20)throw new IllegalArgumentException("STREAM_WINDOW");
        return side(reverse).read(offset,max);
    }

    private static void page(long offset,int limit){
        if(offset<0||limit<1||limit>4096)throw new IllegalArgumentException("STREAM_PAGE");
    }

    /** Starts exactly at offset, splitting the first returned range there if necessary. */
    public synchronized List<Range> ranges(boolean reverse,long offset,int limit)throws IOException{
        state(true);check();page(offset,limit);
        return side(reverse).ranges(offset,limit);
    }

    /** Zero-based insertion order, independent of sequence order. */
    public synchronized List<Segment> timeline(long index,int limit)throws IOException{
        state(true);check();page(index,limit);
        return timeline.get(index,limit);
    }

    /** Only actual contributing bytes can be matched, including later contradictory observations. */
    public synchronized List<Segment> sources(boolean reverse,long offset,int length,int limit)throws IOException{
        state(true);check();page(offset,limit);
        if(length<0)throw new IllegalArgumentException("STREAM_LENGTH");
        return timeline.sources(reverse,offset,length,limit);
    }

    /** Bytes of data and provenance, excluding in-memory indices and file system allocation overhead. */
    public synchronized long cacheBytes(){
        long bytes=0;
        for(var file:files)bytes+=file.size();
        return bytes;
    }

    @Override public synchronized void close()throws IOException{
        if(closed)return;
        closed=true;
        IOException error=null;
        for(var file:files){
            try{file.close();}
            catch(IOException e){if(error==null)error=e;else error.addSuppressed(e);}
        }
        if(error!=null)throw error;
    }
}
