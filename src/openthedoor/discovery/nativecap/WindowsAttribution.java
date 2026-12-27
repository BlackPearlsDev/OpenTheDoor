package openthedoor.discovery.nativecap;

import com.sun.jna.Memory;
import java.io.IOException;
import java.net.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * An optional live-only hint from a local socket-owner table. No process enumeration,
 * no memory reads, and no association to the App inside a VM or Android guest.
 * Call on the analytics worker, never on a capture callback.
 */
public final class WindowsAttribution {
    /** Side describes the owner relative to this packet, independently of any client/server role. */
    public record Match(long pid,String name,String source,long at,String confidence,
                        String side,String display,String instance){
        public Match(long pid,String name,String source,long at,String confidence){
            this(pid,name,source,at,confidence,"UNKNOWN",name,Long.toString(pid));
        }
    }
    record Endpoint(long pid,String side){}
    private static final Endpoint NONE=new Endpoint(0,"UNKNOWN");
    private record Key(String transport,String src,int sport,String dst,int dport){}
    private record Sample(long at,Optional<Match> result,ProcessHandle owner){}
    private static final int MAX_BYTES=2*1024*1024;
    private static final long MAX_SKEW=1500;
    private final Map<Key,Sample> recent=new LinkedHashMap<>();
    private final Map<String,String> labels=new LinkedHashMap<>();
    private long interval;
    private int budgets;

    /**
     * Compare a live, unambiguous TCP owner's path with the selected EXE. This is a path
     * match, not a byte identity or an attestation of the process. Retain neither path.
     */
    public static String relation(Match m,Path selected){
        if(m==null || selected==null || !WinApi.supported() || m.pid()<=0 ||
                !"GetExtendedTcpTable".equals(m.source()) || !"MEDIUM".equals(m.confidence()) ||
                !("SOURCE".equals(m.side()) || "DESTINATION".equals(m.side())))return "UNKNOWN";
        try{
            var handle=ProcessHandle.of(m.pid()).orElse(null);
            if(handle==null)return "UNKNOWN";
            var info=handle.info();
            if(info.startInstant().isEmpty() || info.command().isEmpty())return "UNKNOWN";
            long birth=info.startInstant().get().toEpochMilli();
            if(m.at()<birth || m.at()>System.currentTimeMillis()+50 ||
                    !(m.pid()+"@"+birth).equals(m.instance()))return "UNKNOWN";
            // String equality also protects case-sensitive directories on Windows.
            var exe=Path.of(info.command().get());
            if(exe.getFileSystem()!=selected.getFileSystem() ||
                    !Interfaces.clean(exe.getFileName().toString()).equals(m.name()) ||
                    !WindowsProcessLabel.local(exe))return "UNKNOWN";
            boolean exact=exe.toString().equals(selected.toString());
            // Missing files, aliases and hard links are inconclusive, not positive mismatches.
            if(!exact && (!WindowsProcessLabel.local(selected) || Files.isSameFile(exe,selected)))return "UNKNOWN";
            if(!handle.isAlive())return "UNKNOWN";
            return exact?"GAME":"OTHER";
        }catch(IOException | RuntimeException | LinkageError unavailable){return "UNKNOWN";}
    }

    public static boolean matches(Match m,Path selected){return "GAME".equals(relation(m,selected));}

    public synchronized Optional<Match> lookup(String transport,String src,int sport,String dst,int dport,long observedMillis){
        long now=System.currentTimeMillis();
        if(!WinApi.supported() || observedMillis<now-MAX_SKEW || observedMillis>now+50 ||
                !("TCP".equals(transport)||"UDP".equals(transport)) ||
                sport<1 || sport>65535 || dport<1 || dport>65535)return Optional.empty();
        if(src==null || dst==null || src.length()>45 || dst.length()>45)return Optional.empty();
        Key key=new Key(transport,src,sport,dst,dport);
        Sample prior=recent.get(key);
        // Never reuse a previous packet's direction for its reply. Do not retain dead owners.
        if(prior!=null && prior.at()>=now-250 && prior.at()<=now && observedMillis>=prior.at()){
            try{
                if(prior.owner()==null || prior.owner().isAlive())return prior.result();
            }catch(RuntimeException ignored){return Optional.empty();}
        }
        if(now<interval || now>=interval+1000){interval=now;budgets=16;recent.clear();}
        if(budgets==0)return Optional.empty();
        budgets--;
        var result=new Sample(now,Optional.empty(),null);
        try{
            byte[] a=address(src),b=address(dst);
            if(a.length!=b.length)return Optional.empty();
            boolean tcp=transport.equals("TCP");
            Endpoint found=owner(a,sport,b,dport,tcp);
            if(found.pid()>0)result=process(found,tcp,now,observedMillis).orElse(result);
        }catch(LinkageError|RuntimeException|UnknownHostException ignored){/* unavailable on this sample */}
        recent.put(key,result);
        return result.result();
    }

    private static byte[] address(String text)throws UnknownHostException {
        var address=InetAddress.getByName(TargetFilter.numeric(text));
        if(address.isLinkLocalAddress())throw new UnknownHostException();
        return address.getAddress();
    }

    private Optional<Sample> process(Endpoint found,boolean tcp,long at,long observed){
        var process=ProcessHandle.of(found.pid());
        if(process.isEmpty())return Optional.empty();
        var p=process.get();
        var info=p.info();
        if(info.startInstant().isEmpty() || info.startInstant().get().toEpochMilli()>Math.min(at,observed) ||
                info.command().isEmpty() || !p.isAlive() || System.currentTimeMillis()>observed+MAX_SKEW)
            return Optional.empty();
        Path file=Path.of(info.command().get());
        String name=Interfaces.clean(file.getFileName().toString());
        if(name.isBlank())return Optional.empty();
        String instance=found.pid()+"@"+info.startInstant().get().toEpochMilli();
        String display=labels.get(instance);
        if(display==null){
            display=WindowsProcessLabel.read(file,name);
            if(labels.size()>=128)labels.remove(labels.keySet().iterator().next());
            labels.put(instance,display);
        }
        if(!p.isAlive() || System.currentTimeMillis()>observed+MAX_SKEW)return Optional.empty();
        var result=new Match(found.pid(),name,tcp?"GetExtendedTcpTable":"GetExtendedUdpTable",at,tcp?"MEDIUM":"LOW",
                found.side(),display,instance);
        return Optional.of(new Sample(at,Optional.of(result),p));
    }

    private static Endpoint owner(byte[] a,int sport,byte[] b,int dport,boolean tcp){
        var api=WinApi.tables();
        int family=a.length==4?2:23;
        int[] bytes={0};
        for(int i=0;i<3;i++){
            int length=bytes[0];
            if(length<0 || length>MAX_BYTES)return NONE;
            try(var table=length==0?null:new Memory(length)){
                // TCP_TABLE_OWNER_PID_ALL = 5, UDP_TABLE_OWNER_PID = 1. No sorting.
                int rc=tcp?api.GetExtendedTcpTable(table,bytes,0,family,5,0):
                        api.GetExtendedUdpTable(table,bytes,0,family,1,0);
                if(rc==122 && bytes[0]>length)continue; // ERROR_INSUFFICIENT_BUFFER
                if(rc!=0 || table==null || length<4)return NONE;
                return endpoint(table,a,sport,b,dport,tcp);
            }
        }
        return NONE;
    }

    /** MIB_TCP[6]ROW_OWNER_PID / MIB_UDP[6]ROW_OWNER_PID, Windows SDK x64. */
    static long match(Memory table,byte[] a,int sport,byte[] b,int dport,boolean tcp){
        return endpoint(table,a,sport,b,dport,tcp).pid();
    }
    static Endpoint endpoint(Memory table,byte[] a,int sport,byte[] b,int dport,boolean tcp){
        if(table.size()<4 || table.size()>MAX_BYTES || a.length!=b.length ||
                (a.length!=4 && a.length!=16))return NONE;
        boolean v6=a.length==16;
        int width=v6?(tcp?56:28):(tcp?24:12);
        int start=!v6 && tcp?4:0;
        int port=v6?20:start+4;
        int remote=v6?24:12;
        int remotePort=v6?44:16;
        int count=table.getInt(0);
        if(count<0 || count>(table.size()-4)/width)return NONE;
        long picked=0;
        boolean source=false,destination=false;
        for(int i=0;i<count;i++){
            int row=4+i*width;
            int localPort=networkPort(table,row+port);
            if(localPort!=sport && localPort!=dport)continue;
            if(tcp){
                int state=table.getInt(row+(v6?48:0));
                if(state<3 || state>10)continue; // excludes listeners, TIME_WAIT and closed rows
            }
            byte[] local=table.getByteArray(row+start,a.length);
            if(!tcp && Arrays.equals(local,new byte[local.length]))return NONE; // unscoped UDP binding
            boolean forward=localPort==sport && Arrays.equals(local,a);
            boolean reverse=localPort==dport && Arrays.equals(local,b);
            if(!forward && !reverse)continue;
            if(tcp){
                int peerPort=networkPort(table,row+remotePort);
                byte[] peer=table.getByteArray(row+remote,a.length);
                forward &= peerPort==dport && Arrays.equals(peer,b);
                reverse &= peerPort==sport && Arrays.equals(peer,a);
                if(!forward && !reverse)continue;
            }
            long pid=Integer.toUnsignedLong(table.getInt(row+width-4));
            if(pid==0 || picked!=0 && (picked!=pid || !tcp && sport==dport))return NONE;
            picked=pid;
            source |= forward;
            destination |= reverse;
        }
        if(picked==0)return NONE;
        return new Endpoint(picked,source==destination?"UNKNOWN":source?"SOURCE":"DESTINATION");
    }
    private static int networkPort(Memory table,int offset){
        return (table.getByte(offset)&255)*256+(table.getByte(offset+1)&255);
    }
}
