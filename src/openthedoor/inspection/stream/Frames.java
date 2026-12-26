package openthedoor.inspection.stream;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import openthedoor.discovery.decode.Decoder;

/**
 * Byte positions in the original captured frame. The existing decoder decides which
 * network/transport headers it trusts. Positional extraction never extends past an
 * IP or UDP length and never speculates on a fragmented transport header.
 */
public final class Frames {
    private Frames() {}

    public record Field(String layer,String name,int offset,int length,String value) {}
    public record Frame(String transport,String source,int sport,String destination,int dport,
                        long seq,long ack,int flags,int payloadOffset,int payloadLength,int declaredLength,
                        boolean fragmented,boolean truncated,String issue,List<Field> fields) {
        public Frame { fields=List.copyOf(fields); }
    }

    /** Ports, seq, ack and payloadOffset use -1 for unavailable values. */
    public static Frame parse(int link,byte[] bytes,int original){
        byte[] frame=Objects.requireNonNull(bytes);
        var decoded=Decoder.decode(link,frame,original);
        var cursor=new Cursor(frame,decoded);
        if(frame.length>0 && original>=frame.length)cursor.decode(link);
        return new Frame(decoded.transport(),decoded.source(),decoded.sourcePort(),decoded.destination(),
                decoded.destinationPort(),cursor.seq,cursor.ack,decoded.flags(),cursor.payload,cursor.available,
                cursor.declared,decoded.issue().equals("IP_FRAGMENT"),frame.length<original,decoded.issue(),cursor.fields);
    }

    private static final class Cursor {
        private final byte[] a;
        private final Decoder.Decoded d;
        private final List<Field> fields=new ArrayList<>(24);
        private long seq=-1,ack=-1;
        private int payload=-1,available,declared;
        Cursor(byte[] frame,Decoder.Decoded decoded){a=frame;d=decoded;}

        private boolean span(int at,int size){return at>=0 && size>=0 && at<=a.length-size;}
        private int byteAt(int i){return a[i]&255;}
        private int u16(int i){return byteAt(i)<<8|byteAt(i+1);}
        private long u32(int i){return (long)u16(i)<<16|u16(i+2);}

        private void field(String layer,String name,int at,int len,Object value){
            if(len>0 && span(at,len))fields.add(new Field(layer,name,at,len,String.valueOf(value)));
        }
        private void word(String layer,String name,int at){field(layer,name,at,2,u16(at));}

        void decode(int link){
            int ip,type=-1;
            switch(link){
                case 1 -> {
                    if(!span(0,14))return;
                    field("Ethernet","destination",0,6,"");
                    field("Ethernet","source",6,6,"");
                    word("Ethernet","type",12);
                    ip=14;type=u16(12);
                }
                case 0,108 -> {
                    if(!span(0,4))return;
                    field(link==0?"NULL":"LOOP","family",0,4,d.network());
                    ip=4;
                }
                case 101,228,229 -> ip=0;
                case 113,276 -> {
                    ip=link==113?16:20;
                    if(!span(0,ip))return;
                    field(link==113?"SLL":"SLL2","header",0,ip,"");
                    type=u16(link==113?14:0);
                }
                default -> {return;}
            }
            for(int depth=0;type==0x8100 || type==0x88a8 || type==0x9100;depth++){
                if(depth==4 || !span(ip,4))return;
                field("VLAN","id",ip,2,u16(ip)&4095);
                word("VLAN","type",ip+2);
                type=u16(ip+2);ip+=4;
            }
            int at,end;
            switch(d.network()){
                case "ARP" -> {
                    if(span(ip,8))word("ARP","operation",ip+6);
                    if(!d.source().isEmpty()){
                        field("ARP","source",ip+14,4,d.source());
                        field("ARP","destination",ip+24,4,d.destination());
                    }
                    return;
                }
                case "IPv4" -> {
                    if(!span(ip,20))return;
                    int header=(byteAt(ip)&15)*4;
                    field("IPv4","headerLength",ip,1,header);
                    word("IPv4","length",ip+2);
                    word("IPv4","id",ip+4);
                    word("IPv4","fragment",ip+6);
                    field("IPv4","ttl",ip+8,1,byteAt(ip+8));
                    field("IPv4","protocol",ip+9,1,byteAt(ip+9));
                    word("IPv4","checksum",ip+10);
                    if(d.source().isEmpty())return;
                    field("IPv4","source",ip+12,4,d.source());
                    field("IPv4","destination",ip+16,4,d.destination());
                    field("IPv4","options",ip+20,header-20,"");
                    at=ip+header;end=ip+u16(ip+2);
                }
                case "IPv6" -> {
                    if(!span(ip,40) || d.source().isEmpty())return;
                    word("IPv6","length",ip+4);
                    int next=byteAt(ip+6);
                    field("IPv6","next",ip+6,1,next);
                    field("IPv6","hopLimit",ip+7,1,byteAt(ip+7));
                    field("IPv6","source",ip+8,16,d.source());
                    field("IPv6","destination",ip+24,16,d.destination());
                    at=ip+40;end=at+u16(ip+4);
                    for(int i=0;next==0 || next==43 || next==44 || next==51 || next==60;i++){
                        if(i>=8 || !span(at,2))return;
                        int size=switch(next){
                            case 44 -> 8;
                            case 51 -> (byteAt(at+1)+2)*4;
                            default -> (byteAt(at+1)+1)*8;
                        };
                        if(!span(at,size)||size>end-at)return;
                        field("IPv6",next==44?"fragment":"extension",at,size,next);
                        if(next==44 && (u16(at+2)&0xfff9)!=0)return;
                        next=byteAt(at);at+=size;
                    }
                }
                default -> {return;}
            }
            if(d.issue().equals("IP_FRAGMENT"))return;
            String layer=d.transport();
            if(layer.equals("ICMP") || layer.equals("ICMPv6")){
                if(at<=end-4 && span(at,4)){
                    field(layer,"type",at,1,byteAt(at));
                    field(layer,"code",at+1,1,byteAt(at+1));
                    word(layer,"checksum",at+2);
                }
                return;
            }
            if(d.sourcePort()<0 || d.destinationPort()<0)return;
            word(layer,"sport",at);word(layer,"dport",at+2);
            int header;
            if(layer.equals("TCP")){
                seq=u32(at+4);
                field(layer,"seq",at+4,4,seq);
                if((d.flags()&16)!=0){
                    ack=u32(at+8);
                    field(layer,"ack",at+8,4,ack);
                }
                header=(byteAt(at+12)>>>4)*4;
                field(layer,"headerLength",at+12,1,header);
                field(layer,"flags",at+13,1,d.flags());
                word(layer,"window",at+14);word(layer,"checksum",at+16);word(layer,"urgent",at+18);
                field(layer,"options",at+20,header-20,"");
            }else if(layer.equals("UDP")){
                header=8;end=at+u16(at+4);
                word(layer,"length",at+4);word(layer,"checksum",at+6);
            }else return;
            declared=end-at-header;
            if(!span(at,header))return;
            payload=at+header;
            available=Math.min(end,a.length)-payload;
            field(layer,"payload",payload,available,available);
            if(d.application().equals("DNS")){
                int start=payload+(layer.equals("TCP")?2:0);
                if(start+12<=payload+available){
                    int pos=start;
                    for(String key:List.of("id","flags","questions","answers","authority","additional")){
                        word("DNS",key,pos);pos+=2;
                    }
                }
            }
        }
    }
}
