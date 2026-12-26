package openthedoor.scan.formats;

import openthedoor.scan.Modules.Detection;
import java.nio.*;
import java.util.*;

import static openthedoor.scan.formats.Input.check;

/** ELF32/ELF64 header and library names referenced by the dynamic array. Does not load libraries. */
final class Elf {
    private final Input in;
    private final ByteBuffer b;
    private final boolean wide;

    Elf(Input in) {
        this.in=in;
        in.mark("ELF","NATIVE");
        int bits=in.u8(4),data=in.u8(5);
        check((bits==1 || bits==2) && (data==1 || data==2) && in.u8(6)==1);
        wide=bits==2;
        b=ByteBuffer.wrap(in.b).order(data==1?ByteOrder.LITTLE_ENDIAN:ByteOrder.BIG_ENDIAN);
    }

    Detection read() {
        int header=wide?64:52;
        in.span(0,header);
        int type=u16(16),machine=u16(18),pos=wide?52:40;
        check(u16(pos)==header && b.getInt(20)==1);
        if(type==3) in.mark("SO","NATIVE");
        in.cpu=switch(machine) {
            case 3 -> "x86"; case 62 -> "x86-64"; case 40 -> "ARM"; case 183 -> "ARM64";
            case 8 -> "MIPS"; case 243 -> "RISC-V"; case 20 -> "PPC"; case 21 -> "PPC64";
            default -> "UNKNOWN";
        };
        in.meta("elf.bits",wide?64:32,4,1);
        in.meta("elf.type",type,16,2);
        in.meta("cpu",in.cpu,18,2);
        in.meta("elf.endian",b.order()==ByteOrder.LITTLE_ENDIAN?"LE":"BE",5,1);
        int stride=u16(pos+2),count=u16(pos+4);
        if(count==0) return in.done();
        if(count>256) throw new Input.Bad("ROW_LIMIT");
        check(stride==(wide?56:32));
        int first=in.span(word(wide?32:28),(long)count*stride);
        Segment dynamic=null;
        List<Segment> loads=new ArrayList<>();
        for(int i=0;i<count;i++) {
            Input.cancel();
            int p=first+stride*i,kind=b.getInt(p);
            if(kind!=1 && kind!=2) continue;
            var seg=new Segment(word(p+(wide?8:4)),word(p+(wide?16:8)),word(p+(wide?32:16)));
            check(seg.offset()<=in.size && seg.length()<=in.size-seg.offset());
            if(kind==1) loads.add(seg);
            else dynamic=seg;
        }
        if(dynamic!=null) dependencies(dynamic,loads);
        return in.done();
    }

    private record Segment(long offset,long address,long length) {}

    private void dependencies(Segment dynamic,List<Segment> segments) {
        int bytes=wide?8:4;
        long rows=dynamic.length()/(2*bytes);
        long address=-1,length=0;
        List<Long> needed=new ArrayList<>();
        boolean end=false;
        for(int i=0;i<Math.min(4096,rows);i++) {
            Input.cancel();
            int p=in.span(dynamic.offset()+2L*i*bytes,2*bytes);
            long tag=word(p);
            if(tag==0) { end=true; break; }
            if(tag==1) needed.add(word(p+bytes));
            else if(tag==5) address=word(p+bytes);
            else if(tag==10) length=word(p+bytes);
        }
        if(!end && rows>4096) throw new Input.Bad("ROW_LIMIT");
        check(end);
        if(needed.isEmpty()) return;
        check(address>=0 && length>0);
        for(Segment segment:segments) {
            long delta=address-segment.address();
            if(delta<0 || delta>segment.length() || length>segment.length()-delta) continue;
            int start=in.span(segment.offset()+delta,length);
            for(int i=0;i<Math.min(128,needed.size());i++) {
                long n=needed.get(i);
                check(n<length);
                int p=start+(int)n;
                String library=in.cstring(p,start+(int)length);
                in.symbol("LIBRARY","elf.needed",library,p,library.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
            }
            if(needed.size()>128) in.warning("ROW_LIMIT");
            return;
        }
        throw new Input.Bad("INVALID_STRUCTURE");
    }

    private int u16(int p) { return Short.toUnsignedInt(b.getShort(p)); }
    private long word(int p) {
        long value=wide?b.getLong(p):Integer.toUnsignedLong(b.getInt(p));
        check(value>=0);
        return value;
    }
}
