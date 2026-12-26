package openthedoor.scan.formats;

import openthedoor.scan.Modules.Detection;

import java.nio.charset.StandardCharsets;
import java.util.*;

import static openthedoor.scan.formats.Input.check;

/** PE/COFF, ECMA-335 metadata and an explicit IL2CPP table subset. No instruction reads. */
final class Managed {
    private Managed() {}

    static Detection pe(Input in) {
        in.mark("MZ","NATIVE");
        int header=in.span(in.u32(0x3c),24);
        check(header>=64 && in.magic(header,"PE\0\0"));
        in.mark("PE","NATIVE");
        int machine=in.u16(header+4), count=in.u16(header+6);
        int optional=header+24, optSize=in.u16(header+20), flags=in.u16(header+22);
        check(count>0 && count<=96);
        in.cpu=switch(machine) {
            case 0x014c -> "x86"; case 0x8664 -> "x86-64";
            case 0x1c0,0x1c2,0x1c4 -> "ARM"; case 0xaa64 -> "ARM64"; default -> "UNKNOWN";
        };
        in.span(optional,optSize+40L*count);
        int kind=in.u16(optional);
        check(kind==0x10b || kind==0x20b);
        int dirs=kind==0x10b ? 96 : 112;
        check(optSize>=dirs);
        String image=(flags&0x2000)!=0?"DLL":(flags&2)!=0?"EXE":"PE";
        in.mark(image,"NATIVE");
        in.meta("pe.machine",in.cpu,header+4,2);
        in.meta("pe.sections",count,header+6,2);
        in.meta("pe.image",image,header+22,2);
        if (in.u32(optional+dirs-4)<15) return in.done();
        check(optSize>=dirs+15*8);
        int directory=optional+dirs+14*8;
        if (in.u32(directory)==0) return in.done();
        check(in.u32(directory+4)>=72);
        int sections=optional+optSize;
        int clr=rva(in,sections,count,in.u32(directory),72);
        check(in.u32(clr)>=72);
        long length=in.u32(clr+12);
        check(length>=20 && length<=Integer.MAX_VALUE);
        int md=rva(in,sections,count,in.u32(clr+8),length);
        check(in.magic(md,"BSJB"));
        in.mark(".NET","ASSEMBLY");
        int runtimeFlags=in.i32(clr+16);
        if((runtimeFlags&3)==1 && machine==0x14c) in.cpu="AnyCPU";
        in.meta("cli.flags",Integer.toUnsignedString(runtimeFlags),clr+16,4);
        in.meta("cli.cpu",in.cpu,clr+16,4);
        cli(in,md,(int)length);
        return in.done();
    }

    private static int rva(Input in,int sections,int count,long address,long length) {
        for(int i=0;i<count;i++) {
            int p=sections+i*40;
            long delta=address-in.u32(p+12);
            if(delta>=0 && delta+length<=in.u32(p+16)) return in.span(in.u32(p+20)+delta,length);
        }
        throw new Input.Bad("PE_RVA");
    }

    private record Range(int start,int length) {
        int end() { return start+length; }
        int at(int index,int bytes) {
            check(index>=0 && bytes>=0 && bytes<=length-index);
            return start+index;
        }
        String text(Input in,int idx) { return in.cstring(at(idx,1),end()); }
        int rows(Input in,int stride) {
            return Math.max(0,Math.min(end(),in.b.length)-start)/stride;
        }
    }

    private static void cli(Input in,int md,int length) {
        int versionLength=in.index(md+12);
        check(versionLength>0 && versionLength<=256 && versionLength<=length-20);
        in.meta("cli.version",in.cstring(md+16,md+16+versionLength),md+16,versionLength);
        int p=md+16+((versionLength+3)&~3);
        int streams=in.u16(p+2);
        check(streams>0 && streams<=32);
        p+=4;
        Map<String,Range> ranges=new HashMap<>();
        for(int i=0;i<streams;i++) {
            check(p+8<=md+length);
            int off=in.index(p),n=in.index(p+4);
            check(n<=length-off);
            String name=in.cstring(p+8,Math.min(p+40,md+length));
            check(!name.isEmpty() && ranges.put(name,new Range(md+off,n))==null);
            p+=8+((name.length()+4)&~3);
            check(p<=md+length);
        }
        Range tables=ranges.get("#~"),strings=ranges.get("#Strings");
        if(tables==null || strings==null) throw new Input.Bad("CLI_STREAM_LAYOUT");
        new Tables(in,strings,tables).emit();
        Range literals=ranges.get("#US");
        if (literals!=null) userStrings(in,literals);
    }

    private static void userStrings(Input in,Range heap) {
        int p=heap.start()+1;
        for(int i=0;p<heap.end() && i<256;i++) {
            int first=in.u8(p++);
            if (first==0) return;
            int n=first;
            if ((first&0x80)!=0) {
                if((first&0xc0)==0x80) n=((first&63)<<8)|in.u8(p++);
                else {
                    check((first&0xe0)==0xc0);
                    n=((first&31)<<24)|(in.u8(p)<<16)|in.be16(p+1);
                    p+=3;
                }
            }
            check((n&1)!=0 && n<=heap.end()-p);
            if(n<=1025) in.literal("CLI_LITERAL",new String(in.b,p,n-1,StandardCharsets.UTF_16LE),p,n-1,"UTF-16LE");
            else in.warning("FIELD_OMITTED");
            p+=n;
        }
        if(p<heap.end()) in.warning("ROW_LIMIT");
    }

    /** Offsets of ordinary optimized tables through AssemblyRef, ECMA-335 II.22 and II.24. */
    private static final class Tables {
        private final Input in;
        private final Range strings;
        private final int[] rows=new int[64], base=new int[36], stride=new int[36];
        private final int str,blob,guid;
        private boolean limited;

        Tables(Input in,Range strings,Range tables) {
            this.in=in;
            this.strings=strings;
            int t=tables.at(0,24), heaps=in.u8(t+6);
            check((heaps&0x40)==0); // unusual extra table headers require another layout
            str=(heaps&1)==0?2:4;
            guid=(heaps&2)==0?2:4;
            blob=(heaps&4)==0?2:4;
            int p=t+24;
            for(int i=0;i<64;i++) if((in.u8(t+8+i/8)&(1<<(i%8)))!=0) {
                check(p+4<=tables.end());
                rows[i]=in.index(p);
                p+=4;
            }
            for(int i=0;i<36;i++) {
                base[i]=p;
                stride[i]=width(i);
                long bytes=(long)rows[i]*stride[i];
                check(bytes<=tables.end()-p);
                p+=(int)bytes;
            }
        }

        private int simple(int table) { return rows[table]<65536 ? 2 : 4; }
        private int coded(int bits,int... ids) {
            for(int id:ids) if(rows[id]>=(1<<(16-bits))) return 4;
            return 2;
        }
        private int width(int table) {
            int type=coded(2,2,1,27);
            return switch (table) {
                case 0 -> 2+str+guid*3;
                case 1 -> coded(2,0,26,35,1)+2*str;
                case 2 -> 4+2*str+type+simple(4)+simple(6);
                case 3 -> simple(4);
                case 4 -> 2+str+blob;
                case 5 -> simple(6);
                case 6 -> 8+str+blob+simple(8);
                case 7 -> simple(8);
                case 8 -> 4+str;
                case 9 -> simple(2)+type;
                case 10 -> coded(3,2,1,26,6,27)+str+blob;
                case 11 -> 2+coded(2,4,8,23)+blob;
                case 12 -> coded(5,6,4,1,2,8,9,10,0,14,23,20,17,26,27,32,35,38,39,40,42,44,43)
                        +coded(3,6,10)+blob;
                case 13 -> coded(1,4,8)+blob;
                case 14 -> 2+coded(2,2,6,32)+blob;
                case 15 -> 6+simple(2);
                case 16 -> 4+simple(4);
                case 17,27 -> blob;
                case 18 -> simple(2)+simple(20);
                case 19 -> simple(20);
                case 20 -> 2+str+type;
                case 21 -> simple(2)+simple(23);
                case 22 -> simple(23);
                case 23 -> 2+str+blob;
                case 24 -> 2+simple(6)+coded(1,20,23);
                case 25 -> simple(2)+2*coded(1,6,10);
                case 26 -> str;
                case 28 -> 2+coded(1,4,6)+str+simple(26);
                case 29 -> 4+simple(4);
                case 30 -> 8;
                case 31,33 -> 4;
                case 32 -> 16+blob+str*2;
                case 34 -> 12;
                case 35 -> 12+2*blob+2*str;
                default -> throw new Input.Bad("CLI_TABLE");
            };
        }
        private int number(int p,int width) { return width==2?in.u16(p):in.index(p); }
        private String name(int p) { return strings.text(in,number(p,str)); }
        private int take(int table,int max) {
            limited|=rows[table]>max;
            return Math.min(rows[table],max);
        }
        void emit() {
            in.meta("cli.types",rows[2],-1,0);
            in.meta("cli.methods",rows[6],-1,0);
            check(rows[32]<=1);
            if(rows[32]==1) {
                int a=base[32];
                in.symbol("ASSEMBLY","cli.assembly",name(a+16+blob),a,stride[32]);
                in.meta("cli.assemblyVersion",in.u16(a+4)+"."+in.u16(a+6)+"."+in.u16(a+8)+"."+in.u16(a+10),a+4,8);
            }
            for(int i=0;i<take(35,128);i++) {
                int p=base[35]+i*stride[35];
                in.symbol("LIBRARY","cli.assemblyRef",name(p+12+blob),p,stride[35]);
            }
            Set<String> namespaces=new HashSet<>();
            for(int i=0;i<take(1,192);i++) {
                int p=base[1]+i*stride[1];
                String ns=name(p+stride[1]-str);
                if(!ns.isEmpty() && namespaces.add(ns)) in.symbol("NAMESPACE","cli.typeRef",ns,p,stride[1]);
            }
            int methods=0;
            for(int i=0;i<take(2,384);i++) {
                int p=base[2]+i*stride[2];
                String ns=name(p+4+str),type=qualified(ns,name(p+4));
                if(!ns.isEmpty() && namespaces.add(ns)) in.symbol("NAMESPACE","cli.namespace",ns,p,stride[2]);
                in.symbol("CLASS","cli.type",type,p,stride[2]);
                int field=p+stride[2]-simple(6);
                int start=number(field,simple(6));
                int end=i+1<rows[2]?number(field+stride[2],simple(6)):rows[6]+1;
                check(start>=1 && start<=end && end<=rows[6]+1);
                for(int j=start;j<end && methods<512;j++,methods++) {
                    int m=base[6]+(j-1)*stride[6];
                    in.symbol("METHOD","cli.method",type+"::"+name(m+8),m,stride[6]);
                }
            }
            if(limited || methods<rows[6]) in.warning("ROW_LIMIT");
        }
    }

    private static String qualified(String ns,String name) { return ns.isEmpty()?name:ns+"."+name; }

    private static Range section(Input in,int id,int stride) {
        int header=8+id*8;
        int start=in.index(header), length=in.index(header+4);
        check((length==0 || start>=256) && length%stride==0 && (long)start+length<=Math.min(in.size,Integer.MAX_VALUE));
        return new Range(start,length);
    }

    static Detection il2cpp(Input in) {
        in.mark("IL2CPP","METADATA");
        int version=in.index(4);
        in.meta("il2cpp.version",version,4,4);
        if(version!=27 && version!=29 && version!=31) {
            in.warning("UNSUPPORTED_IL2CPP_VERSION");
            return in.result("RECOGNIZED");
        }
        in.span(0,256);
        int methodBytes=version==31?36:32;
        Range literals=section(in,0,8),data=section(in,1,1),strings=section(in,2,1);
        Range methods=section(in,5,methodBytes),types=section(in,19,88),images=section(in,20,40);
        check(strings.length()>0 && images.length()>0);
        int end=0;
        for(Range range:List.of(literals,data,strings,methods,types,images)) if(range.length()>0) {
            check(range.start()>=end);
            end=range.end();
        }
        int nImages=images.length()/40, nTypes=types.length()/88, nMethods=methods.length()/methodBytes;
        in.meta("il2cpp.images",nImages,172,4);
        in.meta("il2cpp.types",nTypes,164,4);
        in.meta("il2cpp.methods",nMethods,52,4);
        int visibleImages=images.rows(in,40),visibleTypes=types.rows(in,88),visibleMethods=methods.rows(in,methodBytes);
        if(visibleImages<nImages || visibleTypes<nTypes || visibleMethods<nMethods) in.warning("OUT_OF_WINDOW");
        for(int i=0;i<Math.min(128,visibleImages);i++) {
            int p=images.start()+40*i;
            check((long)in.index(p+8)+in.index(p+12)<=nTypes);
            in.symbol("ASSEMBLY","il2cpp.image",strings.text(in,in.index(p)),p,40);
        }
        Set<String> namespaces=new HashSet<>();
        for(int i=0;i<Math.min(384,visibleTypes);i++) {
            int p=types.start()+88*i;
            String name=strings.text(in,in.index(p)),ns=strings.text(in,in.index(p+4));
            if(!ns.isEmpty() && namespaces.add(ns)) in.symbol("NAMESPACE","il2cpp.namespace",ns,p,88);
            in.symbol("CLASS","il2cpp.type",qualified(ns,name),p,88);
        }
        for(int i=0;i<Math.min(512,visibleMethods);i++) {
            int p=methods.start()+methodBytes*i;
            int owner=in.index(p+4);
            check(owner<nTypes);
            if(owner>=visibleTypes) continue;
            int type=types.start()+owner*88;
            String name=strings.text(in,in.index(type)),ns=strings.text(in,in.index(type+4));
            String method=strings.text(in,in.index(p));
            in.symbol("METHOD","il2cpp.method",qualified(ns,name)+"::"+method,p,methodBytes);
        }
        if(nImages>128 || nTypes>384 || nMethods>512 || literals.length()/8>256) in.warning("ROW_LIMIT");
        for(int i=0;i<Math.min(256,literals.length()/8);i++) {
            int p=literals.start()+8*i;
            int bytes=in.index(p),offset=data.at(in.index(p+4),bytes);
            if(bytes<=512) in.literal("IL2CPP_LITERAL",in.utf8(offset,bytes),offset,bytes,"UTF-8");
            else in.warning("FIELD_OMITTED");
        }
        return in.done();
    }
}
