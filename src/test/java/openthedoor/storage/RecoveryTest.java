package openthedoor.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.*;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

class RecoveryTest {
    @TempDir Path temp;

    @Test void reopensAfterChildProcessLossAndRetainsOnlyCommittedData() throws Exception {
        assertTrue(probe("write").contains("WAL before crash"));
        assertTrue(probe("read").contains("PASS, recovered INTERRUPTED"));
    }

    private String probe(String mode) throws Exception {
        Path output=temp.resolve(mode+".log");
        String java=Path.of(System.getProperty("java.home"),"bin","java").toString();
        var child=new ProcessBuilder(java,"-Dstdout.encoding=UTF-8","-Dstderr.encoding=UTF-8","-cp",System.getProperty("java.class.path"),
                CrashProbe.class.getName(),mode,temp.resolve("private").toString())
                .redirectErrorStream(true).redirectOutput(output.toFile()).start();
        try {
            assertTrue(child.waitFor(30,TimeUnit.SECONDS));
            var text=Files.readString(output);
            assertEquals(0,child.exitValue(),text);
            return text;
        } finally {
            if (child.isAlive()) child.destroyForcibly().waitFor();
        }
    }
}
