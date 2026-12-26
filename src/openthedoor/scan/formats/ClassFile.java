package openthedoor.scan.formats;

import openthedoor.scan.Modules.Detection;
import java.util.*;

import static openthedoor.scan.formats.Input.check;

/** JVM class constant indexes and member declarations. Attribute bodies are skipped. */
final class ClassFile {
    private final Input in;
    private final int[] entries;
    private boolean omitted;

    ClassFile(Input in) {
        this.in=in;
        in.mark("CLASS","CODE");
        int major=in.be16(6),count=in.be16(8);
        check(major>=45 && count>1);
        in.meta("jvm.major",major,6,2);
        in.meta("jvm.constants",count-1,8,2);
        if(major>70) throw new Input.Bad("UNSUPPORTED_CLASS_VERSION");
        if(count>16384) throw new Input.Bad("ROW_LIMIT");
        entries=new int[count];
    }

    Detection read() {
        int p=10;
        for(int i=1;i<entries.length;i++) {
            Input.cancel();
            entries[i]=p;
            int tag=in.u8(p++);
            int length=switch(tag) {
                case 1 -> 2+in.be16(p);
                case 7,8,16,19,20 -> 2;
                case 15 -> 3;
                case 3,4,9,10,11,12,17,18 -> 4;
                case 5,6 -> {
                    check(++i<entries.length);
                    yield 8;
                }
                default -> throw new Input.Bad("INVALID_STRUCTURE");
            };
            p=in.span(p,length)+length;
        }
        int self=in.be16(p+2);
        String owner=className(self);
        in.symbol("CLASS","jvm.class",owner,p+2,2);
        int interfaces=in.be16(p+6);
        p+=8+interfaces*2;
        p=members(p,owner,false);
        p=members(p,owner,true);
        p=attributes(p);
        check(p==in.size);
        Set<String> namespaces=new LinkedHashSet<>();
        for(int i=1;i<entries.length;i++) {
            Input.cancel();
            int cp=entries[i];
            if(cp==0 || in.u8(cp)!=7) continue;
            String name=className(i);
            if(name.startsWith("[") || name.lastIndexOf('.')<1) continue;
            String ns=name.substring(0,name.lastIndexOf('.'));
            if(namespaces.add(ns)) in.symbol("NAMESPACE","jvm.classRef",ns,cp,3);
            if(namespaces.size()>=256) { omitted=true; break; }
        }
        int literals=0;
        for(int i=1;i<entries.length;i++) {
            Input.cancel();
            int cp=entries[i];
            if(cp==0 || in.u8(cp)!=8) continue;
            if(++literals>256) { omitted=true; break; }
            int id=in.be16(cp+1);
            String value=string(id);
            int header=entries[id]+1;
            in.literal("JVM_LITERAL",value,header+2,in.be16(header),"MUTF-8");
        }
        if(omitted) in.warning("ROW_LIMIT");
        return in.done();
    }

    private int members(int countOffset,String owner,boolean methods) {
        int count=in.be16(countOffset),p=countOffset+2;
        if(count>4096) throw new Input.Bad("ROW_LIMIT");
        if(methods) in.meta("jvm.methods",count,countOffset,2);
        for(int i=0;i<count;i++) {
            Input.cancel();
            if(methods && i<512) {
                String name=string(in.be16(p+2));
                if(!name.isEmpty() && !owner.isEmpty()) in.symbol("METHOD","jvm.method",owner+"::"+name,p,8);
            } else if(methods) omitted=true;
            p=attributes(p+6);
        }
        return p;
    }

    private int attributes(int countOffset) {
        int count=in.be16(countOffset),p=countOffset+2;
        if(count>128) throw new Input.Bad("ROW_LIMIT");
        for(int i=0;i<count;i++) {
            long length=Integer.toUnsignedLong(Integer.reverseBytes(in.i32(p+2)));
            p=in.span(p+6,length)+(int)length;
        }
        return p;
    }

    private int constant(int id,int kind) {
        check(id>=1 && id<entries.length && entries[id]!=0 && in.u8(entries[id])==kind);
        return entries[id]+1;
    }

    private String className(int id) {
        return string(in.be16(constant(id,7))).replace('/','.');
    }

    private String string(int id) {
        int header=constant(id,1),len=in.be16(header);
        if(len>1536) { omitted=true; return ""; }
        return in.modifiedUtf8(header+2,len);
    }
}
