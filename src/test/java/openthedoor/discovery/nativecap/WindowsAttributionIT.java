package openthedoor.discovery.nativecap;

import java.net.*;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.junit.jupiter.api.Assertions.*;

/** Explicit native check. Uses only this JVM's own sockets on loopback. */
@EnabledIfSystemProperty(named="otd.npcap.loopback",matches="true")
class WindowsAttributionIT {
    @Test void sampleCurrentInstanceAndRefuseUnverifiedPaths()throws Exception{
        var current=ProcessHandle.current();
        var command=Path.of(current.info().command().orElseThrow());
        var expected=current.pid()+"@"+current.info().startInstant().orElseThrow().toEpochMilli();
        var local=InetAddress.getByName("127.0.0.1");
        var host=local.getHostAddress();
        var owners=new WindowsAttribution();
        try(var server=new ServerSocket(0,1,local);var client=new Socket(Proxy.NO_PROXY)){
            client.connect(new InetSocketAddress(local,server.getLocalPort()),5000);
            try(var accepted=server.accept()){
                int src=client.getLocalPort(),dst=accepted.getLocalPort();
                var match=owners.lookup("TCP",host,src,host,dst,System.currentTimeMillis()).orElseThrow();
                var reply=owners.lookup("TCP",host,dst,host,src,System.currentTimeMillis()).orElseThrow();
                assertEquals(current.pid(),match.pid());
                assertEquals("UNKNOWN",match.side());
                assertEquals("UNKNOWN",reply.side());
                assertEquals(expected,match.instance());
                assertEquals(expected,reply.instance());
                assertEquals(command.getFileName().toString(),match.name());
                assertFalse(match.display().isBlank());
                assertFalse(match.display().contains("\\"));
                assertFalse(WindowsAttribution.matches(match,command));
                // Simulate a single local side to test the separate path comparison.
                var known=new WindowsAttribution.Match(match.pid(),match.name(),match.source(),match.at(),
                        match.confidence(),"SOURCE",match.display(),match.instance());
                assertTrue(WindowsAttribution.matches(known,command));
                assertEquals("GAME",WindowsAttribution.relation(known,command));
                assertEquals("OTHER",WindowsAttribution.relation(known,command.resolveSibling("javac.exe")));
                assertEquals("UNKNOWN",WindowsAttribution.relation(known,command.resolveSibling("missing-test-94.exe")));
                assertEquals("UNKNOWN",WindowsAttribution.relation(known,Path.of("\\\\server\\share\\other.exe")));
                var old=new WindowsAttribution.Match(known.pid(),known.name(),known.source(),known.at(),
                        known.confidence(),"SOURCE",known.display(),known.pid()+"@100");
                assertEquals("UNKNOWN",WindowsAttribution.relation(old,command));
                System.out.printf("PASS Windows TCP owner, ambiguous direction, matching instance, version label=%b%n",
                        !match.name().equals(match.display()));
            }
        }
        try(var a=new DatagramSocket(0,local);var b=new DatagramSocket(0,local)){
            var sample=owners.lookup("UDP",host,a.getLocalPort(),host,b.getLocalPort(),System.currentTimeMillis());
            if(sample.isPresent()){
                assertEquals(expected,sample.get().instance());
                assertEquals("UNKNOWN",sample.get().side());
                assertEquals("LOW",sample.get().confidence());
            }
            System.out.printf("Windows UDP owner present=%b%n",sample.isPresent());
        }
    }
}
