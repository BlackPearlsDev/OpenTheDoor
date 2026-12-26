package openthedoor.scan.formats;

import openthedoor.scan.Modules.Detection;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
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
    }

    private static void cli(Input in,int md,int length) {
        int versionLength=in.index(md+12);
        check(versionLength>0 && versionLength<=256 && versionLength<=length-20);
        in.meta("cli.version",in.cstring(md+16,md+16+versionLength),md+16,versionLength);
        int p=md+16+((versionLength+3)&~3);
        check(p<=md+length-4);
        int streams=in.u16(p+2);
        check(streams>0 && streams<=32);
        p+=4;
        Map<String,Range> ranges=new HashMap<>();
        for(int i=0;i<streams;i++) {
            check(p+8<=md+length);
            int off=in.index(p),n=in.index(p+4);
            check(n<=length-off);
            String name=in.cstring(p+8,Math.min(p+40,md+length));
            check(name.matches("[!-~]{1,31}") && ranges.put(name,new Range(md+off,n))==null);
            p+=8+((name.length()+4)&~3);
            check(p<=md+length);
        }
        Range tables=ranges.get("#~"),strings=ranges.get("#Strings");
        if(tables==null || strings==null || ranges.containsKey("#-")) throw new Input.Bad("CLI_STREAM_LAYOUT");
        for(Range range:ranges.values().stream().sorted(Comparator.comparingInt(Range::start)).toList()) {
            if(range.length()==0) continue;
            if(range.start()<p) throw new Input.Bad("CLI_STREAM_LAYOUT");
            p=range.end();
        }
        check(in.u8(strings.at(0,1))==0);
        Tables reader=new Tables(in,strings,tables,ranges.get("#Blob"));
        Range literals=ranges.get("#US");
        if(literals!=null && literals.length()>0) userStrings(in,literals);
        reader.emit();
    }

    /** Compressed unsigned integers, ECMA-335 II.23.2. Never read beyond the containing heap or blob. */
    private static final class Cursor {
        private final Input in;
        private final int end;
        private int p;

        Cursor(Input in,Range range) {
            this.in=in;
            p=range.start();
            end=range.end();
        }
        int next() {
            check(p<end);
            return in.u8(p++);
        }
        int compressed() {
            int first=next();
            if(first<128) return first;
            if(first<192) {
                int value=((first&63)<<8)|next();
                check(value>=128);
                return value;
            }
            check(first<224);
            int value=((first&31)<<24)|(next()<<16)|(next()<<8)|next();
            check(value>=16384);
            return value;
        }
        Range payload() {
            int length=compressed();
            check(length<=end-p);
            Range range=new Range(p,length);
            p+=length;
            return range;
        }
    }

    private static void userStrings(Input in,Range heap) {
        Cursor c=new Cursor(in,heap);
        check(c.next()==0);
        boolean omitted=false;
        for(int i=0;c.p<c.end && i<256;i++) {
            Input.cancel();
            Range value=c.payload();
            if(value.length()==0) break;
            int n=value.length()-1;
            check((n&1)==0 && in.u8(value.end()-1)<=1);
            if(n>1024) { omitted=true; continue; }
            try {
                String s=StandardCharsets.UTF_16LE.newDecoder().decode(ByteBuffer.wrap(in.b,value.start(),n)).toString();
                in.literal("CLI_LITERAL",s,value.start(),n,"UTF-16LE");
            } catch(CharacterCodingException invalid) { omitted=true; }
        }
        if(omitted) in.warning("FIELD_OMITTED");
        if(c.p<heap.end() && in.u8(c.p)!=0) in.warning("ROW_LIMIT");
    }

    /** Offsets of ordinary optimized tables through AssemblyRef, ECMA-335 II.22 and II.24. */
    private static final class Tables {
        private final Input in;
        private static final int[] ATTRIBUTE_TARGETS={6,4,1,2,8,9,10,0,14,23,20,17,26,27,32,35,38,39,40,42,44,43};
        private static final int[] MEMBER_OWNERS={2,1,26,6,27};
        private final Range strings,blobs;
        private final int[] counts=new int[64];
        private final int[] rows=new int[64], base=new int[36], stride=new int[36];
        private final int str,blob,guid,validMask;
        private boolean limited,badSignature,badAttribute;

        Tables(Input in,Range strings,Range tables,Range blobs) {
            this.blobs=blobs;
            if(blobs!=null && blobs.length()>0) check(in.u8(blobs.start())==0);
            this.in=in;
            this.strings=strings;
            int t=tables.at(0,24), heaps=in.u8(t+6);
            check((heaps&0x40)==0); // unusual extra table headers require another layout
            str=(heaps&1)==0?2:4;
            guid=(heaps&2)==0?2:4;
            blob=(heaps&4)==0?2:4;
            validMask=t+8;
            int p=t+24;
            for(int i=0;i<64;i++) if((in.u8(t+8+i/8)&(1<<(i%8)))!=0) {
                check(p+4<=tables.end());
                counts[i]=p;
                rows[i]=in.index(p);
                p+=4;
            }
            if(rows[3]!=0 || rows[5]!=0 || rows[7]!=0) throw new Input.Bad("CLI_TABLE");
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
                case 10 -> coded(3,MEMBER_OWNERS)+str+blob;
                case 11 -> 2+coded(2,4,8,23)+blob;
                case 12 -> coded(5,ATTRIBUTE_TARGETS)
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
        // Metadata table row identifiers start at one. A coded index includes
        // the target table in its low bits, independently of its storage width.
        private int row(int table,int id) {
            check(id>0 && id<=rows[table]);
            return base[table]+(id-1)*stride[table];
        }
        private int target(int value,int bits,int... tables) {
            int tag=value&((1<<bits)-1);
            check(tag<tables.length && (value>>>bits)>0 && (value>>>bits)<=rows[tables[tag]]);
            return tables[tag];
        }
        private String requiredName(int field) {
            String result=name(field);
            check(!result.isBlank());
            return result;
        }
        private String typeName(int table,int id) {
            if(table==27) return "TypeSpec["+id+"]";
            int p=row(table,id)+(table==1 ? stride[1]-2*str : 4);
            return qualified(name(p+str),requiredName(p));
        }
        private int firstMethod(int id) {
            return number(row(2,id)+stride[2]-simple(6),simple(6));
        }
        private String methodName(int id) {
            int low=1,high=rows[2];
            while(low<=high) {
                int mid=(low+high)>>>1;
                if(firstMethod(mid)<=id) low=mid+1;
                else high=mid-1;
            }
            return typeName(2,high)+"::"+requiredName(row(6,id)+8);
        }
        private String member(int id) {
            int p=row(10,id), width=stride[10]-str-blob;
            int parent=number(p,width), rid=parent>>>3;
            String owner=switch(target(parent,3,MEMBER_OWNERS)) {
                case 26 -> requiredName(row(26,rid));
                case 6 -> methodName(rid);
                case 2 -> typeName(2,rid);
                case 1 -> typeName(1,rid);
                default -> typeName(27,rid);
            };
            return owner+"::"+requiredName(p+width);
        }
        private Range payload(int field) {
            int index=number(field,blob);
            check(index>0 && blobs!=null);
            return new Cursor(in,new Range(blobs.at(index,1),blobs.length()-index)).payload();
        }

        // Only identify the constructor and target. Attribute arguments may
        // contain credentials or personal data and are intentionally not read.
        private void attribute(int p) {
            int parentWidth=coded(5,ATTRIBUTE_TARGETS), ctorWidth=coded(3,6,10);
            int parent=number(p,parentWidth), id=parent>>>5;
            int table=target(parent,5,ATTRIBUTE_TARGETS);
            int constructor=number(p+parentWidth,ctorWidth);
            String ctor=switch(constructor&7) {
                case 2 -> methodName(constructor>>>3);
                case 3 -> member(constructor>>>3);
                default -> throw new Input.Bad("CLI_ATTRIBUTE");
            };
            check(ctor.endsWith("::.ctor"));
            Range value=payload(p+parentWidth+ctorWidth);
            check(value.length()>=4 && in.u16(value.start())==1);
            String target=switch(table) {
                case 2 -> typeName(2,id);
                case 6 -> methodName(id);
                case 32 -> requiredName(row(32,id)+16+blob);
                default -> "Table["+table+"]["+id+"]";
            };
            in.meta("cli.attribute",target+" ["+ctor.substring(0,ctor.length()-7)+"]",p,stride[12]);
        }

        private String codedType(Cursor c) {
            int token=c.compressed();
            return typeName(target(token,2,2,1,27),token>>>2);
        }
        private String signatureType(Cursor c,int depth,boolean allowVoid) {
            check(depth<=6);
            return switch(c.next()) {
                case 1 -> { check(allowVoid); yield "void"; }
                case 2 -> "bool"; case 3 -> "char"; case 4 -> "int8"; case 5 -> "uint8";
                case 6 -> "int16"; case 7 -> "uint16"; case 8 -> "int32"; case 9 -> "uint32";
                case 10 -> "int64"; case 11 -> "uint64"; case 12 -> "float32"; case 13 -> "float64";
                case 14 -> "string";
                case 15 -> signatureType(c,depth+1,true)+"*";
                case 16 -> "ref "+signatureType(c,depth+1,false);
                case 17,18 -> codedType(c);
                case 19 -> "!"+c.compressed();
                case 21 -> {
                    int kind=c.next();
                    check(kind==17 || kind==18);
                    String type=codedType(c);
                    int n=c.compressed();
                    check(n>0 && n<=16);
                    StringJoiner args=new StringJoiner(", ",type+"<",">");
                    for(int i=0;i<n;i++) args.add(signatureType(c,depth+1,false));
                    yield args.toString();
                }
                case 22 -> "typedref";
                case 24 -> "native int"; case 25 -> "native uint"; case 28 -> "object";
                case 29 -> signatureType(c,depth+1,false)+"[]";
                case 30 -> "!!"+c.compressed();
                default -> throw new Input.Bad("CLI_SIGNATURE");
            };
        }
        private void signature(int p,String method) {
            Range value=payload(p+8+str);
            check(value.length()<=256);
            Cursor c=new Cursor(in,value);
            int flags=c.next();
            check((flags&0x8f)==0);
            if((flags&16)!=0) {
                int arity=c.compressed();
                check(arity>0);
                method+="<"+arity+">";
            }
            int n=c.compressed();
            check(n<=16);
            String returns=signatureType(c,0,true);
            StringJoiner result=new StringJoiner(", ",method+"(",") -> "+returns);
            for(int i=0;i<n;i++) result.add(signatureType(c,0,false));
            check(c.p==c.end);
            in.meta("cli.signature",result,value.start(),value.length());
        }

        private void count(String key,int table) {
            int p=counts[table];
            in.meta(key,rows[table],p!=0 ? p : validMask,p!=0 ? 4 : 8);
        }

        void emit() {
            count("cli.types",2);
            count("cli.methods",6);
            count("cli.references",35);
            count("cli.attributes",12);
            check(rows[32]<=1);
            if(rows[32]==1) {
                int a=base[32];
                in.symbol("ASSEMBLY","cli.assembly",requiredName(a+16+blob),a,stride[32]);
                in.meta("cli.assemblyVersion",in.u16(a+4)+"."+in.u16(a+6)+"."+in.u16(a+8)+"."+in.u16(a+10),a+4,8);
            }
            for(int i=0;i<take(35,128);i++) {
                int p=base[35]+i*stride[35];
                in.symbol("LIBRARY","cli.assemblyRef",requiredName(p+12+blob),p,stride[35]);
            }
            Set<String> namespaces=new HashSet<>();
            for(int i=0;i<take(1,192);i++) {
                int p=base[1]+i*stride[1];
                int scope=number(p,stride[1]-2*str);
                if(scope!=0) target(scope,2,0,26,35,1);
                String ns=name(p+stride[1]-str);
                in.symbol("LIBRARY","cli.typeReference",typeName(1,i+1),p,stride[1]);
                if(!ns.isEmpty() && namespaces.add(ns)) in.symbol("NAMESPACE","cli.typeRef",ns,p,stride[1]);
            }
            for(int i=0;i<take(10,128);i++) {
                int p=base[10]+i*stride[10];
                in.symbol("LIBRARY","cli.memberRef",member(i+1),p,stride[10]);
            }
            for(int i=0;i<take(12,128);i++) {
                try { attribute(base[12]+i*stride[12]); }
                catch(Input.Bad e) {
                    if(e.getMessage().equals("FACT_LIMIT")) throw e;
                    badAttribute=true;
                }
            }
            int methods=0;
            check(rows[2]==0 ? rows[6]==0 : firstMethod(1)==1);
            for(int i=0;i<take(2,384);i++) {
                int p=base[2]+i*stride[2];
                String ns=name(p+4+str),type=typeName(2,i+1);
                if(!ns.isEmpty() && namespaces.add(ns)) in.symbol("NAMESPACE","cli.namespace",ns,p,stride[2]);
                in.symbol("CLASS","cli.type",type,p,stride[2]);
                int start=firstMethod(i+1);
                int end=i+1<rows[2] ? firstMethod(i+2) : rows[6]+1;
                check(start>=1 && start<=end && end<=rows[6]+1);
                for(int j=start;j<end && methods<512;j++,methods++) {
                    int m=base[6]+(j-1)*stride[6];
                    String method=type+"::"+requiredName(m+8);
                    in.symbol("METHOD","cli.method",method,m,stride[6]);
                    if(number(m+8+str,blob)!=0 || blobs!=null) {
                        if(methods>=128) { limited=true; continue; }
                        try { signature(m,method); }
                        catch(Input.Bad e) {
                            if(e.getMessage().equals("FACT_LIMIT")) throw e;
                            badSignature=true;
                        }
                    }
                }
            }
            if(limited || methods<rows[6]) in.warning("ROW_LIMIT");
            if(badAttribute) in.warning("CLI_ATTRIBUTE");
            if(badSignature) in.warning("CLI_SIGNATURE");
        }
    }

    private static String qualified(String ns,String name) { return ns.isEmpty()?name:ns+"."+name; }

    static Detection il2cpp(Input in) { return Il2CppMetadata.read(in); }
}
