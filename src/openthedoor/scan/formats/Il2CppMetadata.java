package openthedoor.scan.formats;

import openthedoor.scan.Modules.Detection;

import java.util.*;

import static openthedoor.scan.formats.Input.check;

/**
 * Bounded subset of the pre-v38 global-metadata table directory. The integer
 * version alone does not determine the row layout or the Unity release.
 */
final class Il2CppMetadata {
    private final Input in;
    private final Section literals, data, strings, methods, parameters, types, images, assemblies, references;
    private final String layout;
    private boolean limited, truncated;

    record Section(int start,int length,int stride) {
        int end() { return start+length; }
        int count() { return length/stride; }

        int at(int index,int bytes) {
            check(index>=0 && bytes>=0 && bytes<=length-index);
            return start+index;
        }
        int row(int index) {
            check(index>=0 && index<count());
            return start+index*stride;
        }
        void range(int first,int count) {
            check(first==-1 && count==0 || first>=0 && count>=0 && count<=count()-first);
        }
        Section rowsOf(int bytes) {
            if(length%bytes!=0) throw new Input.Bad("IL2CPP_LAYOUT");
            return new Section(start,length,bytes);
        }
    }

    static Detection read(Input in) {
        in.mark("IL2CPP","METADATA");
        int version=in.index(4);
        in.meta("il2cpp.version",version,4,4);
        if(version==112) {
            new Il2Cpp112(in).read();
            return in.done();
        }
        // Earlier v24 headers include RGCTX. An empty or mismatched first
        // offset is not enough evidence to choose a v24 layout.
        if(version!=27 && version!=29 && version!=31 && !(version==24 && in.u32(8)==264)) {
            in.warning("UNSUPPORTED_IL2CPP_VERSION");
            return in.result("RECOGNIZED");
        }
        new Il2CppMetadata(in,version).read();
        return in.done();
    }

    private Il2CppMetadata(Input in,int version) {
        this.in=in;
        boolean old=version==24;
        int header=old ? 264 : 256;
        in.span(0,header);
        Section[] sections=new Section[(header-8)/8];
        List<Section> used=new ArrayList<>();
        for(int i=0;i<sections.length;i++) {
            int p=8+i*8, start=in.index(p), length=in.index(p+4);
            check((long)start+length<=Math.min(in.size,Integer.MAX_VALUE));
            Section section=new Section(start,length,1);
            sections[i]=section;
            if(length!=0) used.add(section);
        }
        used.sort(Comparator.comparingInt(Section::start));
        if(used.isEmpty() || used.getFirst().start()!=header) throw new Input.Bad("IL2CPP_LAYOUT");
        int end=header;
        for(Section section:used) {
            check(section.start()>=end);
            end=section.end();
        }
        literals=sections[0].rowsOf(8);
        data=sections[1];
        strings=sections[2];
        methods=sections[5].rowsOf(version==31 ? 36 : 32);
        parameters=sections[10].rowsOf(12);
        types=sections[19].rowsOf(old ? 92 : 88);
        images=sections[20].rowsOf(40);
        references=sections[old ? 25 : 23].rowsOf(4);
        check(strings.length()>0 && images.count()>0);
        // Every image in these layouts has one associated assembly. A
        // stand-alone subset without this table cannot disambiguate v24.
        int width=old && sections[21].length()==68L*images.count() ? 68 : 64;
        assemblies=sections[21].rowsOf(width);
        if(assemblies.count()!=images.count() && (old || assemblies.count()!=0 || references.count()!=0))
            throw new Input.Bad("IL2CPP_LAYOUT");
        layout=old ? (width==68 ? "24.2-24.3" : "24.4-24.5") : Integer.toString(version);
    }

    private int take(Section section,int max) {
        int visible=Math.max(0,Math.min(section.end(),in.b.length)-section.start())/section.stride();
        truncated|=section.count()>visible;
        limited|=section.count()>max;
        return Math.min(visible,max);
    }

    private String text(int field) {
        return in.cstring(strings.at(in.index(field),1),strings.end());
    }
    private String name(int field) {
        String value=text(field);
        check(!value.isBlank());
        return value;
    }
    private String typeName(int p) {
        String ns=text(p+4);
        return (ns.isEmpty() ? "" : ns+".")+name(p);
    }

    private void read() {
        in.meta("il2cpp.layout",layout,0,layout.startsWith("24.") ? 264 : 256);
        in.meta("il2cpp.images",images.count(),172,4);
        in.meta("il2cpp.assemblies",assemblies.count(),180,4);
        in.meta("il2cpp.types",types.count(),164,4);
        in.meta("il2cpp.methods",methods.count(),52,4);
        in.meta("il2cpp.parameters",parameters.count(),92,4);
        in.meta("il2cpp.literals",literals.count(),12,4);

        // These are usually at the front of the file. Keep the literals
        // even if later tables are outside the prefix window.
        boolean omitted=false;
        for(int i=0,n=take(literals,256);i<n;i++) {
            Input.cancel();
            int p=literals.row(i), bytes=in.index(p), offset=data.at(in.index(p+4),bytes);
            if(bytes<=512) in.literal("IL2CPP_LITERAL",in.utf8(offset,bytes),offset,bytes,"UTF-8");
            else omitted=true;
        }
        if(omitted) in.warning("FIELD_OMITTED");
        int ni=take(images,128),nt=take(types,384),nm=take(methods,512);
        if(truncated) in.warning("OUT_OF_WINDOW");
        validate(ni,nt,nm);
        for(int i=0;i<ni;i++) {
            int p=images.row(i);
            in.symbol("ASSEMBLY","il2cpp.image",name(p),p,40);
        }
        readAssemblies();
        Set<String> namespaces=new HashSet<>();
        for(int i=0;i<nt;i++) {
            int p=types.row(i);
            String ns=text(p+4);
            if(!ns.isEmpty() && namespaces.add(ns)) in.symbol("NAMESPACE","il2cpp.namespace",ns,p,types.stride());
            in.symbol("CLASS","il2cpp.type",typeName(p),p,types.stride());
        }
        for(int i=0;i<nm;i++) {
            int p=methods.row(i), owner=types.row(in.index(p+4));
            if(owner>in.b.length-types.stride()) continue;
            String value=typeName(owner)+"::"+name(p);
            in.symbol("METHOD","il2cpp.method",value,p,methods.stride());
            if(i<128) signature(p,value);
            else limited=true;
        }
        if(limited) in.warning("ROW_LIMIT");
    }

    private void validate(int ni,int nt,int nm) {
        for(int i=0;i<ni;i++) {
            Input.cancel();
            int p=images.row(i);
            types.range(in.i32(p+8),in.index(p+12));
            if(assemblies.count()>0) {
                int a=assemblies.row(in.index(p+4));
                if(a<=in.b.length-assemblies.stride()) {
                    check(in.index(a)==i);
                    references.range(in.i32(a+8),in.index(a+12));
                }
            }
        }
        for(int i=0;i<nt;i++) {
            int t=types.row(i)+types.stride();
            methods.range(in.i32(t-52),in.u16(t-24));
        }
        for(int i=0;i<nm;i++) {
            Input.cancel();
            int p=methods.row(i), owner=types.row(in.index(p+4)), end=p+methods.stride();
            parameters.range(in.i32(end-20),in.u16(end-2));
            if(owner<=in.b.length-types.stride()) {
                int t=owner+types.stride(),start=in.i32(t-52),count=in.u16(t-24);
                methods.range(start,count);
                if(count!=0 || assemblies.count()!=0) check(i>=start && i-start<count);
            }
        }
    }

    private void readAssemblies() {
        int budget=128;
        for(int i=0,n=take(assemblies,128);i<n;i++) {
            int p=assemblies.row(i), image=images.row(in.index(p));
            check(in.index(image+4)==i);
            String owner=name(p+16);
            in.symbol("ASSEMBLY","il2cpp.assembly",owner,p,assemblies.stride());
            int v=p+assemblies.stride()-24;
            in.meta("il2cpp.assemblyVersion",in.i32(v)+"."+in.i32(v+4)+"."+in.i32(v+8)+"."+in.i32(v+12),v,16);
            int start=in.i32(p+8), count=in.index(p+12);
            references.range(start,count);
            for(int j=0;j<count;j++) {
                if(budget--<=0) { limited=true; break; }
                int ref=references.row(start+j);
                int target=assemblies.row(in.index(ref));
                in.symbol("LIBRARY","il2cpp.assemblyRef",name(target+16),ref,4);
            }
        }
    }

    private void signature(int p,String method) {
        int end=p+methods.stride(), start=in.i32(end-20), count=in.u16(end-2);
        if(count>16) { limited=true; return; }
        // These IDs belong to the runtime type table. They are NOT
        // interchangeable with indices into the type-definition section.
        StringJoiner signature=new StringJoiner(", ",method+"(",") -> T["+in.index(p+8)+"]");
        for(int i=0;i<count;i++) {
            int q=parameters.row(start+i);
            if(q>in.b.length-12) return;
            signature.add("T["+in.index(q+8)+"]");
        }
        in.meta("il2cpp.signature",signature,p,methods.stride());
    }
}
