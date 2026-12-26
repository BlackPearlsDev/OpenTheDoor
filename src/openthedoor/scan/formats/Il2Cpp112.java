package openthedoor.scan.formats;

import java.util.*;

import openthedoor.scan.formats.Il2CppMetadata.Section;
import static openthedoor.scan.formats.Input.check;

/**
 * Unity metadata v112. Accept one verified family of packed variable-width
 * indices. Other widths require a separate validation corpus.
 */
final class Il2Cpp112 {
    private static final int HEADER=548;
    private static final int LITERALS=0, DATA=1, STRINGS=2, SIGS=5, METHODS=6,
            PARAMETERS=11, TYPES=20, IMAGES=23, ASSEMBLIES=24, REFS=26;
    private final Input in;
    private final Section[] sections=new Section[45];
    private final int[] counts=new int[45];
    private boolean limited,omitted;

    Il2Cpp112(Input in) {
        this.in=in;
        in.span(0,HEADER);
        int end=HEADER;
        for(int i=0;i<sections.length;i++) {
            int p=8+12*i, start=in.index(p),length=in.index(p+4);
            counts[i]=in.index(p+8);
            check((long)start+length<=Math.min(in.size,Integer.MAX_VALUE));
            check(start>=end && (start&3)==0);
            sections[i]=new Section(start,length,1);
            end=start+length;
        }
        // Event indices fit in a byte. TypeDef, MethodDef, Parameter,
        // Field, Property, GenericContainer, NestedType and InterfaceOffset
        // indices occupy two bytes. InterfaceOffset has a 4-byte offset
        // alongside its runtime type index, proving the latter's width.
        layout(sections[0].start()==HEADER && counts[3]<=255 && counts[19]!=0);
        for(int i:new int[]{4,METHODS,PARAMETERS,12,15,16,19,TYPES})
            layout(counts[i]>255 && counts[i]<=65535);
        fixed(LITERALS,4);
        fixed(METHODS,20);
        fixed(PARAMETERS,4);
        fixed(12,6);
        fixed(17,2);
        fixed(19,6);
        fixed(TYPES,57);
        fixed(IMAGES,66);
        fixed(ASSEMBLIES,68);
        fixed(REFS,4);
        layout(counts[LITERALS]==(long)counts[DATA]+1 && counts[IMAGES]>0 && counts[IMAGES]==counts[ASSEMBLIES]);
        check(sections[STRINGS].length()>0 && sections[SIGS].length()>0);
    }

    private static void layout(boolean valid) {
        if(!valid) throw new Input.Bad("IL2CPP_LAYOUT");
    }
    private void fixed(int slot,int stride) {
        layout(sections[slot].length()==(long)counts[slot]*stride);
        sections[slot]=sections[slot].rowsOf(stride);
    }

    private String text(int field) {
        Section heap=sections[STRINGS];
        return in.cstring(heap.at(in.index(field),1),heap.end());
    }
    private String name(int field) {
        String value=text(field);
        check(!value.isBlank());
        return value;
    }
    private void count(String key,int slot) { in.meta(key,counts[slot],16+12*slot,4); }
    private int take(int slot,int cap) {
        limited|=counts[slot]>cap;
        return Math.min(cap,counts[slot]);
    }

    void read() {
        in.meta("il2cpp.layout","112/57/20/66/68",0,HEADER);
        count("il2cpp.literals",DATA);
        count("il2cpp.types",TYPES);
        count("il2cpp.methods",METHODS);
        count("il2cpp.parameters",PARAMETERS);
        count("il2cpp.images",IMAGES);
        count("il2cpp.assemblies",ASSEMBLIES);
        literals();
        List<Integer> images=new ArrayList<>();
        int refBudget=128;
        for(int i=0,n=take(IMAGES,128);i<n;i++) {
            int p=sections[IMAGES].row(i), assembly=in.index(p+4);
            int a=sections[ASSEMBLIES].row(assembly);
            check(in.index(a)==i);
            int start=in.i32(a+12), count=in.index(a+16);
            sections[REFS].range(start,count);
            int first=in.u16(p+8), types=in.index(p+10);
            sections[TYPES].range(first==65535 ? -1 : first,types);
            String owner=name(a+20);
            in.symbol("ASSEMBLY","il2cpp.image",name(p),p,66);
            in.symbol("ASSEMBLY","il2cpp.assembly",owner,a,68);
            int v=a+44;
            in.meta("il2cpp.assemblyVersion",in.i32(v)+"."+in.i32(v+4)+"."+in.i32(v+8)+"."+in.i32(v+12),v,16);
            for(int j=0;j<count;j++) {
                if(refBudget--<=0) { limited=true; break; }
                int ref=sections[REFS].row(start+j);
                int target=sections[ASSEMBLIES].row(in.index(ref));
                in.symbol("LIBRARY","il2cpp.assemblyRef",name(target+20),ref,4);
            }
            // Game-owned declarations commonly follow thousands of runtime
            // types. Keep original indices while sampling this image first.
            if(owner.equals("Assembly-CSharp")) images.addFirst(p);
            else images.add(p);
        }
        declarations(images);
        if(omitted) in.warning("FIELD_OMITTED");
        if(limited) in.warning("ROW_LIMIT");
    }

    private void literals() {
        Section offsets=sections[LITERALS], data=sections[DATA];
        int n=take(DATA,32768), start=in.index(offsets.row(0));
        check(start==0);
        int extra=128;
        for(int i=0;i<n;i++) {
            Input.cancel();
            int end=in.index(offsets.row(i+1));
            int bytes=end-start, p=data.at(start,bytes);
            start=end;
            if(bytes>512) { omitted=true; continue; }
            String value=in.utf8(p,bytes);
            if(i>=128) {
                limited=true;
                if(extra==0 || !value.contains("://")) continue;
                extra--;
            }
            in.literal("IL2CPP_LITERAL",value,p,bytes,"UTF-8");
        }
        if(n==counts[DATA]) check(start==data.length());
    }

    private void declarations(List<Integer> images) {
        Set<String> namespaces=new HashSet<>();
        int types=0,methods=0;
        for(int image:images) {
            int first=in.u16(image+8), count=in.index(image+10);
            for(int j=0;j<count;j++) {
                if(++types>384) { limited=true; return; }
                int index=first+j, t=sections[TYPES].row(index);
                String ns=text(t+4), owner=(ns.isEmpty() ? "" : ns+".")+name(t);
                int start=in.u16(t+22), total=in.u16(t+37);
                sections[METHODS].range(start==65535 ? -1 : start,total);
                if(!ns.isEmpty() && namespaces.add(ns)) in.symbol("NAMESPACE","il2cpp.namespace",ns,t,57);
                in.symbol("CLASS","il2cpp.type",owner,t,57);
                for(int k=0;k<total;k++) {
                    if(++methods>512) { limited=true; break; }
                    int m=sections[METHODS].row(start+k);
                    check(in.u16(m+4)==index);
                    String method=owner+"::"+name(m);
                    in.symbol("METHOD","il2cpp.method",method,m,20);
                    if(methods<=128) signature(m,method);
                    else limited=true;
                }
            }
        }
    }

    // Only the canonical one-byte form of the compressed arity is used
    // for the supported range of 0..16 parameters.
    private void signature(int m,String method) {
        Section heap=sections[SIGS];
        int offset=in.index(m+16), p=heap.at(offset,3);
        int count=in.u8(p+2);
        if(count>16) { limited=true; return; }
        int bytes=3+2*count;
        heap.at(offset,bytes);
        StringJoiner signature=new StringJoiner(", ",method+"(",") -> T["+in.u16(p)+"]");
        for(int i=0;i<count;i++) signature.add("T["+in.u16(p+3+2*i)+"]");
        in.meta("il2cpp.signature",signature,p,bytes);
    }
}
