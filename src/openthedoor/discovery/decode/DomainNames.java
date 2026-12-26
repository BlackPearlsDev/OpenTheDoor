package openthedoor.discovery.decode;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Locale;

import static openthedoor.discovery.decode.Decoder.*;

/** DNS over UDP or one length-prefixed TCP message. Compression offsets are relative to the DNS header. */
final class DomainNames {
    private final byte[] a;
    private final int base,end;
    private int pos,steps;
    private final BitSet labels=new BitSet();
    private final ArrayList<Dns> rows=new ArrayList<>();

    private DomainNames(byte[] a,int start,int end){this.a=a;this.pos=this.base=start;this.end=end;}

    static List<Dns> parse(byte[] a,int start,int end,boolean tcp){
        if(tcp){
            if(end-start<2)throw partial("DNS_TCP");
            int size=u16(a,start);
            start+=2;
            if(size<12)throw bad("DNS_TCP");
            if(size>end-start)throw partial("DNS_TCP");
            if(size<end-start)throw unsupported("DNS_MULTIPLE");
        }
        if(end-start<12)throw new Stop("INSUFFICIENT","DNS_HEADER");
        return new DomainNames(a,start,end).message();
    }

    private List<Dns> message(){
        int id=word(),flags=word(),qd=word(),an=word(),ns=word(),ar=word();
        boolean answer=(flags&0x8000)!=0;
        int code=flags&15;
        if((flags&0x7800)!=0)throw unsupported("DNS_OPCODE");
        if((flags&0x200)!=0)throw partial("DNS_TC");
        if((flags&0x40)!=0 || (!answer && (an>0 || code!=0 || qd==0)))throw bad("DNS_FLAGS");
        if(qd>16 || an+ns+ar>128)throw unsupported("DNS_LIMIT");
        for(int i=0;i<qd;i++){
            String name=name(end);
            int type=word(),family=word();
            if(family==1)rows.add(new Dns(id,answer,code,name,type(type),"",-1));
        }
        int extended=0;
        boolean opt=false;
        for(int i=0;i<an+ns+ar;i++){
            String owner=name(end);
            int type=word(),family=word();
            long ttl=((long)word()<<16)|word();
            int size=word();
            if(size>end-pos)throw bad("DNS_SIZE");
            int limit=pos+size;
            if(type==41 && i>=an+ns){
                if(opt || !owner.equals("."))throw bad("DNS_OPT");
                opt=true;
                extended=(int)(ttl>>>24)<<4;
            }else if(type==1 || type==28 || type==5){
                String value;
                if(type==5){
                    value=name(limit);
                    if(pos!=limit)throw bad("DNS_CNAME");
                }else {
                    if(size!=(type==1?4:16))throw bad("DNS_ADDRESS");
                    value=type==1?ip4(a,pos):ip6(a,pos);
                }
                // Do not turn glue or additional data into an observed answer.
                if(answer && i<an && family==1){
                    rows.add(new Dns(id,true,code,owner,type(type),value,ttl>0x7fffffffL?0:ttl));
                }
            }
            pos=limit;
        }
        if(pos!=end)throw bad("DNS_SIZE");
        if(rows.isEmpty())throw unsupported("DNS_CLASS");
        if(extended!=0){
            int fullCode=extended|code;
            rows.replaceAll(r->new Dns(id,answer,fullCode,r.name(),r.type(),r.value(),r.ttl()));
        }
        return rows;
    }

    private int word(){
        if(pos>end-2)throw bad("DNS_SIZE");
        int value=u16(a,pos);
        pos+=2;
        return value;
    }

    private String name(int limit){
        int at=pos,cap=limit,next=-1,hops=0,expanded=1;
        var name=new StringBuilder();
        while(true){
            if(at>=cap)throw bad("DNS_NAME");
            if(++steps>2048)throw unsupported("DNS_LIMIT");
            int here=at,n=a[at++]&255;
            if((n&0xc0)==0xc0){
                if(at>=cap)throw bad("DNS_POINTER");
                int offset=((n&63)<<8)|(a[at++]&255);
                // Only prior parsed label boundaries can be followed. A pointer
                // reached through a literal prefix cannot recurse into that prefix.
                if(base+offset>=pos || !labels.get(offset))throw bad("DNS_POINTER");
                if(++hops>32)throw unsupported("DNS_LIMIT");
                if(next<0)next=at;
                labels.set(here-base);
                cap=here;
                at=base+offset;
                continue;
            }
            if(n>63 || at>cap-n)throw bad("DNS_LABEL");
            labels.set(here-base);
            if(n==0){
                pos=next<0?at:next;
                return name.isEmpty()?".":name.toString().toLowerCase(Locale.ROOT);
            }
            if((expanded+=1+n)>255)throw bad("DNS_NAME");
            if(!name.isEmpty())name.append('.');
            for(int i=0;i<n;i++){
                int c=a[at++]&255;
                if(!labelChar(c) && c!='_')throw unsupported("DNS_LABEL");
                name.append((char)c);
            }
        }
    }

    static boolean labelChar(int c){
        return c>='a' && c<='z' || c>='A' && c<='Z' || c>='0' && c<='9' || c=='-';
    }
    static String host(String name){
        if(name.isEmpty() || name.length()>253)return "";
        for(String label:name.split("\\.",-1)){
            if(label.isEmpty() || label.length()>63 || label.startsWith("-") || label.endsWith("-"))return "";
            for(int i=0;i<label.length();i++)if(!labelChar(label.charAt(i)))return "";
        }
        return name.toLowerCase(Locale.ROOT);
    }

    private static String type(int type){
        return switch(type){
            case 1 -> "A";
            case 2 -> "NS";
            case 5 -> "CNAME";
            case 6 -> "SOA";
            case 12 -> "PTR";
            case 15 -> "MX";
            case 16 -> "TXT";
            case 28 -> "AAAA";
            case 33 -> "SRV";
            case 64 -> "SVCB";
            case 65 -> "HTTPS";
            case 255 -> "ANY";
            default -> "TYPE"+type;
        };
    }
}
