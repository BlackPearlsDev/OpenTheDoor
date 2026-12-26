package openthedoor.cli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.zip.*;
import java.io.*;
import java.util.*;
import openthedoor.storage.*;
import openthedoor.inspection.ObservationPlan;
import static org.junit.jupiter.api.Assertions.*;

class InspectionCommandsTest {
    @TempDir Path temp;
    private String run(String... args){
        var bytes=new ByteArrayOutputStream();
        try(var print=new PrintStream(bytes)){InspectionCommands.run(args,print);}
        return bytes.toString().strip();
    }
    @Test void planFromAndroidPackageIsPrivateAndNeverStartsCapture()throws Exception{
        var apk=temp.resolve("client.apk");
        try(var output=new ZipOutputStream(Files.newOutputStream(apk))){
            output.putNextEntry(new ZipEntry("AndroidManifest.xml"));
            output.write("<manifest package=\"example.game\"/>".getBytes());
            output.putNextEntry(new ZipEntry("assets/config.json"));
            output.write("{\"url\":\"wss://chat.game.example.org:2443/r?private=hidden\"}".getBytes());
        }
        var result=run("--inspect","plan",apk.toString(),"--private");
        assertTrue(result.contains("\"method\":\"ANDROID\""),result);
        assertTrue(result.contains("\"port\":2443")&&result.contains("\"protocol\":\"WSS\"")&&result.contains("\"explicit\":true"),result);
        assertFalse(result.contains("hidden"));assertFalse(Files.exists(temp.resolve("projects")));
        assertThrows(IllegalArgumentException.class,()->run("--inspect","plan",apk.toString()));
    }
    @Test void planSeparatesEndpointEvidenceFromManualChecks()throws Exception{
        var path=temp.resolve("client.bin");
        Files.writeString(path,"https://api.game.example.org/v1");
        String resp=run("--inspect","plan",path.toString(),"--private");
        assertTrue(resp.contains("PASSIVE")&&resp.contains("\"port\":443")&&resp.contains("\"explicit\":false"),resp);
        Files.writeString(path,"tcp://127.0.0.1:7012");
        assertTrue(run("--inspect","plan",path.toString(),"--private").contains("\"method\":\"LOCAL\""));
        Files.write(path,new byte[256]);
        assertTrue(run("--inspect","plan",path.toString(),"--private").contains("VERIFY"));
        assertEquals("udp and host 127.0.0.1 and port 7012",ObservationPlan.scope("UDP",7012,"127.0.0.1"));
        assertThrows(IllegalArgumentException.class,()->ObservationPlan.scope("TCP",443,"api.example.org"));
        assertThrows(IllegalArgumentException.class,()->ObservationPlan.scope("TCP",80,"1.2.3.4 or tcp"));
    }
    @Test void privateSessionCommandsAndExplicitExport()throws Exception{
        String id;
        try(var store=new ProjectStore(temp)){id=store.create("fixture","").id();}
        String root=temp.toString();
        String source=run("--inspect",root,id,"demo");
        assertTrue(run("--inspect",root,id,"list").contains(source+" 18"));
        assertTrue(run("--inspect",root,id,"follow",source,"17","--private").contains("GAPPED"));
        assertTrue(run("--inspect",root,id,"search",source,"17","A","TEXT","omega","--private").contains("\"offset\":10"));
        String slice=source+"/A/13/2/3";
        assertEquals("07 08 09",run("--inspect",root,id,"bytes",slice,"--private"));
        assertTrue(run("--inspect",root,id,"compare",slice,source+"/A/13/7/3","POSITION","--private").contains("Modified 1"));
        assertFalse(run("--inspect",root,id,"annotate",slice,"FIELD","Test","--private").isBlank());
        assertTrue(run("--inspect",root,id,"notes","--private").contains("Test"));
        Path dest=temp.resolve("private.bin");
        assertThrows(IllegalArgumentException.class,()->run("--inspect",root,id,"raw",slice,dest.toString(),"--private"));
        assertFalse(Files.exists(dest));
        run("--inspect",root,id,"raw",slice,dest.toString(),"--raw");
        assertArrayEquals(new byte[]{7,8,9},Files.readAllBytes(dest));
        assertThrows(IllegalArgumentException.class,()->run("--inspect",root,id,"raw",slice,dest.toString(),"--raw"));
    }
}
