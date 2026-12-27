package openthedoor.android;

import java.net.*;
import java.util.Arrays;
import java.io.*;
import openthedoor.discovery.nativecap.NoxWindows;
import openthedoor.discovery.decode.ExampleFrames;
import openthedoor.discovery.pcap.PcapWriter;
import java.util.concurrent.*;
import java.nio.file.*;
import openthedoor.storage.*;
import openthedoor.discovery.*;
import openthedoor.discovery.nativecap.Npcap;
import static java.nio.charset.StandardCharsets.US_ASCII;

/**
 * Opt-in Android-to-Windows integration. No app, installation or VPN involved.
 * A fresh, owned Windows port stays bound throughout each native loopback capture.
 */
public final class NoxLoopback {
    private static void check(boolean ok,String message){ if(!ok)throw new AssertionError(message); }

    // A dedicated lab-only ADB channel to a fixed netcat client. No APK, shell command input or device files.
    private static void request(Socket socket,String request)throws IOException{
        var bytes=request.getBytes(US_ASCII);
        socket.getOutputStream().write(("%04x".formatted(bytes.length)).getBytes(US_ASCII));
        socket.getOutputStream().write(bytes);
        check("OKAY".equals(new String(socket.getInputStream().readNBytes(4),US_ASCII)),"ADB refused lab channel");
    }

    private static void transport(AdbClient adb,AndroidDevices.Device device,ProjectStore store)throws Exception{
        var project=store.create("Synthetic frames via Nox","");
        var inspector=new InspectionService(store,project);
        var out=new ByteArrayOutputStream();
        var frames=ExampleFrames.ethernet();
        try(var writer=new PcapWriter(out,false)){
            var link=new Wire.Link(0,0,101,65535,6,0,"","");
            writer.link(link);
            long now=System.currentTimeMillis()*1000;
            for(var frame:frames){
                byte[] ip=Arrays.copyOfRange(frame,14,frame.length);
                writer.packet(new Wire.Packet(link,now++,ip.length,-1,ip));
            }
        }
        try(var service=new CaptureService(store,project)){
            for(boolean raw:new boolean[]{true,false}){
                int remote=ThreadLocalRandom.current().nextInt(32000,62000);
                try(var server=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"));
                    var mapping=adb.reverse(device.serial(),remote,server.getLocalPort());
                    var command=new Socket(Proxy.NO_PROXY)){
                    server.setSoTimeout(3500);
                    command.connect(new InetSocketAddress("127.0.0.1",5037),1000);
                    command.setSoTimeout(3500);
                    request(command,"host:transport:"+device.serial());
                    request(command,"exec:toybox nc -w 2 127.0.0.1 "+remote);
                    try(var peer=server.accept()){
                        check(NoxWindows.adbPeer(peer),"Not from local ADB");
                        var job=service.android(device.pseudonym(),"org.openthedoor.lab.synthetic",
                                new Discovery.Options(raw,false,65535,12,1048576,65536),peer::getInputStream);
                        try{
                            command.getOutputStream().write(out.toByteArray());
                            for(int i=0;i<100 && job.progress().active() && job.progress().stored()<frames.length;i++)Thread.sleep(50);
                            check(job.progress().active() && job.progress().stored()==frames.length,
                                    "Android stream "+job.progress());
                            var src=new InspectionService.Source(true,job.progress().id());
                            var first=inspector.entry(src,1);
                            check(first.available()==raw,"Recording consent");
                            if(raw)check(Arrays.equals(inspector.frameBytes(first).content(),
                                    Arrays.copyOfRange(frames[0],14,frames[0].length)),"Raw frame");
                        }finally{job.stop();}
                        var result=job.await();
                        check(result.state().equals("COMPLETE"),result.state());
                        System.out.println("PASS Nox ADB synthetic PCAP frames="+result.stored()+" raw="+raw+
                                " bytes="+result.bytes()+" lost="+result.dropped()+" appCapture=false");
                    }
                }
            }
        }
    }

    public static void main(String[] args) throws Exception {
        if(args.length!=2 || !args[0].equals("--nox-lab"))throw new IllegalArgumentException("--nox-lab NEW_DIRECTORY");
        Path root=Files.createDirectory(Path.of(args[1]));
        var api=new AndroidDevices();
        var list=api.inventory("org.openthedoor.lab.game").devices().stream()
                .filter(d->d.online() && d.label().equals("NoxPlayer")).toList();
        check(list.size()==1,"Need exactly one local Nox instance");
        var d=list.getFirst();
        var adb=new AdbClient();
        String route=adb.shell(d.serial(),"ip route list table wlan0");
        check(route.lines().anyMatch(l->l.startsWith("default via 172.16.75.2 dev wlan0")),"Unverified NAT route");
        System.out.println(d.label()+" Android "+d.android()+" labGame="+d.game().presence()+" PCAPdroid="+d.provider().presence());
        var nic=Npcap.devices().stream().filter(n->n.loopback() && n.available()).findFirst().orElseThrow();
        try(var store=new ProjectStore(root.resolve("workspace"))){
            var project=store.create("Nox transport lab","");
            try(var service=new CaptureService(store,project)){
                var inspector=new InspectionService(store,project);
                for(int trial=1;trial<=2;trial++){
                    AndroidLive.testConnection(d);
                    System.out.println("PASS "+trial+" ADB reverse nonce");
                    try(var listener=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){
                        int port=listener.getLocalPort();
                        listener.setSoTimeout(4500);
                        var job=service.live(nic.id(),"tcp and host 127.0.0.1 and port "+port,
                                new Discovery.Options(true,false,65535,15,1048576,65536));
                        String marker="OTD_NOX_LAB_"+trial;
                        try{
                            for(int i=0;i<80 && job.progress().active()
                                    && !ObservationStatus.capture(service,job).state().equals("RUNNING");i++)Thread.sleep(50);
                            check(job.progress().active(),"Npcap unavailable");
                            var client=new FutureTask<>(()->adb.shell(d.serial(),"toybox nc -w 2 172.16.75.2 "+port));
                            Thread.startVirtualThread(client);
                            try(var peer=listener.accept()){
                                check(peer.getInetAddress().isLoopbackAddress(),"Peer outside this machine");
                                peer.getOutputStream().write(("\n\n"+marker+"\n").getBytes(US_ASCII));
                                peer.shutdownOutput();
                                peer.setSoTimeout(2500);
                                check(peer.getInputStream().read()==-1,"Unexpected peer data");
                            }
                            var reply=client.get(5,TimeUnit.SECONDS);
                            check(reply.equals(marker),"Incorrect Nox response "+reply.replaceAll("[^A-Z0-9_ ]","?").substring(0,Math.min(40,reply.length())));
                            for(int i=0;i<70 && job.progress().stored()==0;i++)Thread.sleep(50);
                            check(job.progress().active() && job.progress().stored()>0,"No live data");
                            Thread.sleep(700);
                        }finally{job.stop();}
                        var result=job.await();
                        check(result.state().equals("COMPLETE"),result.state()+" "+result.issue());
                        var source=new InspectionService.Source(true,result.id());
                        boolean found=false;
                        for(var e:inspector.page(source,0,0,100))
                            if(new String(inspector.frameBytes(e).content(),US_ASCII).contains(marker))found=true;
                        check(found,"Lab marker not found");
                        System.out.println("PASS "+trial+" source="+result.source()+" frames="+result.stored()+
                                " bytes="+result.bytes()+" dropped="+result.dropped()+" marker="+marker+" exclusiveApp=false");
                    }
                }
            }
        }
        try(var store=new ProjectStore(root.resolve("workspace"))){
            var db=new DiscoveryStore(store,store.list().getFirst());
            check(db.history().size()==2,"Missing observation");
            System.out.println("PASS reopened two Windows observations");
            transport(adb,d,store);
        }
    }
}
