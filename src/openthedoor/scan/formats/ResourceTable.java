package openthedoor.scan.formats;

import openthedoor.scan.Modules.Detection;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;
import java.util.regex.Pattern;

import static openthedoor.scan.formats.Android.*;
import static openthedoor.scan.formats.Input.check;

/**
 * Bounded reader for ResTable_header, package/type chunks and scalar entries.
 * Indices, entry offsets and values have different bases in the Android resource format.
 */
final class ResourceTable {
    private static final int MAX_CHUNKS=32768, MAX_INDICES=2_000_000, MAX_READS=65536;
    private static final int MAX_FIELDS=1500, MAX_STRINGS=256;
    private static final Set<String> TYPES=Set.of("string","xml","bool","integer","raw");
    private static final Set<String> IMPORTANT=Set.of("app_name","application_name","version_name","network_security_config");
    private static final Pattern NAME=Pattern.compile("[A-Za-z0-9._-]{1,160}");
    private static final Pattern PRIVATE=Pattern.compile("(?i)(?:^|[_.-])(?:pass(?:word|wd)|api[_-]?key|token|secret|authorization|cookie)(?:$|[_.-])");
    private final Input in;
    private final Set<Integer> defaults=new HashSet<>();
    private Pool values;
    private int chunks,indices,reads;
    private boolean unsupported,omitted,truncated;
    private record Chunk(int p,int type,int header,int size) {
        int start() { return p+header; }
        int end() { return p+size; }
    }
    private record Entry(String id,String name,String config,int at,Literal literal,String kind,int priority) {}
    private static final Comparator<Entry> ORDER=Comparator.comparingInt(Entry::priority).thenComparingInt(Entry::at);
    private final PriorityQueue<Entry> entries=new PriorityQueue<>(ORDER.reversed());

    ResourceTable(Input in) { this.in=in; }

    Detection read() {
        in.mark("ARSC","CONFIG");
        int length=in.index(4);
        check(length==in.size && length>=12);
        in.span(0,length);
        int expected=in.index(8), packages=0;
        if(expected>32) throw new Input.Bad("ROW_LIMIT");
        in.meta("android.resourcePackages",expected,8,4);
        for(int p=12;p<length;) {
            Chunk c=chunk(p,length);
            switch(c.type) {
                case 1 -> {
                    check(values==null && packages==0);
                    values=pool(c);
                }
                case 0x0200 -> {
                    check(values!=null && ++packages<=expected);
                    readPackage(c);
                }
                default -> unsupported=true;
            }
            p=c.end();
        }
        check(values!=null && packages==expected);
        if(unsupported) in.warning("ARSC_UNSUPPORTED");
        if(omitted) in.warning("FIELD_OMITTED");
        if(truncated) in.warning("ROW_LIMIT");
        var selected=new ArrayList<>(entries);
        selected.sort(ORDER);
        for(Entry item:selected) {
            Literal v=item.literal;
            String context=item.id+" "+item.name+" "+item.config+" "+item.kind+" @"+item.at;
            in.add("METADATA","android.resource",v.text(),v.offset(),v.bytes(),v.encoding(),context,"CONFIRMED");
        }
        // Give structural fields priority if the independent strings budget is exhausted.
        int samples=0;
        for(Entry item:selected) if(item.name.startsWith("string/") && item.kind.equals("text")) {
            if(++samples>MAX_STRINGS) { if(!truncated) in.warning("ROW_LIMIT"); break; }
            Literal v=item.literal;
            in.literal("ARSC_STRING",v.text(),v.offset(),v.bytes(),v.encoding());
        }
        return in.done();
    }

    private Chunk chunk(int p,int end) {
        Input.cancel();
        if(++chunks>MAX_CHUNKS) throw new Input.Bad("ROW_LIMIT");
        check(p<=end-8 && (p&3)==0);
        int type=in.u16(p),header=in.u16(p+2),size=in.index(p+4);
        check(header>=8 && size>=header && (size&3)==0 && size<=end-p);
        return new Chunk(p,type,header,size);
    }
    private Pool pool(Chunk c) {
        check(c.type==1 && c.header>=28);
        return new Pool(in,c.p,c.header,c.size);
    }
    private String packageName(int p) {
        int count=0;
        while(count<256 && in.u16(p+count)!=0) count+=2;
        check(count>0);
        try {
            return StandardCharsets.UTF_16LE.newDecoder().decode(ByteBuffer.wrap(in.b,p,count)).toString();
        } catch(CharacterCodingException ex) { throw new Input.Bad("INVALID_STRUCTURE"); }
    }

    private void readPackage(Chunk pkg) {
        check(pkg.header==284 || pkg.header>=288);
        int id=in.index(pkg.p+8);
        check(id<=255);
        String name=packageName(pkg.p+12);
        in.add("METADATA","android.resourcePackage",name,pkg.p+12,name.length()*2,
                "UTF-16LE","ARSC "+Integer.toHexString(id),"CONFIRMED");
        if(id==0) { unsupported=true; return; } // Shared-library package awaits loader-assigned IDs.
        int typesAt=in.index(pkg.p+268),keysAt=in.index(pkg.p+276);
        int offset=pkg.header>=288?in.index(pkg.p+284):0;
        check(offset<255);
        if(typesAt==0 || keysAt==0) { unsupported=true; return; }
        check(typesAt!=keysAt && typesAt>=pkg.header && keysAt>=pkg.header);
        Pool types=null,keys=null;
        List<Chunk> tables=new ArrayList<>();
        for(int p=pkg.start();p<pkg.end();) {
            Chunk c=chunk(p,pkg.end());
            if(p-pkg.p==typesAt) types=pool(c);
            else if(p-pkg.p==keysAt) keys=pool(c);
            else if(c.type==0x0201) tables.add(c);
            else if(c.type==0x0202) {
                check(c.header>=16 && in.index(c.p+12)<=65536 && 4L*in.index(c.p+12)<=c.size-c.header);
            } else unsupported=true;
            p=c.end();
        }
        check(types!=null && keys!=null);
        // A long run of translated strings must not starve later default XML entries.
        var variants=new LinkedHashMap<Chunk,String>();
        for(Chunk c:tables) {
            Input.cancel();
            check(c.header>=24);
            String config=configuration(c);
            if(config.equals("default")) readType(c,id,offset,types,keys,config);
            else variants.put(c,config);
        }
        for(var item:variants.entrySet()) {
            Input.cancel();
            if(indices>=MAX_INDICES || reads>=MAX_READS) { truncated=true; break; }
            readType(item.getKey(),id,offset,types,keys,item.getValue());
        }
    }

    private String configuration(Chunk c) {
        int bytes=in.index(c.p+20);
        check(bytes>=4 && bytes<=c.header-20);
        for(int i=4;i<bytes;i++) if(in.u8(c.p+20+i)!=0) {
            // Retain a unique location instead of guessing an Android device's selection.
            int at=c.p+20;
            if(bytes>=12) {
                int first=in.u8(at+8),second=in.u8(at+9);
                if(first>='a' && first<='z' && second>='a' && second<='z')
                    return "lang-"+(char)first+(char)second+"@"+at;
            }
            return "config@"+at;
        }
        return "default";
    }

    private void readType(Chunk c,int packageId,int offset,Pool types,Pool keys,String config) {
        int number=in.u8(c.p+8),flags=in.u8(c.p+9),count=in.index(c.p+12),start=in.index(c.p+16);
        check(number>0 && number+offset<=255 && count<=65536);
        if(flags>2) { unsupported=true; return; }
        int width=flags==2 ? 2:4;
        check(start>=c.header+(long)count*width && start<=c.size && (start&3)==0);
        String type=types.get(number-1);
        if(!TYPES.contains(type)) { unsupported=true; return; }
        int previous=-1;
        for(int i=0;i<count;i++) {
            if((i&127)==0) Input.cancel();
            if(++indices>MAX_INDICES) { exhausted(config); return; }
            int slot=c.start()+i*width,index=i,delta;
            if(flags==1) {
                index=in.u16(slot);
                check(index>previous);
                previous=index;
                delta=4*in.u16(slot+2);
            } else if(flags==2) {
                delta=in.u16(slot);
                if(delta==0xffff) continue;
                delta*=4;
            } else {
                delta=in.i32(slot);
                if(delta==-1) continue;
            }
            check(delta>=0 && (delta&3)==0 && delta<=c.size-start-8);
            if(++reads>MAX_READS) { exhausted(config); return; }
            int resource=(packageId<<24)|((number+offset)<<16)|index;
            if(config.equals("default")) check(defaults.add(resource));
            readEntry(c.p+start+delta,c.end(),resource,type,config,keys);
        }
    }

    private void exhausted(String config) {
        if(config.equals("default")) throw new Input.Bad("ROW_LIMIT");
        truncated=true;
    }

    private void readEntry(int at,int end,int resource,String type,String config,Pool keys) {
        int flags=in.u16(at+2);
        boolean compact=(flags&8)!=0;
        if((flags&1)!=0) {
            check(!compact && in.u16(at)>=16 && in.u16(at)<=end-at);
            unsupported=true;
            return;
        }
        int key=compact?in.u16(at):in.index(at+4);
        int dataAt,kind;
        if(compact) {
            dataAt=at+4;
            kind=flags>>>8;
        } else {
            int header=in.u16(at);
            check(header>=8 && header<=end-at-8 && in.u16(at+header)==8 && in.u8(at+header+2)==0);
            dataAt=at+header+4;
            kind=in.u8(dataAt-1);
        }
        String name=keys.get(key);
        if(!NAME.matcher(name).matches() || PRIVATE.matcher(name).find()) { omitted=true; return; }
        int n=in.i32(dataAt);
        Literal literal;
        String encoding="STRUCTURED",valueKind;
        switch(kind) {
            case 3 -> {
                literal=values.literal(n);
                if(literal==null) { omitted=true; return; }
                valueKind="text";
            }
            case 1 -> {
                literal=new Literal("@0x"+Integer.toHexString(n),dataAt,4,encoding);
                valueKind="ref";
            }
            case 16,17,18 -> {
                literal=new Literal(kind==18?Boolean.toString(n!=0):Integer.toString(n),dataAt,4,encoding);
                valueKind="scalar";
            }
            default -> { unsupported=true; return; }
        }
        int priority=type.equals("xml") || IMPORTANT.contains(name) || literal.text().contains("://")?0:
                valueKind.equals("ref")?1:config.equals("default")?2:3;
        Entry item=new Entry("0x"+Integer.toHexString(resource),type+"/"+name,config,at,literal,valueKind,priority);
        if(entries.size()>=MAX_FIELDS) {
            truncated=true;
            if(ORDER.compare(item,entries.peek())>=0) return;
            entries.remove();
        }
        entries.add(item);
    }
}
