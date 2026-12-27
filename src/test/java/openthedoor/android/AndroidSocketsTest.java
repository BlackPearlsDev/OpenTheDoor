package openthedoor.android;

import java.io.IOException;
import java.nio.ByteBuffer;
import openthedoor.android.AndroidDevices.*;
import openthedoor.discovery.decode.ExampleFrames;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AndroidSocketsTest {
    private static final String SAMPLE="""
            1700000000
            table:tcp
             0: 01ADD70A:C739 2A6433C6:0050 01 00000000:00000000 00:00000000 00000000 10606 0 0
            status:0
            table:tcp6
            status:1
            table:udp
            status:1
            table:udp6
            status:1
            1700000000
            """;

    @Test void onlyExactRecentConnectedTupleInTheRightDirection()throws Exception{
        var sample=AndroidSockets.parse(SAMPLE,10606);
        var data=ExampleFrames.ethernet();
        ByteBuffer.wrap(data[5]).putInt(26,0x0ad7ad01);
        ByteBuffer.wrap(data[6]).putInt(30,0x0ad7ad01);
        long now=1700000000000L;
        assertTrue(AndroidSockets.matches(sample,data[5],"SOURCE",now));
        assertTrue(AndroidSockets.matches(sample,data[6],"DESTINATION",now));
        assertFalse(AndroidSockets.matches(sample,data[5],"DESTINATION",now));
        assertFalse(AndroidSockets.matches(sample,data[6],"UNKNOWN",now));
        assertFalse(AndroidSockets.matches(sample,data[5],"SOURCE",now+2000));
        assertFalse(AndroidSockets.matches(new AndroidSockets.Sample(sample.second(),System.nanoTime()-2000000000L,
                sample.tuples()),data[5],"SOURCE",now));
        data[5][37]++;
        assertFalse(AndroidSockets.matches(sample,data[5],"SOURCE",now));
        assertThrows(IOException.class,()->AndroidSockets.parse(SAMPLE,10607));
        assertThrows(IOException.class,()->AndroidSockets.parse(SAMPLE.replace("status:0","status:2"),10606));
        assertTrue(AndroidSockets.parse(SAMPLE.replace(" 01 "," 0A "),10606).tuples().isEmpty());
        assertTrue(AndroidSockets.parse(SAMPLE.replace("01ADD70A","00000000"),10606).tuples().isEmpty());
    }

    @Test void labelNeedsMatchingInstallationAndUid(){
        String name="org.example.app";
        var installed=new App(Presence.INSTALLED,"1.0",42,10606,false);
        var device=new Device("lab","test","device","7.1.2",25,installed,new App(Presence.INSTALLED,"2.0.5",98,10607,false));
        var game=new AndroidPlan.Game(name,"1.0",42,"","",true,"Application de référence");
        var resolver=AndroidResolver.forDevice(device,game);
        assertEquals(game.label(),resolver.resolve(10606,"short").label());
        assertEquals("",resolver.resolve(-1,"short").label());
        var wrong=new AndroidPlan.Game(name,"1.0",41,"","",true,game.label());
        assertEquals(name,AndroidResolver.forDevice(device,wrong).resolve(10606,"").label());
        String info="ApplicationInfo:\n packageName="+name+"\n uid=10606 rest\n labelRes=0x0 nonLocalizedLabel=Lab App icon=0x0\n";
        assertEquals("Lab App",AndroidDevices.literalLabel(info,name,10606));
        assertEquals("",AndroidDevices.literalLabel(info,name,10607));
        assertEquals("",AndroidDevices.literalLabel(info+info,name,10606));
    }
}
