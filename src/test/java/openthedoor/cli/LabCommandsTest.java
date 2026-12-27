package openthedoor.cli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.zip.ZipFile;
import java.io.*;
import static org.junit.jupiter.api.Assertions.*;
import openthedoor.storage.ProjectStore;

class LabCommandsTest {
    @TempDir Path temp;
    private String project;
    private String run(String... args){
        String[] full=new String[args.length+3];
        full[0]="--inspect";full[1]=temp.toString();full[2]=project;
        System.arraycopy(args,0,full,3,args.length);
        var bytes=new ByteArrayOutputStream();
        try(var out=new PrintStream(bytes)){InspectionCommands.run(full,out);}
        return bytes.toString().strip();
    }
    @Test void serverCliChecksPrivacyReportsAndNewImportIdentity()throws Exception{
        try(var store=new ProjectStore(temp)){project=store.create("CLI","").id();}
        assertThrows(IllegalArgumentException.class,()->run("server-demo"));
        var id=run("server-demo","--private");
        assertTrue(run("server-list","--private").contains(id));
        assertTrue(run("server-validate",id,"1","--private").contains("VALID"));
        assertTrue(run("server-test",id,"1","--private").contains("\"status\":\"PASS\""));
        var export=temp.resolve("server.zip");
        run("server-export",id,"1","ZIP",export.toString(),"--private");
        var copy=run("server-import",export.toString(),"--private");
        assertNotEquals(id,copy);
        assertThrows(IllegalArgumentException.class,()->run("server-run",copy,"1","0","--private"));
        assertThrows(IllegalArgumentException.class,()->run("server-run",copy,"1","60"));
    }
    @Test void privateLabUsesTheSameProjectAndCodexOmitsTheFixture()throws Exception{
        try(var store=new ProjectStore(temp)){project=store.create("CLI","").id();}
        assertThrows(IllegalArgumentException.class,()->run("lab-demo"));
        String id=run("lab-demo","--private");
        assertTrue(run("profiles","--private").contains(id));
        assertTrue(run("lab-test",id,"2","1","--private").contains("VALIDATED_ON_CORPUS"));
        var slice=run("demo")+"/A/13/0/10";
        assertTrue(run("lab-apply",id,"2",slice,"--private").contains("proof"));
        assertTrue(Long.parseLong(run("lab-add",id,slice,"DEVELOPMENT","--private"))>9);
        var profile=temp.resolve("profile.json");
        run("lab-export",id,"2",profile.toString(),"--private");
        assertNotEquals(id,run("lab-import",profile.toString(),"--private"));
        var archive=temp.resolve("study.zip");
        run("codex",archive.toString());
        try(var zip=new ZipFile(archive.toFile())){
            assertEquals(75,zip.size());
            var report=new String(zip.getInputStream(zip.getEntry("PROTOCOL_TEST_RESULTS.json")).readAllBytes());
            assertFalse(report.contains("Nova"));assertFalse(report.contains(id));
        }
    }
}
