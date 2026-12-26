package openthedoor.network;

import java.net.*;
import java.util.*;
import java.io.*;
import java.nio.file.*;
import openthedoor.diagnostic.LocalChecks;
import static java.nio.charset.StandardCharsets.US_ASCII;

/** Explicit checks only. Results describe a point in time and never infer firewall settings. */
final class NetworkDiagnostics {
    private NetworkDiagnostics(){}
    private static Check check(String key,String status,String detail){return new Check(key,status,detail);}
    static List<Check> run(NetworkService service,ListenerView v,char[] password){
        var rows=new ArrayList<Check>();
        var c=v.config();
        boolean running=v.state()==State.RUNNING,valid=false;
        rows.add(check("CONFIG","PASS",c.port()==0?"AUTO_PORT":"VALID"));
        try{
            var address=InetAddress.getByName(c.host());
            valid=NetworkService.available(address);
            rows.add(check("INTERFACE",!valid?"FAIL":address.isLoopbackAddress()?"PASS":"WARNING",
                    !valid?"INTERFACE":address.isLoopbackAddress()?"LOOPBACK":"EXPOSED"));
        }catch(IOException e){rows.add(check("INTERFACE","FAIL","INTERFACE"));}
        if(running)rows.add(check("LISTENER","PASS","RUNNING"));
        else if(valid){
            try{
                var address=new InetSocketAddress(InetAddress.getByName(c.host()),c.port());
                if(!address.getAddress().isLoopbackAddress())rows.add(check("LISTENER","NOT_TESTED","STOPPED"));
                else {
                    if(c.transport()==Transport.UDP){try(var probe=new DatagramSocket(null)){probe.setReuseAddress(false);probe.bind(address);}}
                    else try(var probe=new ServerSocket()){probe.setReuseAddress(false);probe.bind(address);}
                    rows.add(check("LISTENER","WARNING","AVAILABLE"));
                }
            }catch(BindException e){rows.add(check("LISTENER","FAIL","PORT_IN_USE"));}
            catch(IOException e){rows.add(check("LISTENER","FAIL","BIND"));}
        }else rows.add(check("LISTENER","NOT_TESTED","STOPPED"));
        var stats=v.stats();
        boolean lost=stats.incomplete()+stats.rejected()>0;
        boolean failed=stats.storageFailure()
                || v.error().equals("STORAGE") || !Files.isWritable(service.project().database());
        rows.add(check("STORAGE",failed?"FAIL":lost||stats.saturated()?"WARNING":"PASS",
                failed?"STORAGE":lost?"LOSSES":stats.saturated()?"OVERLOAD":"READY"));
        boolean certificate=true;
        if(c.transport().secure()){
            try{
                var info=Certificates.inspect(Path.of(c.certificate()),password);
                certificate=info.state().equals("VALID");
                rows.add(check("CERTIFICATE",certificate?"PASS":"FAIL",certificate?"CERT_OK":info.state()));
            }catch(Exception e){certificate=false;rows.add(check("CERTIFICATE","FAIL","CERTIFICATE"));}
        }
        boolean connected=false;
        int status=0;
        String reason="STOPPED";
        if(running && certificate){
            try(var client=new LocalTestClient(service,c.id(),password)){
                boolean echo=c.echo() && !c.transport().http();
                byte[] sample="OTD".getBytes(US_ASCII);
                if(c.maxBytes()<sample.length)sample=new byte[]{65};
                var result=client.send(c.transport().http()?new byte[0]:sample,false,"GET","/");
                status=result.status();
                connected=!echo||Arrays.equals(result.body(),sample);
                reason=!connected?"RESPONSE":result.replied()?"REPLIED":"SENT";
            }catch(Exception e){reason=c.transport().secure()?"TLS_HANDSHAKE":c.transport().websocket()?"WS_HANDSHAKE":"CONNECTION";}
        }else if(!certificate)reason="CERTIFICATE";
        String result=!running||!certificate?"NOT_TESTED":!connected?"FAIL":"PASS";
        rows.add(check("CONNECTION",reason.equals("SENT")?"WARNING":result,reason));
        if(c.transport().http())rows.add(check("HTTP",status>=400?"WARNING":result,status==0?reason:"HTTP "+status));
        if(c.transport().websocket())rows.add(check("WEBSOCKET",result,connected?"UPGRADE":reason));
        if(c.transport().secure())rows.add(check("TLS",connected?"PASS":"NOT_TESTED",connected?"TLS_OK":reason));
        boolean adb=LocalChecks.environment().adb();
        rows.add(check("ADB",adb?"PASS":"NOT_TESTED",adb?"ADB_FOUND":"NO_ADB"));
        rows.add(adb?emulator():check("EMULATOR","NOT_TESTED","EMULATOR"));
        return List.copyOf(rows);
    }
    /** Query an already running local ADB daemon. No executable, device command or forwarding. */
    private static Check emulator(){
        try(var socket=new Socket(Proxy.NO_PROXY)){
            socket.connect(new InetSocketAddress("127.0.0.1",5037),400);
            socket.setSoTimeout(700);
            socket.getOutputStream().write("000chost:devices".getBytes(US_ASCII));
            var in=socket.getInputStream();
            if("OKAY".equals(new String(in.readNBytes(4),US_ASCII))){
                int length=Integer.parseInt(new String(in.readNBytes(4),US_ASCII),16);
                if(length>0 && length<=16384){
                    byte[] data=in.readNBytes(length);
                    if(data.length==length && new String(data,US_ASCII).lines().anyMatch(s->s.matches("emulator-[0-9]+\\tdevice")))
                        return check("EMULATOR","PASS","DEVICE");
                }
            }
        }catch(IOException|NumberFormatException ignored){}
        return check("EMULATOR","NOT_TESTED","EMULATOR");
    }
}
