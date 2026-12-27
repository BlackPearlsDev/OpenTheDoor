package openthedoor.android;

import java.io.IOException;
import java.net.*;
import java.util.*;
import openthedoor.discovery.decode.Decoder;

/**
 * Optional secondary evidence on older Android. No disk cache or inferred reverse DNS.
 * Only connected sockets for one verified UID, sampled during the authorised VPN stream.
 */
final class AndroidSockets implements AutoCloseable {
    private final String serial;
    private final AdbClient adb;
    private final int uid;
    record Tuple(String protocol,String local,int port,String peer,int service){}
    record Sample(long second,long created,Set<Tuple> tuples){}
    private volatile Sample latest;
    private volatile int checks,errors;
    private volatile boolean closed;
    private Thread worker;

    AndroidSockets(int uid,String serial,AdbClient adb){this.uid=uid;this.serial=serial;this.adb=adb;}
    int checks(){return checks;}
    int errors(){return errors;}

    void start(Runnable loadLabel){
        worker=Thread.ofVirtual().name("otd-android-selected-sockets").start(()->{
            boolean initial=true;
            while(!closed){
                try{
                    var next=parse(adb.selectedSockets(serial,uid),uid);
                    if(closed)return;
                    latest=next;checks++;
                }catch(IOException|RuntimeException unavailable){
                    latest=null;errors++;
                }
                if(closed)return;
                if(initial){initial=false;loadLabel.run();}
                if(checks==0 && errors>=3)return;
                try{Thread.sleep(750);}
                catch(InterruptedException stopped){return;}
            }
        });
    }

    public void close(){
        closed=true;
        if(worker!=null)worker.interrupt();
        latest=null;
    }

    private record Address(String ip,int port){}
    private static Address address(String value,boolean v6)throws IOException{
        int pos=v6?32:8;
        if(value.length()!=pos+5 || value.charAt(pos)!=':')throw new IOException("ADDRESS");
        byte[] raw=HexFormat.of().parseHex(value,0,pos);
        for(int start=0;start<raw.length;start+=4){
            for(int i=0;i<2;i++){
                byte b=raw[start+i];raw[start+i]=raw[start+3-i];raw[start+3-i]=b;
            }
        }
        // getByAddress handles IPv4-mapped v6 without consulting a resolver.
        return new Address(io.netty.util.NetUtil.toAddressString(InetAddress.getByAddress(raw)),Integer.parseInt(value.substring(pos+1),16));
    }

    static Sample parse(String response,int uid)throws IOException{
        var lines=response.lines().toList();
        if(uid<10000 || uid>99999 || lines.size()<10 || lines.size()>4106)throw new IOException("TABLE");
        long second=Long.parseLong(lines.getFirst()),end=Long.parseLong(lines.getLast());
        if(second<=0 || second>end || end-second>1)throw new IOException("STALE");
        var tuples=new HashSet<Tuple>();
        int cursor=1;
        for(var table:List.of("tcp","tcp6","udp","udp6")){
            if(!lines.get(cursor++).equals("table:"+table))throw new IOException("TABLE");
            boolean v6=table.endsWith("6");
            while(cursor<lines.size() && !lines.get(cursor).startsWith("status:")){
                var fields=lines.get(cursor++).strip().split("\\s+",9);
                if(fields.length<8 || !fields[7].equals(Integer.toString(uid)))throw new IOException("UID");
                if(!fields[3].equals("01"))continue; // established TCP or connected UDP only
                var a=address(fields[1],v6);
                if(!a.ip.equals("10.215.173.1") && !a.ip.equals("fd00:2:fd00:1:fd00:1:fd00:1"))continue;
                var b=address(fields[2],v6);
                if(a.port>0 && b.port>0)tuples.add(new Tuple(table.startsWith("tcp")?"TCP":"UDP",a.ip,a.port,b.ip,b.port));
            }
            if(cursor>=lines.size() || !Set.of("status:0","status:1").contains(lines.get(cursor++)))throw new IOException("STATUS");
        }
        if(cursor!=lines.size()-1)throw new IOException("END");
        return new Sample(second,System.nanoTime(),Set.copyOf(tuples));
    }

    boolean matches(byte[] frame,String side,long millis){
        return !closed && matches(latest,frame,side,millis);
    }

    static boolean matches(Sample sample,byte[] frame,String side,long millis){
        if(sample==null || sample.tuples.isEmpty() || millis<0 || !("SOURCE".equals(side)||"DESTINATION".equals(side))
                || System.nanoTime()-sample.created>1_800_000_000L || Math.abs(millis/1000-sample.second)>1)return false;
        var d=Decoder.decode(1,frame,frame.length);
        if(d.sourcePort()<=0 || d.destinationPort()<=0 || !d.status().equals("VALID"))return false;
        boolean sent=side.equals("SOURCE");
        return sample.tuples.contains(new Tuple(d.transport(),sent?d.source():d.destination(),
                sent?d.sourcePort():d.destinationPort(),sent?d.destination():d.source(),sent?d.destinationPort():d.sourcePort()));
    }
}
