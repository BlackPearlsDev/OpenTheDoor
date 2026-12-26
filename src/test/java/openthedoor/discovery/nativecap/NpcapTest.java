package openthedoor.discovery.nativecap;

import com.sun.jna.*;
import com.sun.jna.ptr.PointerByReference;
import java.io.*;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.*;
import openthedoor.discovery.Wire;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Synthetic ABI stand-ins only. Hardware tests require the explicit NpcapLoopbackIT invocation. */
class NpcapTest {
    @Test void onlyNumericConjunctiveTargets(){
        assertEquals("udp and port 23456",Npcap.validate(" UDP  port 23456 "));
        assertEquals("tcp and dst host 127.0.0.1 and src port 1024",
                Npcap.validate("tcp dst host 127.0.0.1 and src port 1024"));
        assertTrue(Npcap.validate("host ::1").startsWith("host 0:"));
        assertEquals("host 192.0.2.1",Npcap.validate("host 192.0.2.1"));
        for(String invalid:List.of("", " ", "tcp", "udp and", "port 42", "tcp port 0", "tcp port 65536",
                "tcp and port 080", "tcp port 42 and", "tcp port 42 and port 43", "tcp port 80 or udp",
                "host 127.0.0.1 and host 127.0.0.1", "host 127.0.0.1 and dst host 127.0.0.1",
                "host abc.example", "host 012.1.1.1", "host 0.0.0.0", "host ::", "host ff02::1",
                "host :::", "host 999.0.0.1", "host ::ffff:c000:201", "udp src", "udp src host",
                "tcp port 22\nip", "tcp port 80 "+" ".repeat(250)))
            assertThrows(IllegalArgumentException.class,()->Npcap.validate(invalid),invalid);
    }

    @Test void refuseUntrustedDevicesAndInvalidCaptureInputs(){
        assertEquals("INTERFACE",assertThrows(IOException.class,()->Npcap.capture("rpcap://invalid/",
                "tcp port 1",65535,p->fail(),()->false)).getMessage());
        assertEquals("FILTER",assertThrows(IOException.class,()->Npcap.capture("anything",
                "tcp",65535,p->fail(),()->false)).getMessage());
        assertEquals("SNAPLEN",assertThrows(IOException.class,()->Npcap.capture("anything",
                "tcp port 1",Integer.MAX_VALUE,p->fail(),()->false)).getMessage());
    }

    @Test void absenceAndIncompatibleDllHaveDistinctStatuses(){
        assertEquals("ABSENT",Npcap.inspect(()->{throw new NoSuchFileException("");}).status());
        assertEquals("PERMISSION",Npcap.inspect(()->{throw new AccessDeniedException("");}).status());
        assertEquals("LOAD_ERROR",Npcap.inspect(()->{throw new UnsatisfiedLinkError("test");}).status());
        var fake=new Stub();
        fake.version="WinPcap 4";
        assertEquals("INCOMPATIBLE",Npcap.inspect(fake::api).status());
        fake.version="Npcap version 1.79, based on libpcap version 1.10.4";
        var check=Npcap.inspect(fake::api);
        assertEquals("READY",check.status());
        assertEquals("1.79",check.version());
    }

    @Test void filterFailureAndActivationDenialAlwaysReleaseTheHandle(){
        for(String step:List.of("pcap_activate","pcap_compile","pcap_setfilter","pcap_setnonblock","pcap_next_ex")){
            var fake=new Stub();
            fake.fails=step;
            final String expected=switch(step){
                case "pcap_activate" -> "PERMISSION";
                case "pcap_setnonblock" -> "NONBLOCK";
                case "pcap_next_ex" -> "READ";
                default -> "FILTER";
            };
            assertEquals(expected,assertThrows(IOException.class,()->fake.run(p->fail())).getMessage());
            assertEquals("pcap_close",fake.calls.getLast());
            assertEquals(1,Collections.frequency(fake.calls,"pcap_close"));
            assertEquals(fake.calls.contains("pcap_setfilter"),fake.calls.contains("pcap_freecode"));
            if(!step.equals("pcap_next_ex"))assertFalse(fake.calls.contains("pcap_next_ex"));
        }
    }

    @Test void badLengthAndFilterMismatchNeverPassToSink()throws Exception{
        var fake=new Stub();
        try(var header=new Memory(16);var frame=new Memory(16)){
            fake.header=header;fake.frame=frame;
            header.clear();frame.clear();
            header.setInt(8,65536);header.setInt(12,65536);
            assertEquals("HEADER",assertThrows(IOException.class,()->fake.run(p->fail())).getMessage());
            assertFalse(fake.calls.contains("pcap_offline_filter"));
            header.setInt(8,16);fake.calls.clear();
            var warnings=new ArrayList<String>();
            fake.fails="pcap_stats";
            fake.run(new Wire.Sink(){
                public void packet(Wire.Packet p){fail("Out of scope");}
                public void warning(String code){warnings.add(code);}
                public void stats(Wire.Stats data){fail("Unknown statistics were reported");}
            });
            assertEquals(List.of("FILTER_MISMATCH","STATS_UNAVAILABLE"),warnings);
            assertEquals("pcap_close",fake.calls.getLast());
        }
    }

    @Test void truncationIsExplicitAndStatsAreUnsigned()throws Exception{
        var fake=new Stub();
        try(var header=new Memory(16);var frame=new Memory(16)){
            fake.header=header;fake.frame=frame;fake.pass=true;
            header.clear();frame.clear();
            header.setInt(0,123);header.setInt(4,456);
            header.setInt(8,16);header.setInt(12,512);
            frame.setByte(1,(byte)42);
            var events=new ArrayList<Wire.Packet>();
            var stats=new ArrayList<Wire.Stats>();
            fake.run(new Wire.Sink(){
                public void packet(Wire.Packet p){events.add(p);}
                public void stats(Wire.Stats data){stats.add(data);}
            });
            frame.clear();
            assertEquals(1,events.size());
            var event=events.getFirst();
            assertEquals(123000456L,event.ticks());
            assertEquals(512,event.original());
            assertEquals(16,event.bytes().length);
            assertEquals(42,event.bytes()[1]);
            assertEquals(4294967295L,stats.getLast().received());
            assertEquals(4L,stats.getLast().dropped());
            assertTrue(fake.calls.indexOf("pcap_setfilter")<fake.calls.indexOf("pcap_next_ex"));
        }
    }

    @Test void ambiguousAndObsoleteSocketOwnershipStaysUnknown(){
        byte[] a={127,0,0,1},b={127,0,0,2};
        try(var table=new Memory(52)){
            table.clear();
            table.setInt(0,1);
            table.setInt(4,5);
            table.write(8,a,0,4);table.setByte(12,(byte)1);
            table.write(16,b,0,4);table.setByte(20,(byte)2);
            table.setInt(24,7);
            assertEquals(7,WindowsAttribution.match(table,a,256,b,512,true));
            assertEquals(7,WindowsAttribution.match(table,b,512,a,256,true));
            assertEquals(0,WindowsAttribution.match(table,b,512,a,255,true));
            table.setInt(4,11);
            assertEquals(0,WindowsAttribution.match(table,a,256,b,512,true));
            table.setInt(4,5);
            table.setInt(0,2);table.write(28,table.getByteArray(4,24),0,24);
            table.setInt(48,8);
            assertEquals(0,WindowsAttribution.match(table,a,256,b,512,true));
            table.setInt(0,1000000000);
            assertEquals(0,WindowsAttribution.match(table,a,256,b,512,true));
            table.clear();table.setInt(0,1);table.setByte(8,(byte)1);table.setInt(12,7);
            assertEquals(0,WindowsAttribution.match(table,a,256,b,512,false));
            table.write(4,a,0,4);
            assertEquals(7,WindowsAttribution.match(table,a,256,b,512,false));
        }
        assertTrue(new WindowsAttribution().lookup("TCP","127.0.0.1",256,"127.0.0.2",512,0).isEmpty());
    }

    private static final class Stub {
        final List<String> calls=new ArrayList<>();
        String version,fails;
        Pointer header,frame;
        boolean pass;

        Npcap.Api api(){
            return (Npcap.Api)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{Npcap.Api.class},
                    (proxy,method,args)->{
                        String op=method.getName();
                        calls.add(op);
                        if(op.equals(fails))return op.equals("pcap_activate")?-8:-1;
                        switch(op){
                            case "pcap_lib_version":return version;
                            case "pcap_create":return Pointer.createConstant(1);
                            case "pcap_set_promisc":assertEquals(0,args[1]);break;
                            case "pcap_next_ex":
                                ((PointerByReference)args[1]).setValue(header);
                                ((PointerByReference)args[2]).setValue(frame);
                                return 1;
                            case "pcap_offline_filter":return pass?1:0;
                            case "pcap_stats":
                                ((Pointer)args[1]).setInt(0,-1);
                                ((Pointer)args[1]).setInt(4,4);
                                break;
                        }
                        return method.getReturnType()==int.class?0:null;
                    });
        }
        void run(Wire.Sink sink)throws IOException {
            var device=new Npcap.Device("test","test","","LOOPBACK",List.of(),true,false,"UP",true);
            Npcap.acquire(api(),device,"tcp and port 1",128,sink,()->calls.contains("pcap_next_ex"));
        }
    }
}
