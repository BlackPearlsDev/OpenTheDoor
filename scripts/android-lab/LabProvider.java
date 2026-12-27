package openthedoor.android;

import java.io.*;
import java.util.*;
import java.net.*;
import openthedoor.discovery.Wire;
import openthedoor.discovery.decode.ExampleFrames;
import openthedoor.discovery.pcap.PcapWriter;

/** Test-only PCAPdroid control double. No commands are sent to any device. */
public final class LabProvider extends AndroidDevices implements AndroidLive.Link, AutoCloseable {
    private static final String PKG="org.openthedoor.lab.game";
    private static final App APP=new App(Presence.INSTALLED,"1.0",1,10606,false);
    private static final App PROVIDER_APP=new App(Presence.INSTALLED,"2.0.5",98,10607,false);
    private static final App MISSING=new App(Presence.ABSENT,"",-1,-1,false);
    private static final Device DEVICE=new Device("lab-01","Nox · SIMULATION","device","7.1.2",25,APP,PROVIDER_APP);
    private int port,local;
    private volatile Socket sender;
    public volatile boolean absent=true, multiple, deny, mismatch, offline, disconnected;
    public volatile int stops,removed;
    public volatile boolean started;

    public AndroidLive create(AndroidDevices devices, Device selected, AndroidPlan.Game game){
        return new AndroidLive(this,selected,game,this,4500);
    }
    @Override public Inventory inventory(String pkg){
        if(!PKG.equals(pkg))throw new AssertionError("Package");
        var selected=absent?new Device(DEVICE.serial(),DEVICE.label(),DEVICE.state(),DEVICE.android(),25,APP,MISSING):DEVICE;
        if(mismatch)selected=new Device(DEVICE.serial(),DEVICE.label(),DEVICE.state(),DEVICE.android(),25,
                new App(Presence.INSTALLED,"1.1",2,10606,false),PROVIDER_APP);
        if(offline)selected=new Device(DEVICE.serial(),DEVICE.label(),"unauthorized","",-1,MISSING,MISSING);
        if(disconnected)return new Inventory(true,false,false,false,true,List.of());
        return new Inventory(true,true,false,false,true,multiple?List.of(selected,new Device("lab-02","Nox · SIMULATION","device","9",28,MISSING,MISSING)):List.of(selected));
    }
    @Override public Device inspect(String serial,String pkg){return inventory(pkg).devices().getFirst();}
    @Override public String shell(String serial,String cmd)throws IOException{
        if(!serial.equals(DEVICE.serial()))throw new IOException("Unexpected serial");
        if(cmd.startsWith("dumpsys activity services "))return "ACTIVITY MANAGER SERVICES\n"+
                (started?"ServiceRecord{abc12 u0 com.emanuelef.remote_capture/.CaptureService}":"(nothing)");
        if(cmd.startsWith("toybox nc ")){
            try(var client=new Socket("127.0.0.1",local)){
                return new String(client.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.US_ASCII);
            }
        }
        if(cmd.endsWith("action stop")){
            stops++;started=false;close();
        }else if(cmd.equals(AndroidLive.command(PKG,port))){
            if(deny)return "Starting: Intent";
            sender=new Socket("127.0.0.1",local);
            started=true;
        }else throw new IOException("Unexpected intent");
        return "Starting: Intent";
    }
    @Override public Closeable reverse(String serial,int remote,int server){
        port=remote;local=server;
        return ()->removed++;
    }
    public void send()throws IOException{
        if(!started)throw new IOException("No request");
        var out=new ByteArrayOutputStream();
        try(var writer=new PcapWriter(out,false)){
            var link=new Wire.Link(0,0,101,65535,6,0,"","");
            writer.link(link);
            long now=System.currentTimeMillis()*1000;
            for(var frame:ExampleFrames.ethernet()){
                var ip=Arrays.copyOfRange(frame,14,frame.length);
                writer.packet(new Wire.Packet(link,now++,ip.length,-1,ip));
            }
        }
        sender.getOutputStream().write(out.toByteArray());
    }
    @Override public void close()throws IOException{ if(sender!=null)sender.close(); }
}
