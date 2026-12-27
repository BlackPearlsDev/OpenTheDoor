package openthedoor.discovery.decode;

import java.util.List;

/** Evidence from a single captured frame. No name lookup, payload retention or stream reassembly. */
public final class Decoder {
    public record Dns(int id,boolean response,int rcode,String name,String type,String value,long ttl) {}
    public record Tls(String kind,String offered,String negotiated,String sni,String alpn,boolean ech) {}
    public record Decoded(String status,String network,String transport,String source,String destination,
                          int sourcePort,int destinationPort,int flags,String application,String host,
                          List<Dns> dns,Tls tls,String issue) {
        public Decoded { dns=List.copyOf(dns); }

        /** Weak context only. Private/encrypted DNS names are never recovered here. */
        public String encryptedDnsHint(){
            if(tls==null || !status.equals("VALID"))return "";
            var protocols=List.of(tls.alpn().split(","));
            if(protocols.contains("dot") || sourcePort==853 || destinationPort==853)return "POSSIBLE_DOT";
            if(!tls.ech() && (tls.sni().startsWith("dns.") || tls.sni().startsWith("doh."))
                    && (protocols.contains("h2") || protocols.contains("http/1.1")))return "POSSIBLE_DOH";
            return "";
        }
    }

    private Decoder() {}

    /** Read only the first public TLS envelope of a contiguous directional range. */
    public static Tls tlsPayload(byte[] data){
        if(data==null || data.length<5)return null;
        try{return VisibleTls.parse(data,0,data.length);}
        catch(Stop malformed){return null;}
    }

    public static Decoded dnsPayload(byte[] data,boolean tcp){
        var p=new Packet(data,data.length);
        p.application="DNS";
        try{
            p.dns=DomainNames.parse(data,0,data.length,tcp);
            return p.result("VALID","");
        }catch(Stop stop){return p.result(stop.status,stop.getMessage());}
    }

    public static Decoded decode(int linkType,byte[] frame,int originalLength) {
        var p=new Packet(frame==null?new byte[0]:frame,originalLength);
        try {
            if(frame==null || frame.length==0)return p.result("INSUFFICIENT","EMPTY");
            if(originalLength<frame.length)return p.result("INVALID","ORIGINAL_LENGTH");
            p.link(linkType);
            if(frame.length<originalLength)return p.result("PARTIAL","TRUNCATED");
            return p.result("VALID","");
        }catch(Stop stop){
            return p.result(stop.status,stop.getMessage());
        }
    }

    /** Outer to inner VLAN IDs, up to four tags. No untrusted labels are returned. */
    public static String vlan(int linkType,byte[] frame) {
        if(linkType!=1 || frame==null || frame.length<18)return "";
        StringBuilder ids=new StringBuilder();
        int at=12,depth=0;
        while(at<=frame.length-6 && tag(u16(frame,at)) && depth++<4){
            if(!ids.isEmpty())ids.append(',');
            ids.append(u16(frame,at+2)&4095);
            at+=4;
        }
        return ids.toString();
    }

    private static boolean tag(int protocol){return protocol==0x8100 || protocol==0x88a8 || protocol==0x9100;}

    // All reads use a previously checked span. Malformed input never contributes exception text.
    static final class Stop extends RuntimeException {
        final String status;
        Stop(String status,String issue){super(issue,null,false,false);this.status=status;}
    }
    static Stop bad(String issue){return new Stop("INVALID",issue);}
    static Stop partial(String issue){return new Stop("PARTIAL",issue);}
    static Stop unsupported(String issue){return new Stop("UNSUPPORTED",issue);}
    static int u16(byte[] a,int i){return (a[i]&255)<<8 | (a[i+1]&255);}
    static String ip4(byte[] a,int i){
        return (a[i]&255)+"."+(a[i+1]&255)+"."+(a[i+2]&255)+"."+(a[i+3]&255);
    }
    static String ip6(byte[] a,int i){
        int start=-1,best=1,run=0;
        for(int n=0;n<8;n++){
            run=u16(a,i+2*n)==0?run+1:0;
            if(run>best){best=run;start=n-run+1;}
        }
        var text=new StringBuilder(39);
        for(int n=0;n<8;){
            if(n==start){text.append("::");n+=best;}
            else {
                if(n>0 && text.charAt(text.length()-1)!=':')text.append(':');
                text.append(Integer.toHexString(u16(a,i+2*n)));
                n++;
            }
        }
        return text.toString();
    }

    private static final class Packet {
        private final byte[] a;
        private final int original;
        private int end;
        private String network="",transport="",source="",destination="",application="",host="";
        private int sourcePort=-1,destinationPort=-1,flags;
        private List<Dns> dns=List.of();
        private Tls tls;

        Packet(byte[] bytes,int original){a=bytes;end=a.length;this.original=original;}
        Decoded result(String status,String issue){
            return new Decoded(status,network,transport,source,destination,sourcePort,destinationPort,
                    flags,application,host,dns,tls,issue);
        }
        void need(int offset,int count){
            if(offset>end-count)throw new Stop(a.length<original?"PARTIAL":"INSUFFICIENT","SHORT_HEADER");
        }
        void link(int type){
            switch(type){
                case 1 -> {need(0,14);ether(u16(a,12),14);}
                case 0,108 -> {
                    need(0,4);
                    int family=u16(a,0)<<16 | u16(a,2);
                    if(type==0 && (family&255)==0)family=Integer.reverseBytes(family);
                    switch(family){
                        case 2 -> v4(4);
                        case 10,23,24,28,30 -> v6(4);
                        default -> throw unsupported("FAMILY");
                    }
                }
                case 101 -> {
                    switch((a[0]&255)>>>4){
                        case 4 -> v4(0);
                        case 6 -> v6(0);
                        default -> throw bad("IP_VERSION");
                    }
                }
                case 228 -> v4(0);
                case 229 -> v6(0);
                case 113 -> {need(0,16);ether(u16(a,14),16);} // Linux cooked v1
                case 276 -> {need(0,20);ether(u16(a,0),20);}  // Linux cooked v2
                default -> throw unsupported("LINK_TYPE");
            }
        }
        void ether(int protocol,int at){
            for(int depth=0;tag(protocol);depth++){
                if(depth==4)throw unsupported("VLAN_LIMIT");
                need(at,4);protocol=u16(a,at+2);at+=4;
            }
            switch(protocol){
                case 0x0800 -> v4(at);
                case 0x86dd -> v6(at);
                case 0x0806 -> arp(at);
                default -> throw unsupported("ETHERTYPE");
            }
        }
        void arp(int at){
            network="ARP";
            need(at,8);
            int hw=a[at+4]&255,ip=a[at+5]&255;
            if(hw==0 || ip==0)throw bad("ARP_LENGTH");
            need(at,8+2*(hw+ip));
            if(u16(a,at)!=1 || u16(a,at+2)!=0x0800 || hw!=6 || ip!=4)throw unsupported("ARP_TYPE");
            source=ip4(a,at+14);destination=ip4(a,at+24);
        }
        void v4(int at){
            network="IPv4";
            need(at,20);
            int size=(a[at]&15)*4,total=u16(a,at+2);
            if((a[at]&0xf0)!=0x40)throw bad("IP_VERSION");
            if(size<20 || total<size)throw bad("IP_LENGTH");
            need(at,size);
            source=ip4(a,at+12);destination=ip4(a,at+16);
            int fragment=u16(a,at+6),proto=a[at+9]&255;
            if((fragment&0x8000)!=0)throw bad("IP_FLAGS");
            payload(at+size,proto,at+total,(fragment&0x3fff)!=0);
        }
        void v6(int at){
            network="IPv6";
            need(at,40);
            if((a[at]&0xf0)!=0x60)throw bad("IP_VERSION");
            int length=u16(a,at+4),proto=a[at+6]&255;
            source=ip6(a,at+8);destination=ip6(a,at+24);
            at+=40;
            if(length==0 && proto!=59)throw unsupported("IPV6_JUMBO");
            int limit=at+length;
            end=Math.min(limit,end);
            boolean fragmentSeen=false;
            for(int depth=0;proto==0 || proto==43 || proto==44 || proto==51 || proto==60;depth++){
                if(depth>=8)throw unsupported("IPV6_EXT_LIMIT");
                if(proto==0 && depth!=0)throw bad("IPV6_HOP_ORDER");
                need(at,2);
                int next=a[at]&255,len=a[at+1]&255;
                int size=switch(proto){
                    case 44 -> 8;
                    case 51 -> (len+2)*4;
                    default -> (len+1)*8;
                };
                if(size>limit-at || (proto==51 && size<12))throw bad("IPV6_EXT_LENGTH");
                need(at,size);
                if(proto==44){
                    if(fragmentSeen)throw bad("IPV6_FRAGMENT");
                    fragmentSeen=true;
                    if((u16(a,at+2)&0xfff9)!=0)throw partial("IP_FRAGMENT");
                }
                at+=size;proto=next;
            }
            if(proto!=59)payload(at,proto,limit,false);
            else if(limit>a.length)throw partial("IP_LENGTH");
        }
        void payload(int at,int proto,int limit,boolean fragment){
            end=Math.min(end,limit);
            transport=switch(proto){
                case 6 -> "TCP";
                case 17 -> "UDP";
                case 1 -> network.equals("IPv4")?"ICMP":"";
                case 58 -> network.equals("IPv6")?"ICMPv6":"";
                default -> "";
            };
            // Non-initial fragments can contain arbitrary bytes at the usual port offsets.
            if(fragment)throw partial("IP_FRAGMENT");
            if(limit>original)throw partial("IP_LENGTH");
            if(transport.isEmpty())throw unsupported("IP_PROTOCOL");
            if(proto==1 || proto==58){
                need(at,4);
                if(limit>a.length)throw partial("TRUNCATED");
                return;
            }
            boolean tcp=proto==6;
            int minimum=tcp?20:8;
            if(limit-at<minimum)throw bad("TRANSPORT_LENGTH");
            need(at,minimum);
            int size=tcp?((a[at+12]&255)>>>4)*4:8;
            if(size<minimum || size>limit-at)throw bad("TCP_OFFSET");
            if(!tcp){
                int length=u16(a,at+4);
                if(length<8 || length>limit-at)throw bad("UDP_LENGTH");
                end=Math.min(end,at+length);
            }
            sourcePort=u16(a,at);destinationPort=u16(a,at+2);
            if(tcp)flags=a[at+13]&255;
            need(at,size);
            if(limit>a.length)throw partial("TRUNCATED");
            int data=at+size;
            if(data==end)return;
            if(sourcePort==53 || destinationPort==53){
                dns=DomainNames.parse(a,data,end,tcp);
                application="DNS";
            }else if(tcp){
                tls=VisibleTls.parse(a,data,end);
                if(tls!=null)application="TLS";
                else {
                    var http=VisibleHttp.parse(a,data,end);
                    if(http!=null){
                        application=http.upgrade()?"WEBSOCKET":"HTTP";
                        host=http.host();
                    }
                }
            }
        }
    }
}
