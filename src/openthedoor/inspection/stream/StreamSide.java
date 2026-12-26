package openthedoor.inspection.stream;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import openthedoor.inspection.stream.TcpAssembler.Range;
import openthedoor.inspection.stream.TcpAssembler.Summary;

/** One signed, unwrapped byte coordinate system. Never allocate a hole. */
final class StreamSide {
    private static final int MAX_PIECES=65_536,MAX_CONFLICT_RUNS=16_384;
    private static final long NONE=Long.MIN_VALUE;
    private static final class Piece {
        long end;
        final long disk;
        Piece(long end,long disk){this.end=end;this.disk=disk;}
    }

    private final TcpAssembler owner;
    private final ScratchFile data;
    private final TreeMap<Long,Piece> pieces=new TreeMap<>();
    private final TreeMap<Long,Long> conflicts=new TreeMap<>(),covered=new TreeMap<>();
    private final byte[] scratch=new byte[8192];
    private long anchor=NONE,syn=NONE,fin=NONE;
    private long start=Long.MAX_VALUE,end=Long.MIN_VALUE;
    private long observed,unique,repeated,disputed,retransmissions,segments;
    private boolean incomplete,fragmented,reset;
    private Summary summary;
    StreamSide(TcpAssembler owner,ScratchFile file){this.owner=owner;this.data=file;}

    Summary summary(){return summary;}
    long base(){return start;}
    long duplicate(){return repeated;}
    long conflicts(){return disputed;}

    void incomplete(boolean fragment){incomplete=true;fragmented|=fragment;}

    /** Nearest serial number relative to the furthest observed sequence boundary. */
    private long unwrap(long seq)throws IOException{
        if(anchor==NONE)return seq;
        int delta=(int)(seq-anchor);
        if(delta==Integer.MIN_VALUE)throw new IOException("STREAM_AMBIGUOUS_SEQ");
        return anchor+delta;
    }

    long segment(long seq,int flags,byte[] bytes,int from,int size,int declared)throws IOException{
        boolean opening=(flags&2)!=0,closing=(flags&1)!=0;
        long pos=unwrap(seq)+(opening?1:0);
        long limit=pos+declared;
        if((opening&&closing)||((flags&4)!=0 && (opening||closing)))throw new IOException("STREAM_INVALID_FLAGS");
        if(opening){
            if((syn!=NONE&&pos!=syn)||start<pos)throw new IOException("STREAM_REUSE");
            syn=pos;
        }
        if(closing){
            if((fin!=NONE&&fin!=limit)||end>limit)throw new IOException("STREAM_REUSE");
            fin=limit;
        }
        reset|=(flags&4)!=0;
        if(opening||closing||declared>0){
            if((syn!=NONE&&pos<syn)||(fin!=NONE&&limit>fin))throw new IOException("STREAM_REUSE");
            start=Math.min(start,pos);
            end=Math.max(end,limit);
            anchor=Math.max(anchor,limit+(closing?1:0));
        }
        segments++;
        if(size<declared)incomplete(false);
        if(size>0){
            long before=repeated;
            insert(pos,bytes,from,size);
            if(size==declared && repeated-before==size)retransmissions++;
        }
        return pos;
    }

    long listener(byte[] bytes,int original)throws IOException{
        int size=bytes==null?0:bytes.length;
        long pos=segments==0?0:end;
        start=0;end=pos+original;segments++;
        if(size!=original)incomplete(false);
        if(size>0)insert(pos,bytes,0,size);
        return pos;
    }

    /** Retain the first copy. Compare later copies byte for byte and mark exact conflict runs. */
    private void insert(long pos,byte[] bytes,int from,int size)throws IOException{
        observed+=size;
        long limit=pos+size;
        while(pos<limit){
            owner.check();
            var left=pieces.floorEntry(pos);
            int n;
            if(left!=null && left.getValue().end>pos){
                var piece=left.getValue();
                n=(int)Math.min(piece.end-pos,limit-pos);
                compare(bytes,from,n,piece.disk+(pos-left.getKey()),pos);
            }else{
                Long next=pieces.ceilingKey(pos);
                n=(int)((next==null?limit:Math.min(next,limit))-pos);
                long disk=data.append(bytes,from,n);
                if(left!=null && left.getValue().end==pos &&
                        left.getValue().disk+(pos-left.getKey())==disk){
                    left.getValue().end+=n;
                }else{
                    if(pieces.size()>=MAX_PIECES)throw new IOException("STREAM_PIECE_LIMIT");
                    pieces.put(pos,new Piece(pos+n,disk));
                }
                unique+=n;
            }
            pos+=n;from+=n;
        }
    }

    private void compare(byte[] bytes,int from,int n,long disk,long pos)throws IOException{
        while(n>0){
            owner.check();
            int count=Math.min(scratch.length,n);
            data.read(disk,scratch,0,count);
            int run=-1;
            for(int i=0;i<count;i++){
                if(bytes[from+i]==scratch[i]){
                    repeated++;
                    if(run>=0){conflict(pos+run,pos+i);run=-1;}
                }else{
                    if(run<0)run=i;
                    disputed++;
                }
            }
            if(run>=0)conflict(pos+run,pos+count);
            disk+=count;from+=count;pos+=count;n-=count;
        }
    }

    private void conflict(long lo,long hi)throws IOException{
        var prev=conflicts.floorEntry(lo);
        if(prev!=null&&prev.getValue()>=lo){
            lo=prev.getKey();hi=Math.max(hi,prev.getValue());
            conflicts.remove(lo);
        }
        for(var next=conflicts.ceilingEntry(lo);next!=null&&next.getKey()<=hi;next=conflicts.ceilingEntry(lo)){
            hi=Math.max(hi,next.getValue());
            conflicts.remove(next.getKey());
        }
        if(conflicts.size()>=MAX_CONFLICT_RUNS)throw new IOException("STREAM_CONFLICT_LIMIT");
        conflicts.put(lo,hi);
    }

    void finish()throws IOException{
        data.flush();
        if(start==Long.MAX_VALUE){start=0;end=0;}
        long gaps=0,last=start,block=NONE;
        for(var e:pieces.entrySet()){
            owner.check();
            if(last<e.getKey()){
                if(block!=NONE)covered.put(block,last);
                gaps++;block=NONE;
            }
            if(block==NONE)block=e.getKey();
            last=e.getValue().end;
        }
        if(block!=NONE)covered.put(block,last);
        if(last<end)gaps++;
        long length=end-start,missing=length-unique;
        if(observed!=unique+repeated+disputed || missing<0 || (gaps==0)!=(missing==0))
            throw new IOException("STREAM_ACCOUNTING");
        String state=disputed>0?"CONFLICTING":gaps>0?"GAPPED":
                segments==0 || (length==0&&syn==NONE&&fin==NONE)?"UNKNOWN":
                incomplete||reset||syn==NONE||fin==NONE?"PARTIAL":"CONTIGUOUS";
        summary=new Summary(state,observed,unique,repeated,retransmissions,gaps,missing,repeated+disputed,
                disputed,length,syn!=NONE,fin!=NONE,reset,fragmented,segments);
    }

    private static boolean contains(Map.Entry<Long,Long> interval,long at){
        return interval!=null && interval.getValue()>at;
    }
    List<Range> ranges(long offset,int limit){
        var result=new ArrayList<Range>();
        if(offset>=summary.length())return List.of();
        long at=start+offset;
        while(at<end && result.size()<limit){
            owner.check();
            var block=covered.floorEntry(at);
            var conflict=conflicts.floorEntry(at);
            long next;
            String kind;
            if(contains(conflict,at)){
                kind="CONFLICT";next=conflict.getValue();
            }else if(contains(block,at)){
                kind="AVAILABLE";next=block.getValue();
                var disputed=conflicts.higherKey(at);
                if(disputed!=null)next=Math.min(next,disputed);
            }else{
                kind="GAP";
                Long after=covered.higherKey(at);
                next=after==null?end:after;
            }
            result.add(new Range(at-start,next-at,kind));
            at=next;
        }
        return List.copyOf(result);
    }

    byte[] read(long offset,int max)throws IOException{
        if(offset>=summary.length()||max==0)return new byte[0];
        long pos=start+offset;
        var block=covered.floorEntry(pos);
        if(!contains(block,pos))return new byte[0];
        int wanted=(int)Math.min(max,block.getValue()-pos);
        byte[] bytes=new byte[wanted];
        for(int dest=0;dest<wanted;){
            owner.check();
            var e=pieces.floorEntry(pos);
            if(e==null || e.getValue().end<=pos)throw new IOException("STREAM_INDEX");
            int n=(int)Math.min(wanted-dest,e.getValue().end-pos);
            data.read(e.getValue().disk+pos-e.getKey(),bytes,dest,n);
            dest+=n;pos+=n;
        }
        return bytes;
    }
}
