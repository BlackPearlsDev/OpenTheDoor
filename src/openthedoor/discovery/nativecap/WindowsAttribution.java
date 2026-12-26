package openthedoor.discovery.nativecap;

import com.sun.jna.Memory;
import java.net.*;
import java.nio.file.Path;
import java.util.*;

/**
 * An optional live-only hint from a local socket-owner table. No process enumeration,
 * no memory reads, and no association to the App inside a VM or Android guest.
 * Call on the analytics worker, never on a capture callback.
 */
public final class WindowsAttribution {
    public record Match(long pid,String name,String source,long at,String confidence){}
    private record Key(String transport,String src,int sport,String dst,int dport){}
    private record Sample(long at,Optional<Match> result){}
    private static final int MAX_BYTES=2*1024*1024;
    private static final long MAX_SKEW=1500;
    private final Map<Key,Sample> recent=new LinkedHashMap<>();
    private long interval;
    private int budgets;

    public synchronized Optional<Match> lookup(String transport,String src,int sport,String dst,int dport,long observedMillis){
        long now=System.currentTimeMillis();
        if(!WinApi.supported() || observedMillis<now-MAX_SKEW || observedMillis>now+50 ||
                !("TCP".equals(transport)||"UDP".equals(transport)) ||
                sport<1 || sport>65535 || dport<1 || dport>65535)return Optional.empty();
        if(src==null || dst==null || src.length()>45 || dst.length()>45)return Optional.empty();
        Key key=new Key(transport,src,sport,dst,dport);
        Sample prior=recent.get(key);
        if(prior!=null && prior.at()>=now-250 && prior.at()<=now && observedMillis>=prior.at())
            return prior.result();
        if(now<interval || now>=interval+1000){interval=now;budgets=16;recent.clear();}
        if(budgets==0)return Optional.empty();
        budgets--;
        Optional<Match> result;
        try{
            byte[] a=address(src),b=address(dst);
            if(a.length!=b.length)return Optional.empty();
            boolean tcp=transport.equals("TCP");
            long pid=owner(a,sport,b,dport,tcp);
            result=pid>0?process(pid,tcp,now,observedMillis):Optional.empty();
        }catch(LinkageError|RuntimeException|UnknownHostException failure){result=Optional.empty();}
        recent.put(key,new Sample(now,result));
        return result;
    }

    private static byte[] address(String text)throws UnknownHostException {
        var address=InetAddress.getByName(TargetFilter.numeric(text));
        if(address.isLinkLocalAddress())throw new UnknownHostException();
        return address.getAddress();
    }

    private static Optional<Match> process(long pid,boolean tcp,long at,long observed){
        var process=ProcessHandle.of(pid);
        if(process.isEmpty())return Optional.empty();
        var p=process.get();
        var info=p.info();
        if(info.startInstant().isEmpty() || info.startInstant().get().toEpochMilli()>Math.min(at,observed) ||
                info.command().isEmpty() || !p.isAlive() || System.currentTimeMillis()>observed+MAX_SKEW)
            return Optional.empty();
        String name=Interfaces.clean(Path.of(info.command().get()).getFileName().toString());
        if(name.isBlank())return Optional.empty();
        return Optional.of(new Match(pid,name,tcp?"GetExtendedTcpTable":"GetExtendedUdpTable",at,tcp?"MEDIUM":"LOW"));
    }

    private static long owner(byte[] a,int sport,byte[] b,int dport,boolean tcp){
        var api=WinApi.tables();
        int family=a.length==4?2:23;
        int[] bytes={0};
        for(int i=0;i<3;i++){
            int length=bytes[0];
            if(length<0 || length>MAX_BYTES)return 0;
            try(var table=length==0?null:new Memory(length)){
                // TCP_TABLE_OWNER_PID_ALL = 5, UDP_TABLE_OWNER_PID = 1. No sorting.
                int rc=tcp?api.GetExtendedTcpTable(table,bytes,0,family,5,0):
                        api.GetExtendedUdpTable(table,bytes,0,family,1,0);
                if(rc==122 && bytes[0]>length)continue; // ERROR_INSUFFICIENT_BUFFER
                if(rc!=0 || table==null || length<4)return 0;
                return match(table,a,sport,b,dport,tcp);
            }
        }
        return 0;
    }

    /** MIB_TCP[6]ROW_OWNER_PID / MIB_UDP[6]ROW_OWNER_PID, Windows SDK x64. */
    static long match(Memory table,byte[] a,int sport,byte[] b,int dport,boolean tcp){
        boolean v6=a.length==16;
        int width=v6?(tcp?56:28):(tcp?24:12);
        int start=!v6 && tcp?4:0;
        int port=v6?20:start+4;
        int remote=v6?24:12;
        int remotePort=v6?44:16;
        int count=table.getInt(0);
        if(count<0 || count>(table.size()-4)/width)return 0;
        long picked=0;
        for(int i=0;i<count;i++){
            int row=4+i*width;
            int localPort=networkPort(table,row+port);
            if(localPort!=sport && localPort!=dport)continue;
            if(tcp){
                int state=table.getInt(row+(v6?48:0));
                if(state<3 || state>10)continue; // excludes listeners, TIME_WAIT and closed rows
            }
            byte[] local=table.getByteArray(row+start,a.length);
            if(!tcp && Arrays.equals(local,new byte[local.length]))return 0; // unscoped UDP binding
            boolean forward=localPort==sport && Arrays.equals(local,a);
            boolean reverse=localPort==dport && Arrays.equals(local,b);
            if(!forward && !reverse)continue;
            if(tcp){
                int peerPort=networkPort(table,row+remotePort);
                byte[] peer=table.getByteArray(row+remote,a.length);
                if(!(forward && peerPort==dport && Arrays.equals(peer,b)) &&
                        !(reverse && peerPort==sport && Arrays.equals(peer,a)))continue;
            }
            long pid=Integer.toUnsignedLong(table.getInt(row+width-4));
            if(pid==0 || picked!=0 && (picked!=pid || !tcp && sport==dport))return 0;
            picked=pid;
        }
        return picked;
    }
    private static int networkPort(Memory table,int offset){
        return (table.getByte(offset)&255)*256+(table.getByte(offset+1)&255);
    }
}
