package openthedoor.storage;

import com.google.gson.JsonParser;
import openthedoor.scan.*;
import openthedoor.scan.Analysis.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.sql.*;
import java.util.*;
import java.util.zip.*;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class ResearchTest {
    @TempDir Path temp;
    private static final String PRIVATE="PrivateCanary";
    private ProjectStore store;
    private Project project;
    private Research research;
    private Inquiries book;

    @BeforeEach void setup() {
        store=new ProjectStore(temp.resolve("workspace"));
        project=store.create(PRIVATE,"");
        research=new Research(store,project);
        book=new Inquiries(store,project);
    }
    @AfterEach void close() { store.close(); }
    private static byte[] zip(String name,byte[] content) throws IOException {
        var bytes=new ByteArrayOutputStream();
        try (var zip=new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry(name));
            zip.write(content);
        }
        return bytes.toByteArray();
    }
    private Research.Run run(Path p) throws IOException { return research.analyze(p,Options.DEFAULT,n->{}); }
    private Path file() throws IOException {
        return Files.writeString(temp.resolve("test.txt"),"test.example.org:9000 https://api.example.org:8080/login\n"
                +"wss://edge.example.net/test\n"+PRIVATE+"\n");
    }
    private static String hash(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    @Test void localAddressesHaveConsistentOriginsAndProjectIndex() throws Exception {
        var p=Files.writeString(temp.resolve("localhost"),"http://intranet:8080/api\n[2001:db8::1]:9090\nlocalhost:8080");
        var r=run(p);
        assertTrue(r.result().urls().contains("http://intranet:8080/api"));
        assertTrue(r.result().toMarkdown().contains("localhost:8080"));
        assertEquals(r.data().endpoints().size(),r.result().findings().size());
        assertEquals(r.data().endpoints().size(),store.endpointCount(project,"",""));
        for (var address:r.data().endpoints())
            assertTrue(r.result().occurrences().stream().anyMatch(f->f.value().equals(address.value())));
    }

    @Test void projectionPinAndSessionLinksKeepTheirExactOrigin() throws Exception {
        var r=run(file());
        long q=book.pin(r.id(),0,"Review one");
        assertTrue(book.list().getFirst().pinned());
        assertEquals("UNKNOWN",book.list().getFirst().status());
        assertEquals(r.data().facts().getFirst().value(),book.links(q).getFirst().value());
        var cfg=openthedoor.config.ServerConfig.from(new Properties());
        cfg.setCapture(new openthedoor.capture.CaptureTarget(project.database(),project.id(),project.quotaBytes()));
        String session;
        try (var logger=new openthedoor.log.SessionLogger(cfg,"tcp-listen")) { session=logger.sessionId(); }
        book.session(q,session);
        assertEquals(session,book.links(q).getLast().session());
        new Sessions(project).delete(session);
        assertEquals(1,book.links(q).size());
        assertTrue(store.integrity(project));
    }

    @Test void shortBinaryLiteralIsRetainedButNeverRankedHighByCoincidence() throws Exception {
        var p=Files.writeString(temp.resolve("noise"),"\0\0\0::1\0x.ua\0https://site.example.org/api\0");
        var data=run(p).data();
        var local=data.endpoints().stream().filter(e->e.value().equals("::1")).findFirst().orElseThrow();
        assertEquals("SHORT_LITERAL",local.reason());
        assertEquals("LOW",local.confidence());
        assertEquals("UNKNOWN",local.status());
        assertTrue(data.facts().stream().anyMatch(f->f.value().equals("::1") && f.status().equals("CONFIRMED")));
        assertTrue(data.endpoints().stream().anyMatch(e->e.value().startsWith("https://") && !e.reason().equals("SHORT_LITERAL")));
        assertTrue(run(Files.writeString(p,"::1")).data().endpoints().stream().noneMatch(e->e.reason().equals("SHORT_LITERAL")));
    }

    @Test void unknownAndTruncatedFilesStayUnverifiedAfterWarningBudgetExhaustion() throws Exception {
        var input=temp.resolve("headers.bin");
        try (var zip=new ZipOutputStream(Files.newOutputStream(input))) {
            for (int i=0;i<270;i++) {
                zip.putNextEntry(new ZipEntry("invalid"+i+".swf"));
                zip.write("FWS".getBytes(UTF_8));
            }
        }
        var data=run(input).data();
        assertTrue(data.limited());
        assertFalse(data.facts().stream().anyMatch(f->f.kind().equals("ENGINE") && f.key().equals("Flash")));
        var settings=new Options(ScanLimits.DEFAULT,0,4,false,false,false,"");
        var unknown=research.analyze(Files.write(input,new byte[9]),settings,n->{});
        assertEquals("UNSUPPORTED",unknown.data().artifacts().getFirst().support());
    }

    @Test void provenanceIncludesEachDigestAndUncompressedOffsets() throws Exception {
        var text="café 雪\0wss://edge.example.net/test".getBytes(UTF_8);
        var inner=zip("config.txt",text);
        var outer=zip("inner.bin",inner);
        var p=Files.write(temp.resolve("client.dll"),outer);
        var r=run(p);
        var data=r.data();
        assertEquals(hash(outer),data.sha256());
        var root=data.artifacts().getFirst();
        assertEquals("ZIP",root.format());
        assertEquals(hash(outer),root.sha256());
        assertEquals(outer.length,root.size());
        for (var entry:data.artifacts().subList(1,3)) {
            assertTrue(entry.compressed()>0);
            assertEquals(hash(entry.path().endsWith("txt")?text:inner),entry.sha256());
        }
        var fact=data.facts().stream().filter(f->f.kind().equals("ENDPOINT")&&f.value().startsWith("wss")).findFirst().orElseThrow();
        assertEquals("inner.bin!/config.txt",fact.path());
        assertEquals("café 雪\0".getBytes(UTF_8).length,fact.offset());
        assertEquals("CONFIRMED",fact.status());
        assertTrue(data.endpoints().stream().noneMatch(e->e.status().equals("CONFIRMED")));
        assertArrayEquals(outer,Files.readAllBytes(p));
        assertEquals(data,research.load(r.id()).data());
    }

    @Test void cacheSharedOnlyWithinProjectAndPolicyAndSurvivesReopen() throws Exception {
        var p=file();
        var r=run(p);
        var alias=Files.copy(p,temp.resolve("copy.bin"));
        var reused=run(alias);
        assertFalse(r.cached());
        assertTrue(reused.cached());
        assertNotEquals(r.id(),reused.id());
        assertEquals(reused.data(),r.data());
        var custom=new Options(ScanLimits.DEFAULT,10000,4,true,true,true,"api.example.org=LOGIN");
        assertFalse(research.analyze(p,custom,n->{}).cached());
        assertFalse(new Research(store,store.create("Other","")).analyze(alias,Options.DEFAULT,n->{}).cached());
        try (var db=store.connect(project)) {
            assertEquals(2,Database.number(db,"SELECT count(*) FROM research_cache"));
            assertEquals(3,Database.number(db,"SELECT count(*) FROM research_runs"));
        }
        store.close();
        store=new ProjectStore(temp.resolve("workspace"));
        research=new Research(store,store.open(project.id()));
        assertTrue(run(p).cached());
        Files.writeString(p,"changed");
        assertFalse(run(p).cached());
    }

    @Test void investigationAcrossVersionsRecordsEditsAndRestoresWithoutOriginals() throws Exception {
        var path=file();
        var first=run(path);
        var second=run(Files.writeString(path,"https://other.example.com/test"));
        long q=book.save(0,"Hypothesis","not sure","POSSIBLE",true);
        book.attach(q,first.id(),List.of(0,1,1));
        book.attach(q,second.id(),List.of(0));
        assertEquals(3,book.links(q).size());
        assertThrows(IllegalStateException.class,()->book.attach(q,first.id(),List.of(2,1000000000)));
        assertEquals(3,book.links(q).size());
        book.detach(q,book.links(q).getLast());
        book.save(q,"Review","No evidence of activity","REFUTED",true);
        var e=store.endpoints(project,"8080","","value",true,0,50).getFirst();
        store.annotate(project,e.id(),"REFERENCE","documentation only");
        assertEquals(1,store.endpointCount(project,"8080","REFERENCE",e.confidence()));
        assertTrue(book.history(0).stream().anyMatch(h->h.previous().equals("POSSIBLE")&&h.current().equals("REFUTED")));
        assertTrue(book.history(0).stream().anyMatch(h->h.kind().equals("ENDPOINT") && h.detail().contains("documentation")));
        Files.delete(path);
        var backup=temp.resolve("sample.sqlite");
        store.backup(project,backup);
        var copy=store.restore(backup,"Restored");
        var restored=new Inquiries(store,copy);
        assertEquals(book.list(),restored.list());
        assertEquals(book.history(0),restored.history(0));
        assertEquals(book.links(q),restored.links(q));
        assertEquals(2,restored.links(q).size());
        assertEquals(first.data(),new Research(store,copy).load(first.id()).data());
        assertTrue(store.integrity(copy));
    }

    @Test void symbolsAndTechnologiesComparedByIdentityAcrossRuns() {
        var before=List.of(new Fact("METHOD","symbol","A.run","a",2,4,"ASCII","","CONFIRMED"),
                new Fact("CLASS","symbol","A","a",1,1,"ASCII","","CONFIRMED"),
                new Fact("ENGINE","Java","runtime","a",-1,0,"STRUCTURED","","LIKELY"));
        var after=List.of(new Fact("METHOD","symbol","B.stop","a",2,4,"ASCII","","CONFIRMED"),
                new Fact("CLASS","symbol","B","a",1,1,"ASCII","","CONFIRMED"),
                new Fact("ENGINE","Java","runtime","a",-1,0,"STRUCTURED","","LIKELY"));
        var diff=Research.compare(new Analysis("","",0,0,0,false,List.of(),before,List.of()),
                new Analysis("","",0,0,0,false,List.of(),after,List.of()));
        for(String kind:List.of("METHOD","CLASS")) for (String code:List.of("ADDED","REMOVED"))
            assertTrue(diff.stream().anyMatch(c->c.kind().equals(kind)&&c.state().equals(code)));
        assertTrue(diff.stream().anyMatch(c->c.kind().equals("ENGINE")&&c.state().equals("SAME")));
    }

    @Test void comparatorInspectsConfigurationAndAddressChanges() throws Exception {
        var p=temp.resolve("client.bin");
        var a=run(Files.write(p,zip("settings","{\"api\":\"https://one.example.net/v1\"}".getBytes(UTF_8))));
        var b=run(Files.write(p,zip("settings","{\"api\":\"https://two.example.net/v2\"}".getBytes(UTF_8))));
        var diff=research.compare(a.id(),b.id());
        assertTrue(diff.stream().anyMatch(c->c.kind().equals("CONFIG") && c.state().equals("CHANGED") && c.key().equals("settings")));
        assertTrue(diff.stream().anyMatch(c->c.kind().equals("ENDPOINT") && c.state().equals("ADDED") && c.key().contains("two")));
        assertTrue(diff.stream().anyMatch(c->c.kind().equals("ENDPOINT") && c.state().equals("REMOVED") && c.key().contains("one")));
        assertTrue(research.compare(a.id(),a.id()).stream().allMatch(c->c.state().equals("SAME")));
    }

    @Test void partialResultsAreMarkedAndDisabledStagesAreSkipped() throws Exception {
        var opts=new Options(new ScanLimits(2048,4096,10,1,1),1,4,false,false,false,"");
        var r=research.analyze(file(),opts,n->{});
        assertTrue(r.data().limited());
        assertTrue(r.data().endpoints().size()<=1);
        assertTrue(r.data().facts().stream().noneMatch(f->Set.of("ENGINE","PROTOCOL","METADATA").contains(f.kind())));
        assertTrue(r.data().facts().stream().anyMatch(f->f.kind().equals("WARNING")));
        assertThrows(IllegalArgumentException.class,()->new Options(ScanLimits.DEFAULT,10,4,true,true,true,".*=API"));
    }

    @Test void invalidContainersAndInterruptedReadsLeaveNoRun() throws Exception {
        for (var name:List.of("@","../x","a!/b","C:/file","x\\..\\x","/etc/test")) {
            var p=Files.write(temp.resolve("invalid"),zip(name,new byte[2]));
            assertThrows(IOException.class,()->run(p),name);
        }
        var bounded=new Options(new ScanLimits(1024,8192,20,1,10),10,2,true,true,true,"");
        var bomb=Files.write(temp.resolve("bomb"),zip("z",new byte[1<<20]));
        assertThrows(IOException.class,()->research.analyze(bomb,bounded,n->{}));
        try {
            var p=file();
            assertThrows(InterruptedIOException.class,()->research.analyze(p,Options.DEFAULT,n->Thread.currentThread().interrupt()));
        } finally {Thread.interrupted();}
        assertTrue(research.runs().isEmpty());
        assertTrue(store.artifacts(project).isEmpty());
    }

    @Test void linearSearchBoundedAndStringCsvIsPrivateByDefault() throws Exception {
        var r=run(Files.writeString(temp.resolve("strings"),"=SUM(10)\n"+PRIVATE+"\0"));
        assertTrue(Research.strings(r.data(),"^Priv.*ry$",true,"").size()>=1);
        assertTrue(Research.strings(r.data(),"private",false,"").size()>=1);
        assertThrows(IllegalArgumentException.class,()->Research.strings(r.data(),"a{99999}",true,""));
        assertThrows(IllegalArgumentException.class,()->Research.strings(r.data(),".".repeat(129),true,""));
        var csv=temp.resolve("safe.csv");
        research.exportStrings(r.id(),csv,"",false,"");
        assertFalse(Files.readString(csv).contains(PRIVATE));
        var local=temp.resolve("local.csv");
        research.exportStrings(r.id(),local,"",false,"",true);
        assertTrue(Files.readString(local).contains(PRIVATE));
        assertTrue(Files.readString(local).contains("'=SUM"));
    }

    @Test void fourReportFormatsWithholdRawPathsContentAndCredentials() throws Exception {
        var p=Files.write(temp.resolve(PRIVATE),zip(PRIVATE+".xml",
                ("<secret>https://user:password@secret.example.org/path?key="+PRIVATE+"</secret>").getBytes(UTF_8)));
        var r=run(p);
        book.save(0,PRIVATE,"<script>alert(42)</script>","LIKELY",true);
        for (String extension:List.of("md","html","json","csv")) {
            Path out=temp.resolve("report."+extension);
            research.export(r.id(),out,true);
            String content=Files.readString(out);
            for (String bad:List.of(PRIVATE,"example.org","password","<script>","/path",project.id(),temp.toString()))
                assertFalse(content.contains(bad),bad);
            assertTrue(content.contains("LIKELY"));
            assertTrue(content.contains(r.data().sha256()));
            if (extension.equals("json")) assertTrue(JsonParser.parseString(content).getAsJsonObject().getAsJsonArray("rows").size()>1);
            assertThrows(IOException.class,()->research.export(r.id(),out,false));
            assertEquals(content,Files.readString(out));
        }
    }

    @Test void codexV2CrossReferencesPseudonymsWithoutFreeTextOrBinaries() throws Exception {
        run(file());
        var r=run(Files.writeString(temp.resolve("other"),"https://secret.example.org/test?token="+PRIVATE));
        long q=book.save(0,PRIVATE,PRIVATE,"POSSIBLE",true);
        book.attach(q,r.id(),List.of(0));
        Path out=temp.resolve("codex.zip");
        ShareArchive.codexV2(store,project,out);
        try (ZipFile zip=new ZipFile(out.toFile())) {
            Map<String,String> items=new HashMap<>();
            for (var entry:Collections.list(zip.entries())) {
                String text=new String(zip.getInputStream(entry).readAllBytes(),UTF_8);
                for(String marker:List.of(PRIVATE,"example.org","example.net","token=","/test",project.id(),temp.toString()))
                    assertFalse(text.contains(marker),entry.getName()+" "+marker);
                if (entry.getName().endsWith(".json")) JsonParser.parseString(text);
                items.put(entry.getName(),text);
            }
            assertEquals(Set.of("MANIFEST.json","ARTIFACT_INVENTORY.json","TECHNOLOGY_REPORT.json","ENGINE_REPORT.md",
                    "FINDINGS.json","EVIDENCE.json","HYPOTHESES.md","ENDPOINTS.json","VERSION_DIFF.json",
                    "ANALYSIS_LIMITATIONS.md","RECOMMENDED_NEXT_STEPS.md","PROJECT_CONTEXT.md","ANALYSIS_REPORT.md",
                    "SESSION_SUMMARY.json","DIAGNOSTICS.md","NOTES.md","SYSTEM_INFO.json"),items.keySet());
            assertTrue(items.get("HYPOTHESES.md").contains("proof-1"));
            assertTrue(items.get("EVIDENCE.json").contains("endpoint-"));
            assertTrue(items.get("VERSION_DIFF.json").contains("ADDED"));
            assertTrue(items.get("MANIFEST.json").contains("codex/2"));
        }
    }

    @Test void schemaThreeUpgradesWithoutChangingOldResultsOrFabricatingNewEvidence() throws Exception {
        String id=UUID.randomUUID().toString();
        Path old=Files.createDirectories(temp.resolve("old/projects").resolve(id)).resolve("project.sqlite");
        var p=file();
        try (var db=Database.connect(old,true)) {
            Database.migrate(db,0,3);
            Database.execute(db,"""
                    INSERT INTO projects(id,name,description,created,modified,mode,port,mock_dir,quota_bytes)
                    VALUES(?,'v3','sample',1,2,'tcp-listen',8080,'',0)""",id);
            var results=new ScanResult();
            results.addDomains(Set.of("old.example.net"));
            AnalysisData.record(db,null,results,"old markdown");
        }
        try(var oldStore=new ProjectStore(temp.resolve("old"))) {
            var oldProject=oldStore.open(id);
            var migrated=new Research(oldStore,oldProject);
            assertTrue(migrated.runs().isEmpty());
            assertEquals(1,oldStore.reports(oldProject).size());
            assertEquals(1,oldStore.endpointCount(oldProject,"old.example.net",""));
            migrated.analyze(p,Options.DEFAULT,n->{});
            assertEquals(2,oldStore.reports(oldProject).size());
            assertTrue(oldStore.integrity(oldProject));
        }
    }
}
