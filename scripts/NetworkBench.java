import openthedoor.network.*;
import openthedoor.storage.*;
import java.util.*;
import java.nio.file.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.sql.*;

/** Synthetic loopback only. Direct service calls and the actual local client, no installed trust changes. */
public class NetworkBench {
    static final char[] password=UUID.randomUUID().toString().toCharArray();
    static final byte[] block=new byte[512];
    static final AtomicLong peak=new AtomicLong();
    static void peak(){
        var vm=Runtime.getRuntime();
        peak.accumulateAndGet(vm.totalMemory()-vm.freeMemory(),Math::max);
    }
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);}
    static ListenerConfig make(Transport t,Path key,int port){
        return new ListenerConfig(UUID.randomUUID().toString(),t.name(),"",t,"127.0.0.1",port,90,64,1048576,true,
                "/ws",t.http()?List.of(new MockRoute("POST","/bench",200,"application/octet-stream",Map.of(),block)):List.of(),
                404,"",t.secure()?key.toString():"","AUTO");
    }
    static void verify(ProjectStore store,Project p,ListenerView v,int expected)throws Exception {
        var stats=v.stats();
        check(stats.recorded()==stats.received() && stats.pending()==0 && stats.rejected()+stats.incomplete()==0,"accounting "+stats);
        check(v.bytesIn()>=expected && v.bytesOut()>=expected,"byte counters "+v.config().transport()+" "+v.bytesIn()+" "+v.bytesOut());
        var positions=new HashMap<String,Integer>();
        long total=0;
        try(var db=store.connect(p); var stmt=db.prepareStatement("""
                SELECT connection_id,direction,payload FROM network_events WHERE session_id=? AND
                kind IN ('TCP_FRAGMENT','UDP_DATAGRAM','HTTP_REQUEST','HTTP_RESPONSE','WS_TEXT','WS_BINARY')
                ORDER BY seq""")){
            stmt.setString(1,v.session());
            try(var rs=stmt.executeQuery()){
                while(rs.next()){
                    String key=rs.getLong(1)+rs.getString(2);
                    var b=rs.getBytes(3);
                    int n=positions.getOrDefault(key,0);
                    for(byte x:b)if(x!=block[n++%block.length])throw new AssertionError("corrupt payload");
                    total+=b.length;
                    positions.put(key,n);
                }
            }
        }
        check(total==2L*expected && positions.values().stream().allMatch(n->n%block.length==0),"binary integrity "+total);
    }
    public static void main(String[] args)throws Exception {
        var dir=Files.createDirectory(Path.of(args[0])).toAbsolutePath();
        var key=dir.resolve("test.p12");
        new Random(24).nextBytes(block);
        Certificates.generate(key,"test",password);
        try(var store=new ProjectStore(dir.resolve("workspace"))){
            var project=store.create("bench","");
            try(var service=new NetworkService(store,project);var pool=Executors.newVirtualThreadPerTaskExecutor()){
                var list=new EnumMap<Transport,ListenerConfig>(Transport.class);
                for(var t:Transport.values()){
                    var c=make(t,key,t==Transport.UDP?service.listener(list.get(Transport.TCP).id()).port():0);
                    list.put(t,c);service.save(c);service.start(c.id(),true,password);
                    check(service.listener(c.id()).state()==State.RUNNING,service.listener(c.id()).toString());
                }
                check(service.listeners().size()==6,"six listeners");
                var tcp=list.get(Transport.TCP);
                var collision=make(Transport.TCP,key,service.listener(tcp.id()).port());
                service.save(collision);service.start(collision.id(),false,password);
                check(service.listener(collision.id()).state()==State.FAILED && service.listeners().stream()
                        .filter(v->v.state()==State.RUNNING).count()==6,"isolation");
                System.out.println("PASS six listeners + isolated port conflict");
                int maxPeers=0;
                for(var c:list.values()){
                    int count=switch(c.transport()){case TCP -> 16;case UDP -> 4;default -> 8;};
                    int rounds=switch(c.transport()){case TCP -> 64;case UDP -> 50;default -> 24;};
                    var ready=new CyclicBarrier(count+1);
                    var done=new CyclicBarrier(count+1);
                    var release=new CountDownLatch(1);
                    var go=new CountDownLatch(1);
                    var timers=new AtomicLong();
                    var tasks=new ArrayList<Future<?>>();
                    for(int i=0;i<count;i++)tasks.add(pool.submit(()->{
                        try(var client=new LocalTestClient(service,c.id(),password)){
                            ready.await(30,TimeUnit.SECONDS);
                            go.await(10,TimeUnit.SECONDS);
                            for(int j=0;j<rounds;j++){
                                var res=client.send(block,true,"POST","/bench");
                                check(Arrays.equals(block,res.body()),"echo "+c.transport());
                                timers.addAndGet(res.micros());peak();
                                if(c.transport()==Transport.UDP)Thread.sleep(2);
                            }
                            done.await(45,TimeUnit.SECONDS);
                            if(!release.await(10,TimeUnit.SECONDS))throw new TimeoutException();
                        }catch(Exception|Error e){e.printStackTrace();throw new RuntimeException(e);}
                    }));
                    ready.await(40,TimeUnit.SECONDS);
                    long t=System.nanoTime();
                    go.countDown();
                    done.await(50,TimeUnit.SECONDS);
                    double ms=(System.nanoTime()-t)/1e6;
                    int connected=(int)service.peers().stream().filter(p->p.active() && p.listener().equals(c.id())).count();
                    release.countDown();
                    check(connected==count,"active peers "+c.transport());
                    maxPeers=Math.max(maxPeers,connected);
                    for(var f:tasks)f.get(10,TimeUnit.SECONDS);
                    t=System.nanoTime();
                    service.stop(c.id());
                    double drain=(System.nanoTime()-t)/1e6;
                    var v=service.listener(c.id());
                    verify(store,project,v,count*rounds*block.length);
                    System.out.printf(Locale.ROOT,"PASS %s clients=%d peers=%d exchanges=%d ms=%.2f mean_rtt_us=%d stop_ms=%.2f recorded=%d bytes=%d%n",
                            c.transport(),count,connected,count*rounds,ms,timers.get()/(count*rounds),drain,v.stats().recorded(),v.stats().recordedBytes());
                }
                for(var c:list.values()){
                    service.start(c.id(),true,password);
                    check(service.listener(c.id()).state()==State.RUNNING,"restart mix "+c.transport());
                }
                var mix=new ArrayList<Future<?>>();
                var begin=new CyclicBarrier(13);
                var finished=new CyclicBarrier(13);
                var releaseAll=new CountDownLatch(1);
                for(var c:list.values())for(int i=0;i<2;i++)mix.add(pool.submit(()->{
                    try(var client=new LocalTestClient(service,c.id(),password)){
                        begin.await(30,TimeUnit.SECONDS);
                        for(int j=0;j<20;j++){
                            var res=client.send(block,true,"POST","/bench");
                            check(Arrays.equals(block,res.body()),"mixed response");
                            peak();
                        }
                        finished.await(30,TimeUnit.SECONDS);
                        check(releaseAll.await(30,TimeUnit.SECONDS),"release");
                    }
                    return null;
                }));
                begin.await(35,TimeUnit.SECONDS);
                long before=System.nanoTime();
                finished.await(35,TimeUnit.SECONDS);
                long live=service.peers().stream().filter(Peer::active).count();
                releaseAll.countDown();
                check(live==12,"mixed peers");
                double elapsed=(System.nanoTime()-before)/1e6;
                for(var task:mix)task.get(10,TimeUnit.SECONDS);
                long close=System.nanoTime();
                service.stopAll();
                double drainAll=(System.nanoTime()-close)/1e6;
                for(var c:list.values())verify(store,project,service.listener(c.id()),40*block.length);
                System.out.printf(Locale.ROOT,"PASS mixed 6 listeners x 2 live peers x 20 exchanges ms=%.2f stop_ms=%.2f%n",elapsed,drainAll);
                for(int i=0;i<10;i++){
                    service.start(tcp.id(),false,password);
                    check(service.listener(tcp.id()).state()==State.RUNNING,"restart");
                    service.stop(tcp.id());
                }
                System.out.printf("PASS 10 restarts peak_heap=%d max_peers=%d%n",peak.get(),maxPeers);
                service.start(tcp.id(),true,password);
                try(var client=new LocalTestClient(service,tcp.id(),password)){
                    check(client.send(block,true,"POST","/").replied(),"stop active");
                    service.stopAll();
                    check(!service.active() && service.listener(tcp.id()).stats().pending()==0,"stop+drain");
                }
                check(store.integrity(project),"database integrity");
                System.out.println("PASS stop with active connection and SQLite integrity");
            }
        }finally{Files.deleteIfExists(key);Arrays.fill(password,'\0');}
    }
}
