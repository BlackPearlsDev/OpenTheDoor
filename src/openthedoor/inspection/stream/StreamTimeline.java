package openthedoor.inspection.stream;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import openthedoor.inspection.stream.TcpAssembler.Segment;

/** Fixed-size rows avoid a heap object per segment. Page bounds accelerate byte-to-packet lookup. */
final class StreamTimeline {
    private static final int SIZE=56,PAGE=1024,REVERSE=256,NO_SEQUENCE=512,NO_ACK=1024,NO_TIME=2048;
    private static final class Bounds {
        long low=Long.MAX_VALUE,high=Long.MIN_VALUE;
        void include(long pos,int length){
            if(length>0){low=Math.min(low,pos);high=Math.max(high,pos+length);}
        }
    }
    private final TcpAssembler owner;
    private final ScratchFile file;
    private final ByteBuffer row=ByteBuffer.allocate(SIZE);
    private final List<Bounds[]> pages=new ArrayList<>();
    private long count;

    StreamTimeline(TcpAssembler owner,ScratchFile file){this.owner=owner;this.file=file;}

    void record(long packet,Long at,boolean reverse,long seq,long ack,int flags,long offset,int frameOffset,
                int length,long duplicates,long conflicts,int declared)throws IOException{
        int mask=flags|(reverse?REVERSE:0)|(seq<0?NO_SEQUENCE:0)|(ack<0?NO_ACK:0)|(at==null?NO_TIME:0);
        row.clear().putLong(packet).putLong(at==null?0:at).putLong(offset).putInt((int)seq).putInt((int)ack)
                .putInt(mask).putInt(frameOffset).putInt(length).putInt((int)duplicates).putInt((int)conflicts)
                .putInt(declared);
        if(count%PAGE==0)pages.add(new Bounds[]{new Bounds(),new Bounds()});
        pages.getLast()[reverse?1:0].include(offset,length);
        file.append(row.array(),0,SIZE);
        count++;
    }

    private Segment decode(ByteBuffer data){
        long packet=data.getLong(),time=data.getLong(),absolute=data.getLong();
        long seq=Integer.toUnsignedLong(data.getInt()),ack=Integer.toUnsignedLong(data.getInt());
        int mask=data.getInt(),offset=data.getInt(),length=data.getInt(),duplicate=data.getInt(),conflicts=data.getInt();
        data.getInt(); // original announced length, reserved for later provenance views
        boolean reverse=(mask&REVERSE)!=0;
        var side=owner.side(reverse);
        // ACK-only controls can lie outside the payload interval (e.g. after FIN).
        long position=Math.clamp(absolute-side.base(),0L,side.summary().length());
        return new Segment(packet,(mask&NO_TIME)!=0?null:time,reverse,(mask&NO_SEQUENCE)!=0?-1:seq,
                (mask&NO_ACK)!=0?-1:ack,mask&255,position,offset,length,duplicate,conflicts);
    }

    List<Segment> get(long index,int limit)throws IOException{
        if(index>=count)return List.of();
        int n=(int)Math.min(count-index,limit);
        var data=ByteBuffer.allocate(SIZE*n);
        file.read(index*SIZE,data.array(),0,data.capacity());
        var result=new ArrayList<Segment>(n);
        for(int i=0;i<n;i++)result.add(decode(data));
        return List.copyOf(result);
    }

    List<Segment> sources(boolean reverse,long offset,int length,int limit)throws IOException{
        var side=owner.side(reverse);
        if(offset>=side.summary().length()||length==0)return List.of();
        long first=side.base()+offset,last=first+length;
        var found=new ArrayList<Segment>();
        var data=ByteBuffer.allocate(SIZE*PAGE);
        for(int page=0;page<pages.size()&&found.size()<limit;page++){
            owner.check();
            var bounds=pages.get(page)[reverse?1:0];
            if(bounds.high<=first||bounds.low>=last)continue;
            long index=(long)page*PAGE;
            int n=(int)Math.min(PAGE,count-index);
            data.clear();
            file.read(index*SIZE,data.array(),0,SIZE*n);
            for(int i=0;i<n&&found.size()<limit;i++){
                var segment=decode(data);
                if(segment.reverse()==reverse && segment.length()>0 && segment.offset()<offset+length &&
                        segment.offset()+segment.length()>offset)found.add(segment);
            }
        }
        return List.copyOf(found);
    }
}
