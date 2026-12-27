package openthedoor.android;

import java.io.IOException;
import java.net.*;
import static java.nio.charset.StandardCharsets.US_ASCII;

/** Explicit controlled Nox NAT test. Fixed benign JSON to a local lab listener owned by the UI test. */
public final class NoxSender {
    public static void send(int port) throws IOException {
        var devices=new AndroidDevices().inventory("org.openthedoor.lab.game").devices().stream()
                .filter(d->d.online() && d.label().equals("NoxPlayer")).toList();
        if(devices.size()!=1 || port<1024 || port>65535)throw new IOException("Lab unavailable");
        var adb=new AdbClient();
        var serial=devices.getFirst().serial();
        String route=adb.shell(serial,"ip route list table wlan0");
        if(route.lines().noneMatch(l->l.startsWith("default via 172.16.75.2 dev wlan0")))
            throw new IOException("Unexpected lab route");
        // Send the fixed fixture as data on stdin. The device command has no embedded payload.
        try(var socket=new Socket(Proxy.NO_PROXY)){
            socket.connect(new InetSocketAddress("127.0.0.1",5037),1000);
            socket.setSoTimeout(4500);
            NoxLoopback.request(socket,"host:transport:"+serial);
            NoxLoopback.request(socket,"exec:toybox nc -w 2 172.16.75.2 "+port);
            socket.getOutputStream().write("{\"event\":\"NOX_LAB\",\"score\":42}\n".getBytes(US_ASCII));
            // Nox ADB closes the channel on EOF. Keep it open until nc has consumed its input.
            try { Thread.sleep(1100); }
            catch(InterruptedException stopped){Thread.currentThread().interrupt();throw new IOException(stopped);}
        }
    }
}
