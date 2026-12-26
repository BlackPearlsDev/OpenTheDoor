package openthedoor.discovery.nativecap;

import com.sun.jna.*;
import com.sun.jna.ptr.PointerByReference;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;
import openthedoor.discovery.Wire;

/** Explicitly selected, non-promiscuous capture. No native handle escapes its owner thread. */
public final class Npcap {
    private Npcap(){}
    public record Device(String id,String name,String description,String type,List<String> addresses,
                         boolean loopback,boolean virtual,String state,boolean available){
        public Device{addresses=List.copyOf(addresses);}
    }
    private static final Pattern NAME=Pattern.compile(
            "(?i)\\\\Device\\\\NPF_(?:Loopback|\\{[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}\\})");
    private static final Pattern VERSION=Pattern.compile("(?i)Npcap version ([0-9.]+[a-zA-Z0-9.-]*)");

    /** Deliberately excludes remote, injection, file processing and monitor-mode entry points. */
    interface Api extends Library {
        String pcap_lib_version();
        int pcap_findalldevs(PointerByReference devices,Pointer err);
        void pcap_freealldevs(Pointer devices);
        Pointer pcap_create(String id,Pointer err);
        int pcap_set_snaplen(Pointer handle,int size);
        int pcap_set_promisc(Pointer handle,int mode);
        int pcap_set_timeout(Pointer handle,int ms);
        int pcap_set_buffer_size(Pointer handle,int bytes);
        int pcap_activate(Pointer handle);
        int pcap_datalink(Pointer handle);
        int pcap_compile(Pointer handle,Pointer program,String expression,int optimize,int netmask);
        int pcap_setfilter(Pointer handle,Pointer program);
        int pcap_offline_filter(Pointer program,Pointer header,Pointer bytes);
        void pcap_freecode(Pointer program);
        int pcap_setnonblock(Pointer handle,int enabled,Pointer err);
        int pcap_next_ex(Pointer handle,PointerByReference header,PointerByReference bytes);
        int pcap_stats(Pointer handle,Pointer stats);
        void pcap_close(Pointer handle);
    }

    record Probe(String status,String version,Api api){}
    private static volatile Probe ready;

    @FunctionalInterface interface Loader { Api load() throws IOException; }

    private static Probe probe(){
        if(!WinApi.supported())return new Probe("UNSUPPORTED","",null);
        try {
            String driver=WinApi.driver();
            if(!driver.equals("READY"))return new Probe(driver,"",null);
            Probe loaded=ready;
            if(loaded!=null)return loaded;
            loaded=inspect(()->WinApi.npcap(Api.class));
            if(loaded.api()!=null)ready=loaded;
            return loaded;
        }catch(LinkageError|RuntimeException e){return new Probe("LOAD_ERROR","",null);}
    }

    static Probe inspect(Loader loader){
        try{
            Api api=loader.load();
            var matcher=VERSION.matcher(Objects.toString(api.pcap_lib_version(),""));
            if(!matcher.find())return new Probe("INCOMPATIBLE","",null);
            return new Probe("READY",matcher.group(1),api);
        }catch(NoSuchFileException e){return new Probe("ABSENT","",null);}
        catch(AccessDeniedException|SecurityException e){return new Probe("PERMISSION","",null);}
        catch(IOException|LinkageError|RuntimeException e){return new Probe("LOAD_ERROR","",null);}
    }

    public static String status(){return probe().status();}
    public static String version(){return probe().version();}
    public static String validate(String expression){return TargetFilter.validate(expression);}

    /** Enumeration only. A listed adapter can still fail when an explicit open is attempted. */
    public static List<Device> devices()throws IOException {
        var adapters=new Interfaces();
        Api api=probe().api();
        if(api!=null){
            try(var err=new Memory(256)){
                var pointer=new PointerByReference();
                if(api.pcap_findalldevs(pointer,err)!=0)throw new IOException("ENUMERATION");
                Pointer first=pointer.getValue();
                try{
                    int count=0;
                    for(Pointer item=first;item!=null;item=item.getPointer(0)){
                        if(++count>4096)throw new IOException("ENUMERATION");
                        // pcap_if_t contains four pointers followed by a 32-bit flags field.
                        var name=item.getPointer(8);
                        if(name==null)continue;
                        String id=name.getString(0);
                        if(!NAME.matcher(id).matches())continue;
                        var desc=item.getPointer(16);
                        adapters.add(id,desc==null?"":desc.getString(0),item.getInt(32));
                    }
                }finally{if(first!=null)api.pcap_freealldevs(first);}
            }catch(LinkageError|RuntimeException ex){throw new IOException("ENUMERATION");}
        }
        return adapters.snapshot();
    }

    /** The caller supplies explicit consent, time/volume limits and non-blocking packet admission. */
    public static void capture(String id,String filter,int snaplen,Wire.Sink sink,BooleanSupplier stopped)throws IOException {
        Objects.requireNonNull(stopped);Objects.requireNonNull(sink);
        String expression;
        try{expression=validate(filter);}catch(IllegalArgumentException ex){throw new IOException("FILTER");}
        if(snaplen<64 || snaplen>262144)throw new IOException("SNAPLEN");
        if(id==null || !NAME.matcher(id).matches())throw new IOException("INTERFACE");
        if(stopped.getAsBoolean())return;
        var check=probe();
        if(check.api()==null)throw new IOException(check.status());
        Device device=devices().stream().filter(d->d.available() && d.id().equals(id)).findFirst()
                .orElseThrow(()->new IOException("INTERFACE"));
        if(stopped.getAsBoolean())return;
        acquire(check.api(),device,expression,snaplen,sink,stopped);
    }

    static void acquire(Api api,Device device,String expression,int snaplen,Wire.Sink sink,
                        BooleanSupplier stopped)throws IOException {
        try(var err=new Memory(256)){
            Pointer handle=api.pcap_create(device.id(),err);
            if(handle==null)throw new IOException("ACTIVATE");
            try{
                if(api.pcap_set_promisc(handle,0)!=0 || api.pcap_set_snaplen(handle,snaplen)!=0
                        || api.pcap_set_buffer_size(handle,1<<20)!=0 || api.pcap_set_timeout(handle,50)!=0)
                    throw new IOException("ACTIVATE");
                int activation=api.pcap_activate(handle);
                if(activation<0)throw new IOException(switch(activation){
                    case -8,-11 -> "PERMISSION";
                    case -5,-9 -> "INTERFACE";
                    default -> "ACTIVATE";
                });
                int link=api.pcap_datalink(handle);
                if(link!=0 && link!=1)throw new IOException("LINK");
                var iface=new Wire.Link(0,0,link,snaplen,6,0,device.name(),device.description());
                try(var program=new Memory(16)){
                    program.clear();
                    if(api.pcap_compile(handle,program,expression,1,-1)!=0)throw new IOException("FILTER");
                    try{
                        if(api.pcap_setfilter(handle,program)!=0)throw new IOException("FILTER");
                        if(api.pcap_setnonblock(handle,1,err)!=0)throw new IOException("NONBLOCK");
                        sink.format("NPCAP");
                        sink.link(iface);
                        if(activation!=0)sink.warning("ACTIVATE_WARNING");
                        poll(api,handle,program,iface,sink,stopped);
                    }finally{api.pcap_freecode(program);}
                }
            }finally{api.pcap_close(handle);}
        }catch(LinkageError e){throw new IOException("LOAD_ERROR");}
    }

    private static void poll(Api api,Pointer handle,Pointer program,Wire.Link iface,Wire.Sink sink,
                             BooleanSupplier stopped)throws IOException {
        var header=new PointerByReference();
        var bytes=new PointerByReference();
        try(var stats=new Memory(64)){
            long last=System.nanoTime();
            try{
                while(!Thread.currentThread().isInterrupted() && !stopped.getAsBoolean()){
                    int code=api.pcap_next_ex(handle,header,bytes);
                    if(code==1){
                        Pointer h=header.getValue(), data=bytes.getValue();
                        if(h==null || data==null)throw new IOException("HEADER");
                        // Npcap on Windows x64 uses two 32-bit longs for timeval, then two uint32 lengths.
                        long seconds=Integer.toUnsignedLong(h.getInt(0));
                        int micros=h.getInt(4),cap=h.getInt(8),orig=h.getInt(12);
                        if(micros<0 || micros>=1_000_000 || cap<0 || cap>iface.snaplen() || orig<cap)
                            throw new IOException("HEADER");
                        // A second check also excludes packets queued before activation of the filter.
                        if(api.pcap_offline_filter(program,h,data)!=0)
                            sink.packet(new Wire.Packet(iface,seconds*1_000_000L+micros,orig,-1,data.getByteArray(0,cap)));
                        else sink.warning("FILTER_MISMATCH");
                    }else if(code==0)LockSupport.parkNanos(2_000_000L);
                    else throw new IOException("READ");
                    long now=System.nanoTime();
                    if(now-last>=1_000_000_000L){
                        report(api,handle,stats,iface,sink,false);
                        last=now;
                    }
                }
            }finally{report(api,handle,stats,iface,sink,true);}
        }
    }

    private static void report(Api api,Pointer handle,Memory stats,Wire.Link iface,Wire.Sink sink,boolean last)
            throws IOException {
        if(api.pcap_stats(handle,stats)==0){
            sink.stats(new Wire.Stats(iface,System.currentTimeMillis()*1000L,
                    Integer.toUnsignedLong(stats.getInt(0)),Integer.toUnsignedLong(stats.getInt(4))));
        }else if(last)sink.warning("STATS_UNAVAILABLE");
    }
}
