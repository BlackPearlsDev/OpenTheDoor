package openthedoor.storage;

import java.nio.file.*;
import java.util.*;
import openthedoor.scenario.ScenarioKit;
import openthedoor.scenario.ServerJson;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static openthedoor.scenario.Scenario.*;
import static org.junit.jupiter.api.Assertions.*;

class ServerStoreTest {
    @TempDir Path temp;
    ProjectStore store;
    Project project;
    ServerStore db;
    Server server;
    String id;

    @BeforeEach void init(){
        store=new ProjectStore(temp.resolve("root"));
        project=store.create("Server test","");
        db=new ServerStore(store,project);
        server=db.create(ScenarioKit.template("DEMO"));
        id=server.id();
    }
    @AfterEach void close(){store.close();}

    Run trial(){
        return new Run(0,id,1,1,"TEST","PASS","local",List.of(new Result("fixture","PASS",12,"expected","result","")));
    }

    @Test void revisionsAreOptimisticAndRestorationPreservesEarlierReports(){
        assertEquals(server,db.get(id,1));
        assertTrue(db.created(id,1)>0);
        assertThrows(IllegalArgumentException.class,()->db.create(server));
        var run=db.record(trial());
        var second=db.save(server.withTests(List.of()));
        assertEquals(2,second.version());
        assertTrue(db.saved(server));
        assertTrue(db.saved(second));
        assertFalse(db.saved(second.version(1)));
        assertFalse(db.saved(second.version(3)));
        assertThrows(IllegalArgumentException.class,()->db.save(server));
        var third=db.restore(id,1);
        assertEquals(server.version(3),third);
        assertEquals(List.of(third,second,server),db.versions(id));
        assertEquals(List.of(run),db.history(id));
        assertTrue(db.history(id,1).isEmpty());
        assertThrows(IllegalStateException.class,()->db.record(new Run(0,id,4,0,"TEST","PASS","",List.of())));
        assertEquals(List.of(run),db.history(id));
        assertTrue(store.integrity(project));
    }

    @Test void collectionIsolationReservedRuntimeAtomicReplacementAndReset(){
        var other=new ServerStore(store,store.create("Other",""));
        other.create(server);
        var second=db.create(ScenarioKit.template("STATES"));
        var item=new Item("'; DROP TABLE servers;--","../local","INTEGER","12");
        db.put(id,item);
        assertEquals(List.of(item),db.items(id));
        assertTrue(other.items(id).isEmpty());
        assertTrue(db.items(second.id()).isEmpty());
        db.put(id,new Item(item.collection(),item.key(),"STRING","replaced"));
        assertEquals("replaced",db.items(id).getFirst().value());
        db.remove(id,item.collection(),item.key());
        db.persist(id,Map.of("left","one","right","two"));
        db.persist(id,Map.of("left","three"));
        var snapshot=List.of(new Item("_runtime","left","STRING","three"));
        assertEquals(snapshot,db.items(id));
        assertThrows(IllegalArgumentException.class,()->db.put(id,snapshot.getFirst()));
        assertThrows(IllegalArgumentException.class,()->db.remove(id,"_runtime","left"));
        assertThrows(IllegalArgumentException.class,()->db.persist(id,Map.of("left","new","right","é".repeat(131073))));
        assertEquals(snapshot,db.items(id));
        db.record(trial());
        db.reset(id);
        assertTrue(db.items(id).isEmpty());
        assertEquals(1,db.history(id).size());
        assertEquals(server,db.get(id,1));
    }

    @Test void simulationVolumeAndProjectQuotaRollBackTheWholeOperation()throws Exception{
        db.persist(id,Map.of("left","one"));
        var oversized=new TreeMap<String,String>();
        for(int i=0;i<33;i++)oversized.put("key"+i,"x".repeat(262144));
        assertThrows(IllegalArgumentException.class,()->db.persist(id,oversized));
        assertEquals("one",db.items(id).getFirst().value());
        // Fault injection simulates a project already over quota during the post-write check.
        try(var sql=store.connect(project)){Database.execute(sql,"UPDATE projects SET quota_bytes=1");}
        try{
            assertThrows(IllegalStateException.class,()->db.save(server));
            assertThrows(IllegalStateException.class,()->db.persist(id,Map.of("left","changed")));
            assertThrows(IllegalStateException.class,()->db.record(trial()));
        }finally{
            try(var sql=store.connect(project)){Database.execute(sql,"UPDATE projects SET quota_bytes=?",project.quotaBytes());}
        }
        assertEquals("one",db.items(id).getFirst().value());
        assertTrue(db.history(id).isEmpty());
        assertEquals(List.of(server),db.versions(id));
        assertTrue(store.integrity(project));
    }

    @Test void archivedRowsReadOnlyDeleteCascadesAndBackupRestores(){
        var run=db.record(trial());
        db.persist(id,Map.of("x","7"));
        db.archive(id,true);
        assertFalse(db.saved(server));
        assertEquals(List.of(server),db.servers(true));
        assertTrue(db.servers(false).isEmpty());
        assertThrows(IllegalArgumentException.class,()->db.save(server));
        assertThrows(IllegalArgumentException.class,()->db.reset(id));
        assertThrows(IllegalArgumentException.class,()->db.record(trial()));
        var backup=temp.resolve("private.sqlite");
        store.backup(project,backup);
        db.archive(id,false);
        db.delete(id);
        assertTrue(db.items(id).isEmpty());
        assertTrue(db.history(id).isEmpty());
        assertTrue(db.versions(id).isEmpty());
        assertTrue(store.integrity(project));
        var restored=store.restore(backup,"Restored");
        var copy=new ServerStore(store,restored);
        assertEquals(List.of(server),copy.servers(true));
        assertEquals(List.of(run),copy.history(id));
        assertEquals("7",copy.items(id).getFirst().value());
        assertTrue(store.integrity(restored));
    }

    @Test void digestTamperBlocksReadIntegrityAndBackup()throws Exception{
        try(var sql=store.connect(project)){
            Database.execute(sql,"UPDATE server_versions SET definition=?",ServerJson.write(server.withTests(List.of())));
        }
        assertFalse(store.integrity(project));
        assertThrows(IllegalArgumentException.class,()->db.get(id,1));
        var target=temp.resolve("corrupt.sqlite");
        assertThrows(IllegalStateException.class,()->store.backup(project,target));
        assertFalse(Files.exists(target));
    }

    @Test void failedResultRowCannotLeaveAHalfWrittenRun()throws Exception{
        Result valid=trial().results().getFirst();
        var invalid=new Result("bad","bogus",1,"","","");
        var bad=new Run(0,id,1,1,"TEST","FAIL","",List.of(valid,invalid));
        db.persist(id,Map.of("left","one"));
        assertThrows(IllegalStateException.class,()->db.record(bad,Map.of(),Map.of("left","two")));
        assertEquals("one",db.items(id).getFirst().value());
        assertTrue(db.history(id).isEmpty());
        try(var sql=store.connect(project)){
            assertEquals(0,Database.number(sql,"SELECT count(*) FROM server_results"));
        }
        assertThrows(IllegalArgumentException.class,()->db.record(trial(),Map.of("received",-1L)));
        assertThrows(IllegalArgumentException.class,()->db.record(trial(),Map.of("private",1L)));
        db.record(trial(),Map.of(),Map.of());
        assertTrue(db.items(id).isEmpty());
        assertTrue(store.integrity(project));
    }
}
