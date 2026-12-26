import java.net.*;
import java.nio.file.*;
import java.util.*;
import openthedoor.discovery.*;
import openthedoor.discovery.nativecap.Npcap;
import openthedoor.storage.*;
import openthedoor.network.*;

/** Opt-in test, requires a generated benchmark input. Only observe the two reserved test sockets. */
public class DiscoveryCoexist {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        check(args.length==2 && args[0].equals("--loopback"),"Usage: --loopback <DiscoveryBench directory>");
        var file=Path.of(args[1]).resolve("100000.pcap");
        check(Files.size(file)==7600024,"Use the generated 100k fixture");
        var device=Npcap.devices().stream().filter(d->d.loopback()&&d.available()&&
                d.id().equalsIgnoreCase("\\Device\\NPF_Loopback")).findFirst().orElseThrow();
        try(var store=new ProjectStore(Files.createTempDirectory("otd-mixed-lab-"))){
            var project=store.create("Discovery lab","");
            try(var service=new CaptureService(store,project);var server=new NetworkService(store,project);
                var socket=new DatagramSocket(new InetSocketAddress("127.0.0.1",0))){
                var cfg=ListenerConfig.local(Transport.UDP,0);
                server.save(cfg);server.start(cfg.id(),true,new char[0]);
                var listener=server.listener(cfg.id());
                check(listener.state()==State.RUNNING,"Listener");
                socket.connect(new InetSocketAddress("127.0.0.1",listener.port()));
                socket.setSoTimeout(3000);
                String filter="udp and src host 127.0.0.1 and dst host 127.0.0.1 and src port "+
                        socket.getLocalPort()+" and dst port "+listener.port();
                var live=service.live(device.id(),filter,Discovery.Options.defaults());
                long limit=System.nanoTime()+10_000_000_000L;
                while(service.data().history().stream().noneMatch(s->s.interfaces()>0)){
                    check(live.progress().active()&&System.nanoTime()<limit,"Native source unavailable");Thread.sleep(25);
                }
                var offline=service.file(file,false);
                var sessions=new Sessions(project);
                int reads=0,overlap=0;
                long maxPage=0;
                for(int i=0;i<200;i++){
                    var bytes=new byte[]{79,84,68,54,(byte)i};
                    socket.send(new DatagramPacket(bytes,bytes.length));
                    var reply=new DatagramPacket(new byte[5],5);
                    socket.receive(reply);
                    check(Arrays.equals(bytes,reply.getData()),"UDP echo");
                    if(i%5==4){
                        var t=System.nanoTime();
                        var page=sessions.events(listener.session(),0,50);
                        maxPage=Math.max(System.nanoTime()-t,maxPage);
                        if(offline.progress().active() && live.progress().active()){
                            overlap++;
                            if(!page.rows().isEmpty())reads++;
                        }
                    }
                    Thread.sleep(20);
                }
                for(int i=0;i<80&&live.progress().delivered()<200;i++)Thread.sleep(25);
                live.stop();
                var a=live.await();var b=offline.await();
                System.out.println("LIVE "+a+"\nIMPORT "+b);
                System.out.printf("simultaneousQueries=%d nonEmpty=%d maxReadMs=%.2f%n",overlap,reads,maxPage/1e6);
                check(reads>0 && a.stored()==200 && b.stored()==100000 && a.state().equals("COMPLETE") &&
                        b.state().equals("COMPLETE"),"Coexistence");
            }
            var totals=new Sessions(project).totals();
            System.out.println(totals);
            check(totals.sessions()==1 && totals.events()>=400 && totals.failed()==0 &&
                    store.integrity(project),"Listener data and integrity");
            System.out.println("PASS");
        }
    }
}
