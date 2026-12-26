package openthedoor.storage;

import com.google.gson.JsonParser;
import openthedoor.capture.CaptureTarget;
import openthedoor.config.ServerConfig;
import openthedoor.core.Workbench;
import openthedoor.log.SessionLogger;
import openthedoor.log.TrafficDirection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.SQLException;
import java.util.*;
import java.util.zip.*;

import static org.junit.jupiter.api.Assertions.*;

class ShareArchiveTest {
    @TempDir Path temp;
    private static final String PRIVATE="PrivateCanary";
    private static final byte[] DATA=(PRIVATE+"\0\u00ff").getBytes(StandardCharsets.UTF_8);

    private SessionLogger logger(Project p,boolean raw) {
        var props=new Properties();
        props.setProperty("savePackets",Boolean.toString(raw));
        var cfg=ServerConfig.from(props);
        cfg.setCapture(new CaptureTarget(p.database(),p.id(),p.quotaBytes()));
        return new SessionLogger(cfg,"tcp-listen");
    }

    private String record(Project p,boolean raw,int count) {
        try(var log=logger(p,raw)) {
            for(int i=0;i<count;i++) log.logPacket(TrafficDirection.CLIENT_TO_LISTENER,PRIVATE,PRIVATE,DATA);
            return log.sessionId();
        }
    }

    private static Map<String,byte[]> entries(Path archive) throws IOException {
        var files=new HashMap<String,byte[]>();
        try(var input=new ZipInputStream(Files.newInputStream(archive))) {
            ZipEntry entry;
            while((entry=input.getNextEntry())!=null) {
                assertNull(files.put(entry.getName(),input.readAllBytes()));
                input.closeEntry();
            }
        }
        return files;
    }

    @Test void codexAllowsOnlyStructuredSummariesAndAnonymousEvidence() throws Exception {
        try(var store=new ProjectStore(temp.resolve("workspace"))) {
            var p=store.update(store.create(PRIVATE,PRIVATE),PRIVATE,PRIVATE,PRIVATE,PRIVATE,Project.DEFAULT_QUOTA);
            var apk=temp.resolve(PRIVATE+".apk");
            try(var zip=new ZipOutputStream(Files.newOutputStream(apk))) {
                zip.putNextEntry(new ZipEntry(PRIVATE+".txt"));
                zip.write(("https://privatecanary.example.org:8443/"+PRIVATE+"/api?key="+PRIVATE).getBytes(StandardCharsets.UTF_8));
            }
            store.recordScan(p,apk,Workbench.analyze(apk));
            var endpoint=store.endpoints(p,"8443","","value",true,0,10).getFirst();
            store.annotate(p,endpoint.id(),"LOGIN",PRIVATE);
            store.diagnostic(p,"TCP_PORT","AVAILABLE");
            store.diagnostic(p,PRIVATE,PRIVATE);
            var session=record(p,true,3);
            new Sessions(p).rename(session,PRIVATE);
            var file=temp.resolve("for-review.zip");
            ShareArchive.codex(store,p,file);
            var files=entries(file);
            assertEquals(Set.of("PROJECT_CONTEXT.md","ANALYSIS_REPORT.md","ENDPOINTS.json","SESSION_SUMMARY.json",
                    "DIAGNOSTICS.md","NOTES.md","SYSTEM_INFO.json"),files.keySet());
            for(var item:files.entrySet()) {
                var text=new String(item.getValue(),StandardCharsets.UTF_8);
                for(String marker:List.of(PRIVATE,"example.org",apk.toString(),p.id(),session,".apk",System.getProperty("user.home")))
                    assertFalse(text.toLowerCase(Locale.ROOT).contains(marker.toLowerCase(Locale.ROOT)),item.getKey());
                if(item.getKey().endsWith(".json")) JsonParser.parseString(text);
            }
            String endpoints=new String(files.get("ENDPOINTS.json"),StandardCharsets.UTF_8);
            assertTrue(endpoints.contains("LOGIN") && endpoints.contains("8443"));
            assertTrue(new String(files.get("DIAGNOSTICS.md"),StandardCharsets.UTF_8).contains("TCP_PORT / AVAILABLE"));
            assertEquals(3,JsonParser.parseString(new String(files.get("SESSION_SUMMARY.json"),StandardCharsets.UTF_8))
                    .getAsJsonArray().get(0).getAsJsonObject().get("recorded").getAsInt());
            byte[] before=Files.readAllBytes(file);
            assertThrows(IOException.class,()->ShareArchive.codex(store,p,file));
            assertArrayEquals(before,Files.readAllBytes(file));
        }
    }

    @Test void rawExportRequiresExplicitChoiceAndRecordingAndSurvivesRestore() throws Exception {
        try(var store=new ProjectStore(temp.resolve("workspace"))) {
            var p=store.create("Example","");
            var id=record(p,true,2);
            var noBody=record(p,false,1);
            var backup=temp.resolve("private.sqlite");
            store.backup(p,backup);
            var copy=store.restore(backup,"Copy");
            var sessions=new Sessions(copy);
            Path summary=temp.resolve("summary.zip"), full=temp.resolve("full.zip"), absent=temp.resolve("absent.zip");
            sessions.export(id,summary,false);
            var brief=entries(summary);
            assertEquals(Set.of("SESSION_SUMMARY.json","EVENTS.csv"),brief.keySet());
            assertEquals(3,new String(brief.get("EVENTS.csv"),StandardCharsets.UTF_8).lines().count());
            sessions.export(id,full,true);
            var files=entries(full);
            assertEquals(4,files.size());
            for (int i=1;i<=2;i++) assertArrayEquals(DATA,files.get("payloads/"+i+".bin"));
            assertThrows(IOException.class,()->sessions.export(noBody,absent,true));
            assertFalse(Files.exists(absent));
            assertTrue(store.integrity(copy));
        }
    }

    @Test void sessionPagesSelectionAndMutationAreBoundToOneProject() throws Exception {
        try(var store=new ProjectStore(temp.resolve("workspace"))) {
            var p=store.create("First","");
            var sessions=new Sessions(p);
            var id=record(p,true,1205);
            var small=record(p,false,1);
            var other=new Sessions(store.create("Second",""));
            assertThrows(SQLException.class,()->other.events(id,0,10));
            try(var active=logger(p,false)) {
                assertThrows(SQLException.class,()->sessions.delete(active.sessionId()));
                assertThrows(SQLException.class,()->sessions.rename(active.sessionId(),"renamed"));
                assertEquals(1,sessions.list("","ACTIVE","mode",false,0,5).total());
            }
            assertThrows(IllegalArgumentException.class,()->sessions.events(id,-1,50));
            assertEquals(1201,sessions.events(id,12,100).rows().getFirst().seq());
            assertEquals(5,sessions.events(id,12,100).rows().size());
            assertEquals(1205,sessions.events(id,0,50).total());
            assertEquals(id,sessions.list("","","recorded",true,0,1).rows().getFirst().id());
            assertEquals(small,sessions.list("","","bytes",true,1,1).rows().getFirst().id());
            sessions.rename(id,"Visible ' record");
            assertEquals(1,sessions.list("Visible '","COMPLETE","name",true,0,5).total());
            assertEquals(0,sessions.list("' OR 1=1","","untrusted",true,0,5).total());
            sessions.delete(id);
            assertEquals(1,sessions.totals().events());
            assertTrue(store.integrity(p));
        }
    }
}
