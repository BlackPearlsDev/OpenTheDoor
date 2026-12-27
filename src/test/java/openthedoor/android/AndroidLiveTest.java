package openthedoor.android;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import openthedoor.android.AndroidDevices.*;
import openthedoor.android.AndroidPlan.*;
import openthedoor.inspection.InvestigationPlanner;
import openthedoor.inspection.ObservationPlan;
import openthedoor.discovery.nativecap.Npcap;
import openthedoor.scan.Analysis;
import static java.nio.charset.StandardCharsets.US_ASCII;

/** No installed tools, real ADB service, app or network adapter involved. */
@Timeout(12)
class AndroidLiveTest {
    private static final String PKG="com.example.selected";
    private static final Game GAME=new Game(PKG,"4",4,"","01".repeat(32),true);
    private static final App APP=new App(Presence.INSTALLED,"4",4,10342,false);
    private static final App PCAP=new App(Presence.INSTALLED,"2.0.5",98,10512,false);
    private static final App ABSENT=new App(Presence.ABSENT,"",-1,-1,false);
    private static final Device PHONE=device(APP,PCAP);
    private static Device device(App game,App provider){
        return new Device("emulator-5554","Android Emulator","device","7.1",25,game,provider);
    }
    private static final Inventory NONE=new Inventory(true,false,true,false,false,List.of());

    @Test void deviceAndFilterMustActuallyBeUsable(){
        assertEquals(Step.START_NOX, AndroidPlan.step(GAME,NONE,null));
        assertEquals(Step.CHECK, AndroidPlan.step(GAME,new Inventory(true,true,false,false,true,List.of(PHONE,PHONE)),null));
        assertEquals(Step.OFFLINE, AndroidPlan.step(GAME,NONE,new Device("id","a","unauthorized","",-1,APP,PCAP)));
        assertEquals(Step.ABSENT, AndroidPlan.step(GAME,NONE,device(ABSENT,ABSENT)));
        assertEquals(Step.SETUP, AndroidPlan.step(GAME,NONE,device(APP,ABSENT)));
        assertEquals(Step.SHARED, AndroidPlan.step(GAME,NONE,device(new App(Presence.INSTALLED,"4",4,10342,true),PCAP)));
        assertEquals(Step.READY, AndroidPlan.step(GAME,NONE,PHONE));
        assertEquals(Step.SHARED, AndroidPlan.step(GAME,NONE,device(PCAP,PCAP)));
        assertEquals(Step.UPDATE, AndroidPlan.step(GAME,NONE,device(APP,new App(Presence.INSTALLED,"1.7",70,10342,false))));
        assertTrue(GAME.different(new App(Presence.INSTALLED,"4",3,10342,false)));
        assertFalse(GAME.different(APP));
    }

    private static Analysis identity(String... names) {
        return new Analysis(GAME.sha256(),"APK",1,100,2,false,List.of(),
                Arrays.stream(names).map(n->new Analysis.Fact("METADATA","android.package",n,"AndroidManifest.xml",
                        0,1,"STRUCTURED","","CONFIRMED")).toList(),List.of());
    }

    @Test void ambiguousOrUntrustedIdentityCannotWidenTheScope(){
        assertEquals(PKG, AndroidPlan.game(identity(PKG,PKG)).packageName());
        for(var bad:List.of(identity(),identity(PKG,"com.example.other"),identity("com.bad,org.other"),
                identity("com.evil -e action stop"),identity(AndroidPlan.PROVIDER))){
            assertFalse(AndroidPlan.game(bad).installable());
            assertEquals(Step.UNKNOWN_GAME,AndroidPlan.step(AndroidPlan.game(bad),NONE,PHONE));
        }
        assertThrows(IllegalArgumentException.class,()->AndroidLive.command(PKG+",org.other",33446));
        assertThrows(IllegalArgumentException.class,()->AndroidLive.command("",33446));
    }

    @Test void windowsAlternativeRequiresAnExactNumericAddressAndExplicitPort(){
        var nic=new Npcap.Device("d","name","","",List.of(),false,false,"UP",true);
        var inventory=new InvestigationPlanner.Inventory("READY",List.of(nic),false,null);
        for(String host:List.of("api.invalid","198.51.100.40","127.0.0.1")){
            var candidate=new ObservationPlan.Candidate(host,3521,"TCP","TCP","API",true,host.startsWith("127."),false,false);
            var plan=new InvestigationPlanner.Plan(InvestigationPlanner.Method.ANDROID,InvestigationPlanner.Reason.ANDROID,
                    candidate,List.of(candidate),inventory,0,false,"MEDIUM","");
            assertEquals(host.startsWith("198.")?candidate:null,AndroidPlan.windowsTarget(plan));
        }
    }

    private static final class TestLink extends AndroidDevices implements AndroidLive.Link,AutoCloseable {
        String active="";
        Device now=PHONE;
        Socket sender;
        int local,remote,stops;
        boolean rejectStream;
        @Override public boolean accepts(Socket peer){return !rejectStream || !started;}
        boolean accepted=true,started,closed,wrongChallenge;
        String start="";
        @Override public Device inspect(String serial,String pkg){
            assertEquals(PHONE.serial(),serial);
            assertEquals(PKG,pkg);
            return now;
        }
        @Override public Closeable reverse(String serial,int devicePort,int serverPort){
            assertEquals(PHONE.serial(),serial);
            remote=devicePort;local=serverPort;
            return ()->closed=true;
        }
        @Override public String shell(String serial,String command)throws IOException{
            assertEquals(PHONE.serial(),serial);
            if(command.startsWith("dumpsys activity services "))return "ACTIVITY MANAGER SERVICES\n"+
                    (active.isEmpty()?" (nothing)":"  * ServiceRecord{"+active+" u0 com.emanuelef.remote_capture/.CaptureService}");
            if(command.startsWith("toybox nc ")){
                assertTrue(command.endsWith(" 127.0.0.1 "+remote));
                try(var nc=new Socket("127.0.0.1",local)){
                    String value=new String(nc.getInputStream().readAllBytes(),US_ASCII);
                    return wrongChallenge?"mismatch":value;
                }
            }
            if(command.endsWith("action stop")){
                stops++;active="";return "Starting: Intent";
            }
            assertTrue(command.contains(" -e action start "));
            started=true;start=command;
            if(accepted){
                active="ff99";
                sender=new Socket("127.0.0.1",local);
            }
            return "Starting: Intent";
        }
        AndroidLive session(){return new AndroidLive(this,PHONE,GAME,this,350);}
        public void close()throws IOException{if(sender!=null)sender.close();}
    }

    @Test void challengeThenSingleAppThenOwnedStopEvenWithoutAnInitialHeader()throws Exception{
        try(var link=new TestLink()){
            var session=link.session();
            try(var in=session.call()){
                assertEquals(AndroidLive.Phase.CONNECTED,session.phase());
                assertEquals("GAME", session.resolver().resolve(APP.uid(), "").group());
                for(String part:List.of("app_filter "+PKG+" ","collector_port "+link.remote+" ","collector_host 127.0.0.1 ",
                        "tcp_exporter ","block_quic never","root_capture false","auto_block_private_dns false","ip_mode both",
                        "snaplen 32768 ","max_dump_size 67108864",
                        "socks5_enabled false","tls_decryption false","dump_extensions true","pcapng_format false","full_payload false"))
                    assertTrue(link.start.contains(part),part);
                assertFalse(link.start.contains("api_key"));
                assertEquals(link.start.indexOf(" -e app_filter "),link.start.lastIndexOf(" -e app_filter "));
                assertFalse(link.start.contains("max_pkts_per_flow"));
                link.sender.getOutputStream().write(13);
                assertEquals(13,in.read());
            }
            assertEquals(1,link.stops);
            assertTrue(link.closed);
            assertEquals(AndroidLive.Cleanup.NONE,session.cleanup());
        }
    }

    @Test void cancellationOfConsentAndAReplacedServiceNeverSendStopToAnotherCapture()throws Exception{
        try(var link=new TestLink()){
            link.accepted=false;
            var session=link.session();
            assertEquals("ANDROID_CONSENT",assertThrows(IOException.class,session::call).getMessage());
            assertEquals(0,link.stops);
            assertTrue(link.closed);
        }
        try(var link=new TestLink()){
            var session=link.session();
            try(var in=session.call()){link.active="aaaa";}
            assertEquals(0,link.stops);
            assertEquals(AndroidLive.Cleanup.CHECK_ANDROID,session.cleanup());
            assertTrue(link.closed);
        }
    }

    @Test void localImpersonatorCannotSupplyFramesOrTriggerAStop()throws Exception{
        try(var link=new TestLink()){
            link.rejectStream=true;
            var session=link.session();
            assertEquals("ANDROID_LINK",assertThrows(IOException.class,session::call).getMessage());
            assertEquals(0,link.stops);
            assertTrue(link.closed);
        }
    }

    @Test void refuseStaleSelectionBusyProviderOrBadProbeBeforeLaunchingAnything()throws Exception{
        try(var link=new TestLink()){
            link.now=device(new App(Presence.INSTALLED,"8",8,13370,false),PCAP);
            assertEquals("ANDROID_CHANGED",assertThrows(IOException.class,link.session()::call).getMessage());
            link.now=PHONE;link.active="ffff";
            assertEquals("ANDROID_BUSY",assertThrows(IOException.class,link.session()::call).getMessage());
            link.active="";link.wrongChallenge=true;
            assertEquals("ANDROID_LINK",assertThrows(IOException.class,link.session()::call).getMessage());
            assertFalse(link.started);
            assertTrue(link.closed);
        }
    }
}
