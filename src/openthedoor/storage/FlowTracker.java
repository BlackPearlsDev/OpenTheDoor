package openthedoor.storage;

import java.util.*;
import openthedoor.discovery.Wire.Link;
import openthedoor.discovery.decode.Decoder.*;

/** A bounded, per-capture observation window. No inference of TCP completeness or ownership. */
final class FlowTracker {
    private record Scope(int section,int iface,String vlan){}
    private record End(String address,int port){}
    private record Key(Scope scope,String transport,End a,End b){}
    private record Request(Scope scope,String transport,End client,End resolver,int id,String name,String type){}
    private record Question(long seq,long at){}
    private record Resolution(Scope scope,String client,String address){}
    private record Domain(String name,long from,long until,long seq){}
    private static <K,V> Map<K,V> window(int max){
        return new LinkedHashMap<>(256,0.75f,true){
            protected boolean removeEldestEntry(Map.Entry<K,V> e){return size()>max;}
        };
    }
    private final Map<Key,Flow> open=window(8192);
    private final Map<Request,Question> questions=window(8192);
    private final Map<Resolution,Domain> names=window(16384);
    final Map<Long,Flow> changed=new LinkedHashMap<>();
    long flows;
    static final class Flow {
        final long id;
        final Link link;
        final End a,b;
        final String transport;
        Long first,last;
        String app="",domain="",state="OBSERVED";
        long packets,sent,received,hostSeq,dnsSeq;
        int fins;
        boolean reused,ambiguous;
        Flow(long id,Link link,End a,End b,String protocol,Long now){
            this.id=id;this.link=link;this.a=a;this.b=b;this.transport=protocol;first=last=now;
        }
        String src(){return a.address();}
        int sport(){return a.port();}
        String dst(){return b.address();}
        int dport(){return b.port();}
    }
    record Result(long flow,long request,String visible){}
    static String domain(String value){
        if(value==null)return "";
        String s=value.toLowerCase(Locale.ROOT);
        if(s.endsWith("."))s=s.substring(0,s.length()-1);
        return s;
    }
    private static boolean inWindow(long from,long now,long length){
        return now>=from && now-from>=0 && now-from<length;
    }
    private long dns(Scope scope,End a,End b,Decoded d,long seq,Long now){
        if(now==null || d.dns().isEmpty() || !d.status().equals("VALID"))return 0;
        var q=d.dns().getFirst();
        if(!q.value().isEmpty())return 0;
        var key=new Request(scope,d.transport(),q.response()?b:a,q.response()?a:b,q.id(),domain(q.name()),q.type());
        if(!q.response()){
            questions.put(key,new Question(seq,now));
            return 0;
        }
        var pending=questions.remove(key);
        if(pending==null || !inWindow(pending.at(),now,30000))return 0;
        if(q.rcode()!=0)return pending.seq();
        // Follow only answer aliases reachable from this exact question. TTL is the shortest link.
        String target=key.name();
        long ttl=0xffffffffL;
        var seen=new HashSet<String>();
        for(int step=0;step<16 && seen.add(target);step++){
            String next=null;
            for(var rr:d.dns()){
                if(rr.value().isEmpty() || !domain(rr.name()).equals(target) || rr.ttl()<0)continue;
                if(rr.type().equals("CNAME")){
                    next=domain(rr.value());ttl=Math.min(ttl,rr.ttl());
                }else if(rr.type().equals("A") || rr.type().equals("AAAA")){
                    long seconds=Math.min(ttl,rr.ttl());
                    if(seconds<=0 || now>Long.MAX_VALUE-seconds*1000)continue;
                    var address=new Resolution(scope,b.address(),rr.value());
                    var old=names.get(address);
                    long until=now+seconds*1000;
                    boolean ambiguous=old!=null && old.from()<=now && now<old.until() && !old.name().equals(key.name());
                    names.put(address,new Domain(ambiguous?"":key.name(),now,ambiguous?Math.max(until,old.until()):until,seq));
                }
            }
            if(next==null)break;
            target=next;
        }
        return pending.seq();
    }
    Result accept(Link link,Decoded d,String vlan,long seq,Long now,int bytes){
        if(d.sourcePort()<0 || d.destinationPort()<0 || d.status().equals("INVALID") ||
                !(d.transport().equals("TCP")||d.transport().equals("UDP")))return new Result(0,0,"");
        var scope=new Scope(link.section(),link.index(),vlan);
        var src=new End(d.source(),d.sourcePort());
        var dst=new End(d.destination(),d.destinationPort());
        int order=src.address().compareTo(dst.address());
        boolean ascending=order<0 || order==0 && src.port()<=dst.port();
        var key=new Key(scope,d.transport(),ascending?src:dst,ascending?dst:src);
        boolean tcp=d.transport().equals("TCP"),syn=tcp && (d.flags()&2)!=0,ack=(d.flags()&16)!=0;
        var f=open.get(key);
        if(f==null || now!=null && f.last!=null && !inWindow(f.last,now,tcp?300000:30000)
                || syn && !ack && (!f.state.equals("SYN") || !src.equals(f.a)) || f.state.equals("RST")
                || f.fins==3 && (syn || (d.flags()&8)!=0)){
            boolean reverse=syn && ack || !d.dns().isEmpty() && d.dns().getFirst().response();
            f=new Flow(seq,link,reverse?dst:src,reverse?src:dst,d.transport(),now);
            if(!tcp)f.state="UDP";
            if(now!=null){
                var match=names.get(new Resolution(scope,f.src(),f.dst()));
                if(match!=null && now>=match.from() && now<match.until() && !match.name().isBlank()){
                    f.domain=match.name();f.dnsSeq=match.seq();
                }
            }
            open.put(key,f);
            flows++;
        }
        boolean forward=f.a.equals(src);
        f.packets++;
        if(forward)f.sent+=bytes;else f.received+=bytes;
        if(now!=null){if(f.first==null)f.first=now;f.last=now;}
        if(!d.application().isBlank())f.app=d.application();
        if(tcp){
            if((d.flags()&4)!=0)f.state="RST";
            else if((d.flags()&1)!=0){f.fins|=forward?1:2;f.state=f.fins==3?"BOTH_FIN":"FIN";}
            else if(f.fins==0)f.state=syn?(ack?"SYN_ACK":"SYN"):f.received>0&&f.sent>0?"BIDIRECTIONAL":"OBSERVED";
        }
        String visible=d.status().equals("VALID")?domain(d.tls()!=null && !d.tls().ech()?d.tls().sni():d.host()):"";
        if(!visible.isEmpty() && forward && !f.ambiguous){
            if(f.hostSeq!=0 && !visible.equals(f.domain)){
                f.domain="";f.hostSeq=0;f.dnsSeq=0;f.ambiguous=true;
            }else{
                if(!visible.equals(f.domain))f.dnsSeq=0;
                f.domain=visible;f.hostSeq=seq;
            }
        }
        changed.put(f.id,f);
        return new Result(f.id,dns(scope,src,dst,d,seq,now),visible);
    }
}
