import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.nio.file.*;
import javax.net.ssl.*;
import openthedoor.network.Certificates;
import openthedoor.discovery.*;
import openthedoor.discovery.nativecap.Npcap;
import openthedoor.storage.*;
import static java.nio.charset.StandardCharsets.US_ASCII;

/** Explicit two-peer TLS test. Private short-lived identity only. No global trust changes. */
public final class SimpleTls {
    private static void check(boolean ok) {if(!ok)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        if(args.length!=2 || !args[0].equals("--loopback"))throw new IllegalArgumentException("--loopback new-directory");
        var root=Files.createDirectory(Path.of(args[1]));
        var local=InetAddress.getByName("127.0.0.1");
        var key=root.resolve("temporary.p12");
        var password=UUID.randomUUID().toString().toCharArray();
        SSLContext server,client;
        try{
            Certificates.generate(key,"OpenTheDoor Lab",password);
            server=Certificates.server(key,password);
            client=Certificates.client(key,password);
        }finally{Arrays.fill(password,'\0');Files.deleteIfExists(key);}
        var marker="OTD_LAB_LOCAL_TLS_93".getBytes(US_ASCII);
        var nic=Npcap.devices().stream().filter(n->n.loopback() && n.available()).findFirst().orElseThrow();
        try(var db=new ProjectStore(root.resolve("workspace"));
            var listener=(SSLServerSocket)server.getServerSocketFactory().createServerSocket(0,1,local)){
            var project=db.create("Local TLS","");
            int port=listener.getLocalPort();
            listener.setSoTimeout(6000);
            try(var service=new CaptureService(db,project)){
                var job=service.live(nic.id(),"tcp and host 127.0.0.1 and port "+port,
                        new Discovery.Options(true,false,65535,15,1048576,65536));
                try{
                    for(int i=0;i<80 && job.progress().active()
                            && !ObservationStatus.capture(service,job).state().equals("RUNNING");i++)Thread.sleep(50);
                    check(job.progress().active());
                    var peer=new FutureTask<>(()->{
                        try(var socket=(SSLSocket)listener.accept()){
                            check(socket.getInetAddress().isLoopbackAddress());socket.setSoTimeout(5000);
                            check(Arrays.equals(marker,socket.getInputStream().readNBytes(marker.length)));
                            socket.getOutputStream().write(1);
                            return socket.getSession().getProtocol();
                        }
                    });
                    Thread.startVirtualThread(peer);
                    try(var socket=(SSLSocket)client.getSocketFactory().createSocket(local,port)){
                        socket.setSoTimeout(5000);
                        var cfg=socket.getSSLParameters();cfg.setEndpointIdentificationAlgorithm("HTTPS");socket.setSSLParameters(cfg);
                        socket.startHandshake();
                        socket.getOutputStream().write(marker);
                        check(socket.getInputStream().read()==1);
                    }
                    System.out.println("PASS "+peer.get(8,TimeUnit.SECONDS)+" local roundtrip");
                    Thread.sleep(950);
                } finally{job.stop();}
                var done=job.await();check(done.stored()>0);
                var view=new AutoMessages(db,project,new InspectionService.Source(true,done.id()));
                var rows=view.refresh(true);
                check(rows.stream().anyMatch(r->r.category().equals("ENCRYPTED")));
                check(rows.stream().noneMatch(r->r.content().contains(new String(marker,US_ASCII))));
                System.out.println("PASS encrypted frames="+done.stored()+" dropped="+done.dropped()+" opaque="+
                        rows.stream().filter(r->r.category().equals("ENCRYPTED")).count()+" clearMarker=false");
            }
        }
    }
}
