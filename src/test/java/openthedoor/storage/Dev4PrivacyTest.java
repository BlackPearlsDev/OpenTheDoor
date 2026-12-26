package openthedoor.storage;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import openthedoor.scan.Analysis.Options;
import openthedoor.scan.ScanLimits;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.*;
import java.sql.SQLException;
import java.util.*;
import java.util.zip.*;

import static java.nio.charset.StandardCharsets.UTF_8;
import static openthedoor.storage.Database.*;
import static org.junit.jupiter.api.Assertions.*;

final class Dev4PrivacyTest {
    @TempDir Path temp;
    private static final String PRIVATE="canary47private";
    private static final String HOST="privatehost.example.net";

    private Map<String,String> export(ProjectStore store,Project project,String name) throws Exception {
        var archive=temp.resolve(name+".zip");
        ShareArchive.codexV3(store,project,archive);
        Map<String,String> files=new HashMap<>();
        try(var zip=new ZipFile(archive.toFile())){
            for(var item:Collections.list(zip.entries())){
                try(var in=zip.getInputStream(item)){
                    String text=new String(in.readAllBytes(),UTF_8);
                    for(String marker:List.of(PRIVATE,HOST,"token=","/privatepath",project.id(),temp.toString())){
                        assertFalse(item.getName().contains(marker));
                        assertFalse(text.contains(marker),item.getName()+" "+marker);
                    }
                    if(item.getName().endsWith(".json"))JsonParser.parseString(text);
                    assertNull(files.put(item.getName(),text));
                }
            }
        }
        assertTrue(files.keySet().containsAll(Set.of("ANALYSIS_COVERAGE.json","ANALYZER_CAPABILITIES.json",
                "VALIDATION_SUMMARY.md","ANALYSIS_LIMITATIONS.md","PRIORITY_FINDINGS.json","RECOMMENDED_NEXT_STEPS.md")));
        assertEquals("openthedoor.codex/3",JsonParser.parseString(files.get("MANIFEST.json"))
                .getAsJsonObject().get("schema").getAsString());
        return files;
    }

    private static Map<String,JsonObject> byRef(Map<String,String> files,String name) {
        Map<String,JsonObject> rows=new HashMap<>();
        for(var item:JsonParser.parseString(files.get(name)).getAsJsonArray()){
            var row=item.getAsJsonObject();
            assertFalse(row.get("status").getAsString().isBlank());
            String ref=row.get("ref").getAsString();
            assertFalse(ref.isBlank());
            assertNull(rows.put(ref,row));
        }
        return rows;
    }

    @Test void priorityCandidatesJoinToFileDigestsAndPersistedEvidenceWithoutRevealingSensitiveInputs() throws Exception {
        Path file=temp.resolve(PRIVATE+".zip");
        String text="https://"+HOST+"/privatepath?token="+PRIVATE;
        try(var out=new ZipOutputStream(Files.newOutputStream(file))){
            out.putNextEntry(new ZipEntry(PRIVATE+"/config.txt"));
            out.write(text.getBytes(UTF_8));
            out.closeEntry();
        }
        var options=new Options(ScanLimits.DEFAULT,10000,4,true,true,true,HOST+"=BACKEND");
        try(var store=new ProjectStore(temp.resolve("workspace"))){
            var project=store.create(PRIVATE,PRIVATE);
            var research=new Research(store,project);
            var run=research.analyze(file,options,n->{});
            assertTrue(run.created()>0);
            assertEquals(file.getFileName().toString(),run.name());
            assertEquals(run.data(),research.load(run.id()).data());
            var cached=research.analyze(file,options,n->{});
            assertTrue(cached.cached());
            assertEquals(run.data(),cached.data());
            var book=new Inquiries(store,project);
            var id=book.save(0,PRIVATE,PRIVATE,"POSSIBLE",true);
            book.attach(id,cached.id(),List.of(0));
            var endpoint=store.endpoints(project,"","","value",true,0,10).getFirst();
            store.annotate(project,endpoint.id(),PRIVATE,PRIVATE);
            var files=export(store,project,"review");
            var inventory=byRef(files,"ARTIFACT_INVENTORY.json");
            var facts=byRef(files,"EVIDENCE.json");
            var roles=byRef(files,"FINDINGS.json");
            var priorities=byRef(files,"PRIORITY_FINDINGS.json");
            assertFalse(priorities.isEmpty());
            for(var role:priorities.values()){
                String alias=role.get("ref").getAsString();
                assertEquals(roles.get(alias),role);
                assertEquals("ROLE",role.get("kind").getAsString());
                assertNotEquals("CONFIRMED",role.get("status").getAsString());
                var proof=facts.get(role.get("related").getAsString());
                assertNotNull(proof);
                assertEquals("ENDPOINT",proof.get("kind").getAsString());
                assertEquals(alias,proof.get("related").getAsString());
                assertEquals("signals",proof.get("analyzer").getAsString());
                assertEquals("4",proof.get("analyzerVersion").getAsString());
                var source=inventory.get(proof.get("file").getAsString());
                assertNotNull(source);
                assertEquals(run.data().artifacts().get(1).sha256(),source.get("sha256").getAsString());
            }
            assertThrows(IOException.class,()->ShareArchive.codexV3(store,project,temp.resolve("review.zip")));
            // Confirming a category without adding a note is still a human decision.
            store.annotate(project,endpoint.id(),"BACKEND","");
            var changed=new Options(ScanLimits.DEFAULT,10000,4,true,true,true,HOST+"=LOGIN");
            var latest=research.analyze(file,changed,n->{});
            assertTrue(latest.data().endpoints().stream().allMatch(e->e.category().equals("LOGIN")));
            var decisions=store.endpoints(project,"","","value",true,0,10);
            assertTrue(decisions.size()>1);
            for(var item:decisions)
                assertEquals(item.id()==endpoint.id()?"BACKEND":"LOGIN",item.category());
            var updated=export(store,project,"updated");
            assertTrue(byRef(updated,"FINDINGS.json").values().stream()
                    .allMatch(row->row.get("label").getAsString().equals("LOGIN")));
        }
    }

    @Test void untrustedProjectTextCannotEscapeThroughProducerNamesOrCoverageLists() throws Exception {
        try(var store=new ProjectStore(temp.resolve("workspace"))){
            var project=store.create(PRIVATE,"");
            var empty=export(store,project,"empty");
            var coverage=JsonParser.parseString(empty.get("ANALYSIS_COVERAGE.json")).getAsJsonObject();
            assertFalse(coverage.get("available").getAsBoolean());
            var input=Files.writeString(temp.resolve("test.txt"),"https://"+HOST+"/privatepath");
            var options=new Options(ScanLimits.DEFAULT,0,4,true,false,false,"");
            new Research(store,project).analyze(input,options,n->{});
            try(var db=store.connect(project)){
                assertTrue(execute(db,"UPDATE observations SET label=?,analyzer=?,analyzer_version=? WHERE kind='SCOPE'",
                        PRIVATE,PRIVATE,PRIVATE)>0);
                assertTrue(execute(db,"UPDATE observations SET analyzer='aapt2',analyzer_version=? WHERE kind='ENDPOINT'",PRIVATE)>0);
                assertTrue(execute(db,"UPDATE inventory SET support='UNSUPPORTED',format=?",PRIVATE)>0);
            }
            var files=export(store,project,"hostile");
            var report=JsonParser.parseString(files.get("ANALYSIS_COVERAGE.json")).getAsJsonObject();
            assertTrue(report.get("available").getAsBoolean());
            assertEquals(1,report.get("inventoried").getAsInt());
            assertEquals(1,report.get("unsupported").getAsInt());
        }
    }

    private Path legacy(String id) throws Exception {
        Path file=Files.createDirectories(temp.resolve("old/projects").resolve(id)).resolve("project.sqlite");
        try(var db=Database.connect(file,true)){
            migrate(db,0,4);
            execute(db,"""
                    INSERT INTO projects(id,name,description,created,modified,mode,port,mock_dir,quota_bytes)
                    VALUES(?,'v4','sample',1,2,'tcp-listen',8080,'',0)""",id);
            String sha="a".repeat(64);
            execute(db,"INSERT INTO analysis_runs(id,artifact_id,file_name,created,entry_count,expanded_bytes,limited) VALUES(1,NULL,?,53,0,3,0)",PRIVATE);
            execute(db,"INSERT INTO research_cache VALUES(1,'old',?,'TEXT',0,3,111,0)",sha);
            execute(db,"INSERT INTO inventory VALUES(1,0,'@','TEXT','OTHER','STRUCTURE','UNKNOWN',3,-1,?,'','',0)",sha);
            execute(db,"INSERT INTO research_runs VALUES(1,1,0)");
            execute(db,"INSERT INTO observations VALUES(1,0,'STRING','TEXT','abc','@',0,3,'ASCII','','CONFIRMED')");
        }
        return file;
    }

    @Test void schemaFourSnapshotPrecedesMigrationAndDoesNotInventProducers() throws Exception {
        String id=UUID.randomUUID().toString();
        legacy(id);
        for(int pass=0;pass<2;pass++){
            try(var store=new ProjectStore(temp.resolve("old"))){
                var project=store.open(id);
                var run=new Research(store,project).load(1);
                assertEquals(53,run.created());
                var fact=run.data().facts().getFirst();
                assertEquals("abc",fact.value());
                assertEquals("",fact.analyzer());
                assertEquals("",fact.analyzerVersion());
                var proof=byRef(export(store,project,"old"+pass),"EVIDENCE.json").get("proof-1");
                assertEquals("UNKNOWN",proof.get("analyzer").getAsString());
                assertEquals("",proof.get("analyzerVersion").getAsString());
            }
        }
        try(var files=Files.list(temp.resolve("old/backups"))){
            var backups=files.toList();
            assertEquals(1,backups.size());
            try(var db=Database.connect(backups.getFirst(),false)){
                assertEquals(4,number(db,"PRAGMA user_version"));
                assertEquals("ok",one(db,"PRAGMA integrity_check",r->r.getString(1)));
                assertEquals(1,number(db,"SELECT count(*) FROM observations WHERE value='abc'"));
                assertEquals(0,number(db,"SELECT count(*) FROM pragma_table_info('observations') WHERE name='analyzer'"));
            }
        }
    }

    @Test void snapshotFailureLeavesTheOriginalSchemaAndExistingDestinationUntouched() throws Exception {
        Path file=legacy(UUID.randomUUID().toString());
        Path occupied=Files.writeString(temp.resolve("occupied.sqlite"),PRIVATE);
        try(var db=Database.connect(file,false)){
            assertThrows(SQLException.class,()->initialise(db,false,occupied));
            assertEquals(4,number(db,"PRAGMA user_version"));
            assertEquals(1,number(db,"SELECT count(*) FROM observations WHERE value='abc'"));
        }
        assertEquals(PRIVATE,Files.readString(occupied));
    }
}
