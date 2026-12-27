package openthedoor.storage;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import openthedoor.lab.LabService;
import openthedoor.lab.LabWorkbench;
import openthedoor.lab.Protocol.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static openthedoor.storage.Database.*;

class LabStoreTest {
    @TempDir Path temp;
    private ProjectStore store;
    private Project project;
    private LabService service;
    private LabStore lab;
    @BeforeEach void open(){
        store=new ProjectStore(temp.resolve("workspace"));
        project=store.create("Lab","Test");
        service=new LabService(store,project);
        lab=service.db;
    }
    @AfterEach void close(){store.close();}

    @Test void revisionsAndBindingsSurviveRestoreWithoutLinkingProjects(){
        var v1=lab.save(LabService.demo());
        var v2=lab.save(LabService.second(v1));
        assertEquals(2,v2.version());
        assertEquals(List.of(v2,v1),lab.versions(v1.id()));
        assertEquals(List.of(v2),lab.profiles(false));
        assertEquals(v1,lab.get(v1.id(),1));
        assertThrows(IllegalArgumentException.class,()->lab.save(v1));
        assertThrows(IllegalArgumentException.class,()->lab.create(v1,List.of()));
        var other=new LabStore(store,store.create("Other",""));
        assertTrue(other.profiles(false).isEmpty());
        assertThrows(IllegalStateException.class,()->other.get(v1.id(),1));
        var b=new Binding("PROJECT",project.id(),v1.id(),1);
        lab.bind(b);
        lab.bind(new Binding("SESSION","sample",v2.id(),2));
        assertThrows(IllegalStateException.class,()->lab.bind(new Binding("PROJECT",project.id(),v1.id(),3)));
        assertEquals(List.of(b,new Binding("SESSION","sample",v2.id(),2)),lab.bindings());
        lab.unbind("SESSION","sample");
        var backup=temp.resolve("old.sqlite");
        store.backup(project,backup);
        var copy=store.restore(backup,"Copy");
        var restored=new LabStore(store,copy);
        assertEquals(List.of(new Binding("PROJECT",copy.id(),v1.id(),1)),restored.bindings());
        lab.archive(v1.id(),true);
        assertTrue(lab.bindings().isEmpty());
        assertThrows(IllegalArgumentException.class,()->lab.save(v2));
        assertEquals(List.of(v2),lab.profiles(true));
        assertEquals(List.of(v2),restored.profiles(false));
        lab.archive(v1.id(),false);
        assertEquals(3,lab.save(v2).version());
        assertTrue(store.integrity(copy));
    }

    @Test void simultaneousStaleChangesHaveExactlyOneWinner()throws Exception{
        var v1=lab.save(LabService.demo());
        try(var pool=Executors.newFixedThreadPool(2)){
            Callable<Boolean> save=()->{
                try {lab.save(LabService.second(v1));return true;}
                catch(IllegalArgumentException stale){
                    assertEquals("LAB_STALE",stale.getMessage());
                    return false;
                }
            };
            var jobs=pool.invokeAll(List.of(save,save));
            assertNotEquals(jobs.getFirst().get(),jobs.getLast().get());
        }
        assertEquals(2,lab.versions(v1.id()).size());
    }

    private static Sample sample(byte[] bytes){
        return new Sample(0,"Sample","DEVELOPMENT","Lab","BOTH",-1,"COMPLETE",null,bytes);
    }
    @Test void invalidBatchAndQuotaNeverLeavePartialRows(){
        var p=LabService.demo();
        assertThrows(IllegalArgumentException.class,()->lab.create(p,List.of(sample(new byte[0]),sample(new byte[1048577]))));
        assertTrue(lab.profiles(false).isEmpty());
        lab.save(p);
        var valid=sample(new byte[1048576]);
        assertThrows(IllegalArgumentException.class,()->lab.addAll(p.id(),Collections.nCopies(17,valid)));
        assertTrue(lab.samples(p.id()).isEmpty());
        assertThrows(IllegalArgumentException.class,()->lab.addAll(p.id(),Collections.nCopies(257,sample(new byte[1]))));
        project=store.update(project,"Quota","","","",16L<<20);
        assertThrows(IllegalStateException.class,()->lab.addAll(p.id(),Collections.nCopies(16,valid)));
        assertTrue(lab.samples(p.id()).isEmpty());
        assertTrue(store.integrity(project));
    }

    @Test void historicalSampleRetirementAndDeletionRespectOriginalEvidence()throws Exception{
        var inspection=new InspectionService(store,project);
        var source=inspection.demo();
        var e=inspection.entry(source,1);
        var range=new InspectionService.Slice(source,1,e.flow(),e.reverse(),false,0,4);
        var p=lab.save(LabService.blank());
        var sample=lab.add(p.id(),service.selection(range,()->false));
        var unused=lab.add(p.id(),sample(new byte[]{1,2,3}));
        var work=new LabWorkbench(service);
        var r=work.run(p,0,List.of(sample),"Observation","Lab",()->false,n->{}).report();
        assertEquals(r,lab.history(p.id()).getFirst());
        assertEquals(r.decision(),lab.decision(p.id(),1));
        assertEquals("UNKNOWN",lab.decision(p.id(),2));
        lab.remove(p.id(),unused.id());
        lab.remove(p.id(),sample.id());
        assertTrue(lab.samples(p.id()).isEmpty());
        assertEquals(List.of(sample),lab.archivedSamples(p.id()));
        var replay=work.replay(r,1,()->false,n->{}).report();
        assertEquals(r.outcomes(),replay.outcomes());
        assertEquals(List.of(r),lab.history(p.id(),replay.id()));
        var target=new Binding("PROJECT",project.id(),p.id(),p.version());
        lab.bind(target);
        var copy=temp.resolve("archive.sqlite");
        store.backup(project,copy);
        var restored=new LabStore(store,store.restore(copy,"Prior"));
        lab.delete(p.id());
        assertEquals(List.of(replay,r),restored.history(p.id()));
        assertTrue(lab.history(p.id()).isEmpty());
        assertTrue(lab.bindings().isEmpty());
        assertTrue(lab.archivedSamples(p.id()).isEmpty());
        assertTrue(lab.versions(p.id()).isEmpty());
        assertArrayEquals(inspection.bytes(range,()->false),new InspectionBook(inspection).verify(sample.anchor(),()->false));
        assertTrue(store.integrity(project));
    }

    @Test void reportOwnershipAndProofFailuresRollbackAllRows(){
        var a=lab.save(LabService.blank());
        var b=lab.save(LabService.blank());
        var fixture=sample(new byte[]{42});
        var first=lab.add(a.id(),fixture);
        var second=lab.add(b.id(),fixture);
        var proof=InspectionService.proof(fixture.fixture());
        var output=new Outcome(first.id(),"SUCCESS",1,0,0,0,0,0,proof,"");
        for(var bad:List.of(
            new Outcome(second.id(),"SUCCESS",1,0,0,0,0,0,proof,""),
            new Outcome(first.id(),"SUCCESS",1,0,0,0,0,0,"Changed",""),
            new Outcome(first.id(),"SUCCESS",1,0,0,0,0,0,proof,"x".repeat(65537)))){
            var r=new Report(0,a.id(),1,0,0,"lab/1.0","POSSIBLE","","","",List.of(output,bad),"");
            assertThrows(IllegalArgumentException.class,()->lab.record(r));
            assertTrue(lab.history(a.id()).isEmpty());
        }
        var good=new Report(0,a.id(),1,0,0,"lab/1.0","POSSIBLE","","","",List.of(output),"");
        lab.record(good);
        store.write(project,c->execute(c,"UPDATE lab_samples SET fixture=x'ff' WHERE id=?",first.id()));
        assertThrows(IllegalArgumentException.class,()->lab.samples(a.id()));
        assertFalse(store.integrity(project));
        store.write(project,c->execute(c,"UPDATE lab_samples SET fixture=x'2a' WHERE id=?",first.id()));
        assertTrue(store.integrity(project));
        store.write(project,c->execute(c,"DELETE FROM lab_outcomes"));
        assertFalse(store.integrity(project));
        var broken=temp.resolve("broken.sqlite");
        assertThrows(IllegalStateException.class,()->store.backup(project,broken));
        assertFalse(Files.exists(broken));
    }

    @Test void previousSchemaBackupIsRequiredAndMigrationIsAtomic()throws Exception{
        var pre=temp.resolve("previous.sqlite");
        try(var db=connect(pre,true)){
            migrate(db,0,8);
            execute(db,"INSERT INTO projects VALUES(?,?,?,?,?,?,?,?,?,?)",UUID.randomUUID().toString(),"Old","",0,0,0,
                    "tcp-listen",8080,"",0);
            assertThrows(java.sql.SQLException.class,()->initialise(db,false,temp.resolve("absent/backup.sqlite")));
            assertEquals(8,number(db,"PRAGMA user_version"));
            assertEquals(0,number(db,"SELECT count(*) FROM sqlite_schema WHERE name LIKE 'lab_%'"));
            execute(db,"CREATE TABLE lab_bindings(id INTEGER)");
            assertThrows(java.sql.SQLException.class,()->initialise(db,false,temp.resolve("pre.sqlite")));
            assertEquals(8,number(db,"PRAGMA user_version"));
            assertEquals(1,number(db,"SELECT count(*) FROM sqlite_schema WHERE name LIKE 'lab_%'"));
            assertTrue(Files.isRegularFile(temp.resolve("pre.sqlite")));
        }
    }
}
