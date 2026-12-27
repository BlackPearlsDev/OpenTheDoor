package openthedoor.storage;

import java.io.IOException;
import java.util.*;
import openthedoor.discovery.ApplicationIdentity;
import openthedoor.inspection.stream.TcpAssembler;
import openthedoor.storage.AutoWindow.Item;

/** Map a contiguous decoded input span back to first-observed TCP bytes. Never infer ownership
 * from a SYN, ACK, retransmission, opposite direction or a neighbouring message in the flow. */
final class AutoOrigins {
    record Origin(Item first,Item last,ApplicationIdentity identity,long anchor,boolean touchesPage){
        static Origin single(Item item){
            return new Origin(item,item,item.identity(),item.seq(),true);
        }
    }
    private record Piece(long end,Item item){}
    private final NavigableMap<Long,Piece> spans=new TreeMap<>();
    private final AutoWindow window;

    AutoOrigins(AutoWindow window){
        this.window=window;
    }

    /** Called in capture order. The assembler establishes offsets and validates overlapping bytes. */
    void record(TcpAssembler.Segment segment,Item item)throws IOException{
        if(item.seq()!=segment.packet())throw new IOException("STREAM_INDEX");
        long position=segment.offset(),end=position+segment.length();
        while(position<end){
            var previous=spans.floorEntry(position);
            if(previous!=null && previous.getValue().end()>position){
                position=previous.getValue().end();
                continue;
            }
            Long next=spans.ceilingKey(position);
            long stop=next==null?end:Math.min(next,end);
            spans.put(position,new Piece(stop,item));
            position=stop;
        }
    }

    /** The row belongs to the page where the last necessary observation arrived, even when
     * those observations arrived out of sequence. Its seq remains the source of the first byte. */
    Origin span(long start,int size){
        var entry=spans.floorEntry(start);
        if(entry==null || start>=entry.getValue().end())throw new IllegalStateException("NO_ORIGIN");
        Item first=entry.getValue().item(),last=first;
        ApplicationIdentity owner=first.identity(),known=null,unknown=null;
        boolean touches=false,mixed=false,sideConflict=false;
        long anchor=first.seq();
        long cursor=start,end=start+Math.max(1,size);
        while(cursor<end){
            if(entry==null || entry.getKey()>cursor)throw new IllegalStateException("ORIGIN_GAP");
            last=entry.getValue().item();
            var app=last.identity();
            if(app.confidence().equals("UNKNOWN")){
                if(unknown==null)unknown=app;
                else if(!unknown.sameOwner(app))unknown=ApplicationIdentity.UNKNOWN;
            }else if(known==null)known=app;
            else if(!known.sameOwner(app))mixed=true;
            else if(app.confidence().equals("LOW") || (app.confidence().equals("MEDIUM")
                    && known.confidence().equals("HIGH")))known=app;
            if(!owner.side().equals(app.side()))sideConflict=true;
            anchor=Math.max(anchor,last.seq());
            touches|=window.visible(last.seq());
            cursor=entry.getValue().end();
            if(cursor<end)entry=spans.higherEntry(entry.getKey());
        }
        if(mixed)owner=ApplicationIdentity.MIXED;
        else if(sideConflict)owner=ApplicationIdentity.UNKNOWN;
        else owner=unknown!=null?unknown:known;
        return new Origin(first,last,owner,anchor,touches);
    }
}
