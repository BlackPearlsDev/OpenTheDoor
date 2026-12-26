import java.net.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import openthedoor.discovery.CaptureService;
import openthedoor.discovery.Discovery.*;
import openthedoor.discovery.nativecap.Npcap;
import openthedoor.storage.*;

/**
 * Manual integration test. Only two owned IPv4 UDP sockets, both on 127.0.0.1.
 * Keep both bindings until the capture worker closes. Never use an existing project.
 */
public final class DiscoveryLiveBench {
    private static final String LOCAL="127.0.0.1";
    private static final int PAYLOAD=128,FRAME=4+20+8+PAYLOAD;
    private static final int BURSTS=Boolean.getBoolean("lab.extended")?6000:550,PER_BURST=4,TOTAL=BURSTS*PER_BURST;
    private static final long PART=65536;
    private static void require(boolean valid,String message){
        if(!valid)throw new IllegalStateException(message);
    }
    private static byte[] payload(int i){
        var b=ByteBuffer.allocate(PAYLOAD).putInt(0x4f544436).putInt(i);
        while(b.hasRemaining())b.put((byte)(i+b.position()));
        return b.array();
    }
    private static long heap(){
        Runtime runtime=Runtime.getRuntime();
        return runtime.totalMemory()-runtime.freeMemory();
    }
    private static void ready(ProjectStore store,Project project,CaptureJob job)throws Exception {
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        // Link metadata is submitted after the native filter has been set.
        try(var db=store.connect(project);
            var statement=db.prepareStatement("SELECT link FROM capture_interfaces WHERE capture=?")){
            statement.setLong(1,Long.parseLong(job.progress().id()));
            while(System.nanoTime()<until && job.progress().active()){
                try(var rows=statement.executeQuery()){
                    if(rows.next()){
                        require(rows.getInt(1)==0 && !rows.next(),"Expected one DLT_NULL interface");
                        return;
                    }
                }
                Thread.sleep(25);
            }
        }
        throw new IllegalStateException("Capture unavailable: "+job.progress().state()+" "+job.progress().issue());
    }

    private static void verify(ProjectStore store,Project project,int source,int destination,Progress saved)throws Exception {
        require(store.integrity(project),"SQLite integrity");
        try(var service=new CaptureService(store,project)){
            var summary=service.data().summary(saved.id());
            require(saved.equals(summary.progress()),"Progress changed after reopen");
            require(summary.rawAvailable() && summary.interfaces()==1 && summary.warnings()==0 &&
                    "NPCAP".equals(summary.format()),"Unexpected metadata");
        }
        int n=0,parts=0,matches=0;
        try(var db=store.connect(project);var statement=db.createStatement()){
            try(var rows=statement.executeQuery("""
                    SELECT seq,original,size,part,transport,src,sport,dst,dport,body,ticks
                    FROM capture_packets ORDER BY seq""")){
                while(rows.next()){
                    require(rows.getInt(1)==n+1 && rows.getInt(2)==FRAME && rows.getInt(3)==FRAME &&
                            rows.getLong(11)>0,"Frame length, sequence or timestamp");
                    parts=rows.getInt(4);
                    require(parts==n/(PART/FRAME)+1,"Rotation");
                    require("UDP".equals(rows.getString(5)) && LOCAL.equals(rows.getString(6)) &&
                            rows.getInt(7)==source && LOCAL.equals(rows.getString(8)) &&
                            rows.getInt(9)==destination,"Unexpected tuple");
                    byte[] data=rows.getBytes(10);
                    require(data!=null && data.length==FRAME && Arrays.equals(data,FRAME-PAYLOAD,FRAME,payload(n),0,PAYLOAD),
                            "Payload mismatch at "+n);
                    n++;
                }
            }
            try(var rows=statement.executeQuery("SELECT pid,source,confidence FROM capture_processes")){
                while(rows.next()){
                    require(rows.getLong(1)==ProcessHandle.current().pid() &&
                            "GetExtendedUdpTable".equals(rows.getString(2)) && "LOW".equals(rows.getString(3)),
                            "Unexpected attribution");
                    matches++;
                }
            }
        }
        System.out.printf(Locale.ROOT,"reopened SQLite integrity=ok frames=%d parts=%d pid_matches=%d disk_bytes=%d%n",
                n,parts,matches,store.usedBytes(project));
        require(n==TOTAL && parts>1 && matches>0,"Incomplete evidence");
    }
    public static void main(String[] args)throws Exception {
        require(Arrays.equals(args,new String[]{"--loopback"}),"Explicit --loopback required");
        require(Npcap.status().equals("READY"),"Npcap unavailable: "+Npcap.status());
        var device=Npcap.devices().stream().filter(d->d.available() && d.loopback() &&
                d.id().equalsIgnoreCase("\\Device\\NPF_Loopback")).findFirst().orElseThrow();
        Path home=Files.createTempDirectory("otd-live-lab-");
        System.out.printf(Locale.ROOT,"Npcap=%s test_dir=%s%n",Npcap.version(),home);
        var bind=new InetSocketAddress(InetAddress.getByName(LOCAL),0);
        String projectId;
        Progress saved;
        int source,destination;
        try(var tx=new DatagramSocket(bind);var rx=new DatagramSocket(bind);var store=new ProjectStore(home)){
            source=tx.getLocalPort();destination=rx.getLocalPort();
            require(source>0 && destination>0 && source!=destination,"Need two dedicated sockets");
            tx.connect(rx.getLocalSocketAddress());
            rx.connect(tx.getLocalSocketAddress());
            rx.setSoTimeout(1500);
            String filter="udp and src host "+LOCAL+" and dst host "+LOCAL+" and src port "+source+" and dst port "+destination;
            var project=store.create("Loopback integration","");
            projectId=project.id();
            try(var service=new CaptureService(store,project)){
                var job=service.live(device.id(),filter,new Options(true,true,2048,BURSTS/50+15,4L<<20,PART));
                ready(store,project,job);
                long start=System.nanoTime(),heapStart=heap(),peak=heapStart;
                int maxQueue=0,received=0;
                for(int burst=1;burst<=BURSTS;burst++){
                    require(job.progress().active(),"Capture stopped early");
                    for(int i=0;i<PER_BURST;i++){
                        byte[] bytes=payload(received);
                        tx.send(new DatagramPacket(bytes,bytes.length));
                        var incoming=new DatagramPacket(new byte[PAYLOAD+1],PAYLOAD+1);
                        rx.receive(incoming);
                        require(incoming.getLength()==PAYLOAD && Arrays.equals(incoming.getData(),0,PAYLOAD,bytes,0,PAYLOAD),
                                "Socket receive mismatch");
                        received++;
                    }
                    peak=Math.max(peak,heap());
                    maxQueue=Math.max(maxQueue,job.progress().queue());
                    long pause=start+TimeUnit.MILLISECONDS.toNanos(20L*burst)-System.nanoTime();
                    if(pause>0)TimeUnit.NANOSECONDS.sleep(pause);
                }
                long elapsed=System.nanoTime()-start;
                for(int n=0;n<40 && job.progress().delivered()<TOTAL;n++)Thread.sleep(25);
                long stop=System.nanoTime();
                job.stop();
                saved=job.await();
                double stopMs=(System.nanoTime()-stop)/1e6;
                System.out.printf(Locale.ROOT,"sent=%d received=%d traffic_ms=%.2f packets_s=%.2f stop_ms=%.2f "+
                        "sampled_queue_peak=%d sampled_heap_start=%d sampled_heap_peak=%d%n%s%n",
                        TOTAL,received,elapsed/1e6,TOTAL*1e9/elapsed,stopMs,maxQueue,heapStart,peak,saved);
                require(!service.active() && "COMPLETE".equals(saved.state()) && saved.delivered()==TOTAL &&
                        saved.accepted()==TOTAL && saved.stored()==TOTAL && saved.bytes()==(long)TOTAL*FRAME &&
                        saved.rejected()==0 && saved.truncated()==0 && saved.incomplete()==0 && saved.pending()==0 &&
                        saved.pressure()==0 && saved.queue()==0 && saved.flows()==1 && saved.destinations()==1,
                        "Capture accounting");
            }
        }
        try(var store=new ProjectStore(home)){
            verify(store,store.open(projectId),source,destination,saved);
        }
        System.out.println("PASS");
    }
}
