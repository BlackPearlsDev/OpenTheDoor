package openthedoor.diagnostic;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.util.Map;

class LocalChecksTest {
    @Test void noOptionalSoftwareRequired() {
        var env = LocalChecks.detect(Map.of(), true);
        assertFalse(env.adb());
        assertFalse(env.npcap());
        assertFalse(env.javaVersion().isBlank());
    }

    @Test void detectsBusyAndReleasesProbe() throws Exception {
        int port;
        try (var s = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            port = s.getLocalPort();
            assertEquals(LocalChecks.Port.BUSY, LocalChecks.testPort(port));
        }
        assertEquals(LocalChecks.Port.AVAILABLE, LocalChecks.testPort(port));
        assertEquals(LocalChecks.Port.AVAILABLE, LocalChecks.testPort(port));
        assertThrows(IllegalArgumentException.class, () -> LocalChecks.testPort(0));
    }
}
