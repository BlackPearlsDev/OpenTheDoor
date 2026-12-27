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
            assertEquals(63,zip.size());
            var report=new String(zip.getInputStream(zip.getEntry("PROTOCOL_TEST_RESULTS.json")).readAllBytes());
            assertFalse(report.contains("Nova"));assertFalse(report.contains(id));
        }
    }
}
