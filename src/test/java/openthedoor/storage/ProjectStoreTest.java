package openthedoor.storage;

import openthedoor.scan.ApkScanner;
import openthedoor.scan.ScanResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class ProjectStoreTest {
    @TempDir Path temp;

    private Path data() { return temp.resolve("Données 100% #workspace"); }

    private Path fixture() throws Exception {
        Path input = temp.resolve("client privé.apk");
        try (var zip = new ZipOutputStream(Files.newOutputStream(input))) {
            for (String file : new String[]{"config.json","assets/servers.xml"}) {
                zip.putNextEntry(new ZipEntry(file));
                zip.write("wss://public.example.org:8888/connect?token=hidden backup.example.net"
                        .getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return input;
    }

    @Test void preservesProjectIdentityMetadataAndIndependentProfiles() throws Exception {
        Project first, second;
        try (var store = new ProjectStore(data())) {
            first = store.create("First", "initial");
            first = store.listener(first, "http-listen", 8383, "mock folder");
            first = store.update(first, "Renommé", "updated", "observation", "hypothesis", 32L << 20);
            second = store.duplicate(first, "Second");
            assertNotEquals(first.id(),second.id());
            assertEquals(8383, second.port());
            assertEquals("mock folder",second.mockDir());
            assertEquals("",second.notes());
            assertEquals(32L << 20,second.quotaBytes());
            store.archive(second,true);
            store.diagnostic(first,"port","AVAILABLE");
            assertEquals(2,store.list().size());
            assertEquals(0,store.diagnostics(second).size());
            assertThrows(UncheckedIOException.class, () -> new ProjectStore(data()));
            try (var db = store.connect(first)) {
                assertEquals("wal",Database.one(db,"PRAGMA journal_mode", row -> row.getString(1)));
                assertEquals(1,Database.number(db,"PRAGMA foreign_keys"));
            }
        }
        try (var store = new ProjectStore(data())) {
            Project reopened = store.open(first.id());
            assertEquals("Renommé",reopened.name());
            assertEquals("updated",reopened.description());
            assertEquals("observation",reopened.notes());
            assertEquals("hypothesis",reopened.hypotheses());
            assertEquals("AVAILABLE",store.diagnostics(first).getFirst().result());
            assertTrue(store.open(second.id()).archived());
            assertTrue(store.usedBytes(first) > 0);
            store.compact(first);
            assertTrue(store.integrity(first));
            store.delete(second);
            assertFalse(Files.exists(second.database()));
            assertTrue(Files.exists(first.database()));
            assertEquals(1,store.list().size());
        }
    }

    @Test void scanHistoryKeepsEverySourceWithoutOverwritingManualClassification() throws Exception {
        Path archive = fixture();
        byte[] before = Files.readAllBytes(archive);
        Project p;
        try (var store = new ProjectStore(data())) {
            p = store.create("Study", "");
            var result = new ApkScanner(archive.toString()).scan();
            long first = store.recordScan(p,archive,result);
            var entry = store.endpoints(p,"wss://","","value",true,0,10).getFirst();
            assertEquals("WSS",entry.transport());
            assertEquals(8888,entry.port());
            assertEquals("public.example.org",entry.domain());
            assertEquals(2,entry.occurrences());
            store.annotate(p,entry.id(),"CUSTOM","private annotation");
            long second = store.recordScan(p,archive,result);
            assertNotEquals(first,second);
            assertEquals(2,store.reports(p).size());
            assertFalse(store.report(p,first).contains("hidden"));
            assertEquals(2,store.summary(p).runs());
            assertEquals(1,store.summary(p).artifacts());
            assertEquals(3,store.summary(p).endpoints());
            assertEquals(3,store.endpointCount(p,"servers.xml",""));
            assertEquals(1,store.endpointCount(p,"annotation","CUSTOM"));
            assertEquals(0,store.endpointCount(p,"' OR 1=1 --",""));
            assertEquals(1,store.endpoints(p,"","","port",true,2,2).size());
            assertEquals(2,store.sources(p,entry.id(),2,10).size());
            assertTrue(store.categories(p).contains("CUSTOM"));
            assertNull(store.endpoints(p,"backup","","value",true,0,1).getFirst().port());
            assertThrows(IllegalArgumentException.class, () -> store.sources(p,entry.id(),0,1001));
        }
        try (var store = new ProjectStore(data())) {
            var entry = store.endpoints(p,"","CUSTOM","occurrences",false,0,5).getFirst();
            assertEquals("private annotation",entry.annotation());
            assertEquals(4,entry.occurrences());
            assertEquals(4,store.sources(p,entry.id(),0,10).size());
            assertArrayEquals(before, Files.readAllBytes(archive));
            store.delete(p);
            assertArrayEquals(before, Files.readAllBytes(archive));
        }
    }

    @Test void movedAndChangedArtifactsRequireAMatchingDigest() throws Exception {
        try (var store = new ProjectStore(data())) {
            var project = store.create("File","test");
            var input = fixture();
            store.recordScan(project,input,new ApkScanner(input.toString()).scan());
            var ref = store.artifacts(project).getFirst();
            assertEquals("OK",store.verify(ref));
            Path moved = Files.move(input,temp.resolve("moved.apk"));
            assertTrue(store.artifacts(project).getFirst().missing());
            assertEquals("MISSING",store.verify(ref));
            Files.writeString(input,"Different");
            assertEquals("CHANGED",store.verify(ref));
            assertThrows(IllegalArgumentException.class, () -> store.relink(project,ref.id(),input));
            store.relink(project,ref.id(),moved);
            assertEquals(moved,store.artifacts(project).getFirst().path());
            assertEquals("Different",Files.readString(input));
        }
    }

    @Test void portableSettingsExcludeUserDataAndRejectUnexpectedFields() throws Exception {
        try (var store = new ProjectStore(data())) {
            var project = store.listener(store.create("Private","a secret"),"http-listen",4321,"C:/Private");
            Path profile = temp.resolve("safe.json");
            store.exportConfig(project,profile);
            String content = Files.readString(profile);
            assertFalse(content.contains("Private"));
            assertFalse(content.contains(project.id()));
            assertFalse(content.contains("secret"));
            var imported = store.importConfig(profile,"Imported");
            assertEquals(4321,imported.port());
            assertEquals("http-listen",imported.mode());
            assertEquals("",imported.mockDir());
            assertThrows(UncheckedIOException.class, () -> store.exportConfig(project,profile));
            for (String invalid : new String[]{"{}",content + "{}", content.replace("4321","99999"),
                    content.replace("4321","\"4321\""),content.replace("4321","4321.0"),
                    content.replace("{","{\"path\":\"../file\","),
                    content.replace("{","{\"mode\":\"http-listen\",")," ".repeat(4097)}) {
                Files.writeString(profile,invalid);
                assertThrows(UncheckedIOException.class, () -> store.importConfig(profile,"Unsafe"));
            }
            assertEquals(2,store.list().size());
        }
    }

    @Test void restoringSnapshotCreatesNewIdentityAndCopiesBinaryCaptureInOneUnit() throws Exception {
        try (var store = new ProjectStore(data())) {
            var project = store.create("Original","description");
            byte[] binary = {(byte)0xfe,0,1,2};
            try (var db = store.connect(project)) {
                session(db,project);
                Database.execute(db,"INSERT INTO network_events VALUES ('test',1,1,1,'TCP','READ',4,?)",binary);
                Database.execute(db,"UPDATE sessions SET received=1, recorded=1, bytes=4, raw=1");
            }
            Path backup = temp.resolve("private.sqlite");
            store.backup(project,backup);
            byte[] before = Files.readAllBytes(backup);
            var copy = store.restore(backup,"Restored");
            assertNotEquals(project.id(),copy.id());
            assertEquals("Restored",copy.name());
            assertTrue(store.integrity(copy));
            try (var db = store.connect(copy)) {
                assertEquals(copy.id(),Database.one(db,"SELECT project_id FROM sessions", r -> r.getString(1)));
                assertEquals("INTERRUPTED",Database.one(db,"SELECT status FROM sessions", r -> r.getString(1)));
                assertArrayEquals(binary,Database.one(db,"SELECT payload FROM network_events", r -> r.getBytes(1)));
            }
            assertArrayEquals(before, Files.readAllBytes(backup));
            assertThrows(UncheckedIOException.class, () -> store.backup(project,backup));
            assertThrows(IllegalStateException.class, () -> store.delete(project));
            Files.writeString(backup,"Invalid database");
            assertThrows(IllegalStateException.class, () -> store.restore(backup,"Invalid"));
            assertEquals(2,store.list().size());
        }
    }

    private void session(java.sql.Connection db, Project p) throws SQLException {
        Database.execute(db,"""
                INSERT INTO sessions(id,project_id,name,mode,started_at,status)
                VALUES ('test',?,'example','tcp-listen',1,'ACTIVE')""",p.id());
    }

    @Test void integrityReconcilesPayloadLengthsMetadataAndAggregateCounters() throws Exception {
        try (var store = new ProjectStore(data())) {
            var p = store.create("Audit","");
            try (var db = store.connect(p)) {
                session(db,p);
                Database.execute(db,"INSERT INTO network_events VALUES ('test',1,0,1,'TCP','READ',4,zeroblob(4))");
                Database.execute(db,"INSERT INTO network_events VALUES ('test',2,0,2,'HTTP','GET',0,?)",new byte[0]);
                Database.execute(db,"UPDATE sessions SET received=2,recorded=2,bytes=4,raw=1,status='COMPLETE'");
                assertTrue(store.integrity(p));
                Database.execute(db,"UPDATE network_events SET payload=zeroblob(3) WHERE seq=1");
                assertFalse(store.integrity(p));
                Database.execute(db,"UPDATE network_events SET payload=NULL");
                assertFalse(store.integrity(p));
                Database.execute(db,"UPDATE sessions SET raw=0");
                assertTrue(store.integrity(p));
                Database.execute(db,"UPDATE sessions SET bytes=0");
                assertFalse(store.integrity(p));
                Path invalid = temp.resolve("damaged.sqlite");
                assertThrows(IllegalStateException.class, () -> store.backup(p,invalid));
                assertFalse(Files.exists(invalid));
            }
        }
    }

    @Test void quotaRejectsTheEntireEditWithoutLosingAnExistingCapture() throws Exception {
        try (var store = new ProjectStore(data())) {
            var p = store.create("Quota","description");
            try (var db = store.connect(p)) {
                session(db,p);
                int size = 17 << 20;
                Database.execute(db,"INSERT INTO network_events VALUES ('test',1,0,1,'TCP','READ',?,zeroblob(?))",size,size);
                Database.execute(db,"UPDATE sessions SET received=1,recorded=1,bytes=?,raw=1,status='COMPLETE'",size);
            }
            assertThrows(IllegalStateException.class, () -> store.update(p,"changed","","note","idea",16L << 20));
            assertEquals(p,store.open(p.id()));
            assertTrue(store.integrity(p));
            assertTrue(store.usedBytes(p) > (16L << 20));
        }
    }

    @Test void restorationRejectsUnrecognizedOrActiveSchemasBeforePublishing() throws Exception {
        try (var store = new ProjectStore(data())) {
            var p = store.create("Private","");
            Path backup = temp.resolve("private.sqlite");
            store.backup(p,backup);
            try (var db = Database.connect(backup,false)) {
                Database.execute(db,"CREATE TABLE unknown (col TEXT)");
            }
            assertThrows(IllegalStateException.class, () -> store.restore(backup,"Unsupported"));
            try (var db = Database.connect(backup,false)) {
                Database.execute(db,"DROP TABLE unknown");
                Database.execute(db,"CREATE TRIGGER unexpected AFTER UPDATE ON projects BEGIN SELECT 1; END");
            }
            assertThrows(IllegalStateException.class, () -> store.restore(backup,"Unexpected"));
            assertEquals(1,store.list().size());
            try (var staged = Files.list(store.root().resolve("tmp"))) { assertTrue(staged.findAny().isEmpty()); }
            assertEquals(p,store.open(p.id()));
        }
    }

    @Test void scanCanCommitMultipleBatchesWithoutLosingTheTail() {
        try (var store = new ProjectStore(data())) {
            var p = store.create("Example","");
            var scan = new ScanResult();
            for (int i = 0; i < 521; i++) scan.addDomains(Set.of("host" + i + ".example.org"));
            store.recordScan(p,null,scan);
            assertEquals(0,store.summary(p).artifacts());
            assertEquals(521,store.endpointCount(p,"",""));
            assertEquals(9,store.endpoints(p,"","","discovered",false,512,256).size());
            assertEquals(1,store.endpointCount(p,"host520.example.org",""));
        }
    }

    @Test void crashRecoveryRunsOnlyWhenAcquiringTheWorkspace() throws Exception {
        Project p;
        try (var store = new ProjectStore(data())) {
            p = store.create("Crash","");
            try (var db = store.connect(p)) { session(db,p); }
            try (var db = store.connect(store.open(p.id()))) {
                assertEquals("ACTIVE",Database.one(db,"SELECT status FROM sessions", r -> r.getString(1)));
            }
        }
        try (var store = new ProjectStore(data()); var db = store.connect(p)) {
            assertEquals("INTERRUPTED",Database.one(db,"SELECT status FROM sessions", r -> r.getString(1)));
        }
    }

    @Test void migratesPriorSchemaAndRejectsFutureSchemaWithoutDowngrading() throws Exception {
        String id = UUID.randomUUID().toString();
        Path dir = Files.createDirectories(data().resolve("projects").resolve(id));
        Path file = dir.resolve("project.sqlite");
        try (var db = Database.connect(file,true)) {
            Database.migrate(db,0,1);
            Database.execute(db,"""
                    INSERT INTO projects(id,name,description,created,modified,mode,port,mock_dir,quota_bytes)
                    VALUES(?,'v1','legacy',1,2,'tcp-listen',8080,'',0)""",id);
        }
        try (var store = new ProjectStore(data())) {
            Project project = store.open(id);
            assertEquals("legacy",project.description());
            assertEquals(0,store.summary(project).endpoints());
            try (var db = store.connect(project)) {
                assertEquals(Database.VERSION,Database.number(db,"PRAGMA user_version"));
                Database.execute(db,"PRAGMA user_version=999");
            }
        }
        try (var store = new ProjectStore(data())) {
            assertEquals(1,store.unavailableProjects());
            assertTrue(store.list().isEmpty());
        }
        try (var db = Database.connect(file,false)) { assertEquals(999,Database.number(db,"PRAGMA user_version")); }
    }

    @Test void rolledBackMigrationDoesNotLeavePartialTables() throws Exception {
        try (var db = Database.connect(temp.resolve("partial.sqlite"),true)) {
            Database.migrate(db,0,1);
            Database.execute(db,"CREATE TABLE findings(dummy TEXT)");
            assertThrows(SQLException.class,() -> Database.migrate(db,1,Database.VERSION));
            assertEquals(1,Database.number(db,"PRAGMA user_version"));
            assertEquals(0,Database.number(db,"SELECT count(*) FROM sqlite_schema WHERE name='artifacts'"));
        }
    }

    @Test void unsafePathsAndForeignProjectHandlesCannotTouchTheWorkspace() throws Exception {
        try (var store = new ProjectStore(data()); var other = new ProjectStore(temp.resolve("Second"))) {
            var p = store.create("Safe","");
            assertThrows(IllegalArgumentException.class, () -> store.open("../file"));
            assertThrows(IllegalArgumentException.class, () -> other.delete(p));
            var extra = Files.writeString(p.database().getParent().resolve("unrelated"),"preserve");
            assertThrows(IllegalStateException.class, () -> store.delete(p));
            assertEquals("preserve",Files.readString(extra));
            assertTrue(Files.isRegularFile(p.database()));
            assertThrows(UncheckedIOException.class, () -> store.exportConfig(p,extra.resolveSibling("extra.json")));
        }
    }
}
