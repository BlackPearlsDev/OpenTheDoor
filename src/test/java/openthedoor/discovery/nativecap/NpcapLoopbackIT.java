package openthedoor.discovery.nativecap;

import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import openthedoor.discovery.Wire;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.junit.jupiter.api.Assertions.*;

/** Explicit test only. Bound, private socket pairs and a kernel filter for their exact addresses and ports. */
@EnabledIfSystemProperty(named="otd.npcap.loopback",matches="true")
class NpcapLoopbackIT {
    private static final String LOCAL="127.0.0.1";
    private static final int COUNT=200;

    @Test void limitedUdpAndOwners()throws Exception{
        InetAddress local=InetAddress.getByName(LOCAL);
        try(var a=new DatagramSocket(0,local);var b=new DatagramSocket(0,local);
            var excluded=new DatagramSocket(0,local)){
            var id=Npcap.devices().stream().filter(d->d.available() && d.loopback()).findFirst().orElseThrow().id();
            int src=a.getLocalPort(),dst=b.getLocalPort();
            var owner=new WindowsAttribution().lookup("UDP",LOCAL,src,LOCAL,dst,System.currentTimeMillis());
            if(owner.isPresent())assertEquals(ProcessHandle.current().pid(),owner.get().pid());
            var started=new CountDownLatch(1);
            var stop=new AtomicBoolean();
            var seen=new AtomicInteger();
            var seq=new BitSet();
            var stats=new AtomicReference<Wire.Stats>();
            var sample=new byte[128];
            new Random(671).nextBytes(sample);
            String filter="udp and src host 127.0.0.1 and dst host 127.0.0.1 and src port "+src+" and dst port "+dst;
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
            try(var pool=Executors.newSingleThreadExecutor()){
                var task=pool.submit(()->{
                    Npcap.capture(id,filter,2048,new Wire.Sink(){
                        public void link(Wire.Link link){assertEquals(0,link.type());started.countDown();}
                        public void packet(Wire.Packet p){
                            byte[] data=p.bytes();
                            assertEquals(4+20+8+sample.length,data.length);
                            assertEquals(data.length,p.original());
                            assertTrue(p.ticks()>0);
                            assertEquals(src,(data[24]&255)*256+(data[25]&255));
                            assertEquals(dst,(data[26]&255)*256+(data[27]&255));
                            assertArrayEquals(Arrays.copyOfRange(sample,1,128),Arrays.copyOfRange(data,33,data.length));
                            int number=data[32]&255;
                            assertTrue(number<COUNT);
                            seq.set(number);
                            seen.incrementAndGet();
                        }
                        public void stats(Wire.Stats value){stats.set(value);}
                        public void warning(String code){System.out.println("Warning "+code);}
                    },()->stop.get() || System.nanoTime()>=deadline);
                    return null;
                });
                if(!started.await(3,TimeUnit.SECONDS)){task.get(10,TimeUnit.SECONDS);fail("Loopback not ready");}
                b.setSoTimeout(1000);
                var buffer=new byte[128];
                long t=System.nanoTime();
                try{
                    excluded.send(new DatagramPacket(sample,128,local,dst));
                    b.receive(new DatagramPacket(buffer,128));
                    for(int i=0;i<COUNT;i++){
                        if(task.isDone()){task.get();fail("Unexpected stop");}
                        sample[0]=(byte)i;
                        a.send(new DatagramPacket(sample,128,local,dst));
                        b.receive(new DatagramPacket(buffer,128));
                        assertArrayEquals(sample,buffer);
                        Thread.sleep(5);
                    }
                    Thread.sleep(350);
                }finally{stop.set(true);}
                task.get(3,TimeUnit.SECONDS);
                var values=stats.get();
                System.out.printf(Locale.ROOT,"Npcap %s loopback UDP sent=%d received=%d distinct=%d provider=%s drop=%s elapsed_ms=%.2f pid=%b%n",
                        Npcap.version(),COUNT,seen.get(),seq.cardinality(),values==null?"unknown":values.received(),
                        values==null?"unknown":values.dropped(),(System.nanoTime()-t)/1e6,owner.isPresent());
                assertTrue(seq.cardinality()>0);
            }
        }
    }

    @Test void currentTcpOwnerAndIdleStop()throws Exception{
        InetAddress local=InetAddress.getByName(LOCAL);
        try(var server=new ServerSocket(0,1,local);var client=new Socket(local,server.getLocalPort());
            var accepted=server.accept()){
            int src=client.getLocalPort(),dst=accepted.getLocalPort();
            var owner=new WindowsAttribution().lookup("TCP",LOCAL,src,LOCAL,dst,System.currentTimeMillis());
            System.out.printf("TCP current process owner=%b%n",owner.isPresent());
            assertEquals(ProcessHandle.current().pid(),owner.orElseThrow().pid());
            var id=Npcap.devices().stream().filter(d->d.available() && d.loopback()).findFirst().orElseThrow().id();
            var filter="tcp and src host 127.0.0.1 and dst host 127.0.0.1 and src port "+src+" and dst port "+dst;
            long t=System.nanoTime();
            Npcap.capture(id,filter,128,p->assertTrue(p.bytes().length<=128),()->System.nanoTime()-t>250_000_000L);
            assertTrue(System.nanoTime()-t<3_000_000_000L);
            System.out.printf(Locale.ROOT,"TCP idle stop ms=%.2f%n",(System.nanoTime()-t)/1e6);
        }
    }
}
