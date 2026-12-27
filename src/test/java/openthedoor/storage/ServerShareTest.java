package openthedoor.storage;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import com.google.gson.*;
import openthedoor.scenario.ScenarioKit;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static java.nio.charset.StandardCharsets.UTF_8;
import static openthedoor.scenario.Scenario.*;
import static org.junit.jupiter.api.Assertions.*;

class ServerShareTest {
    @TempDir Path temp;
    private static final String SECRET="PrivateMarker379";

    private Map<String,JsonElement> inspect(Path path,String... excluded)throws Exception{
        var all=new HashMap<String,JsonElement>();
        try(var zip=new ZipFile(path.toFile())){
            assertEquals(75,zip.size());
            assertNotNull(zip.getEntry("SERVER_LIMITATIONS.md"));
            for(var entry:Collections.list(zip.entries())){
                String content=new String(zip.getInputStream(entry).readAllBytes(),UTF_8);
                for(String marker:excluded)assertFalse(content.contains(marker),entry.getName()+" leaked "+marker);
                if(entry.getName().endsWith(".json")){
                    assertNull(all.put(entry.getName().replace(".json",""),JsonParser.parseString(content)));
                }
            }
        }
        for(String file:List.of("SERVER_INVENTORY","SERVER_DEFINITIONS","SCENARIO_DEFINITIONS","SCENARIO_GRAPHS",
                "STATE_MACHINES","VARIABLE_DEFINITIONS","SCENARIO_VALIDATION","SCENARIO_TEST_RESULTS",
                "SERVER_RUNTIME_SUMMARY","SCENARIO_VERSION_DIFF"))assertTrue(all.get(file).isJsonArray());
        assertEquals("openthedoor.codex/8",all.get("MANIFEST").getAsJsonObject().get("schema").getAsString());
        assertEquals("otd.scenario/1",all.get("SERVER_EXPORT_MANIFEST").getAsJsonObject().get("format").getAsString());
        return all;
    }

    private static JsonObject row(Map<String,JsonElement> all,String key,int n){
        return all.get(key).getAsJsonArray().get(n).getAsJsonObject();
    }

    private static Server draft(Server s){
        var input=new Input(SECRET,SECRET,SECRET.getBytes(UTF_8),"GET","/"+SECRET,Map.of(SECRET,SECRET),
                Map.of("Cookie",SECRET),false,1);
        var fixture=new Fixture(SECRET,SECRET,Map.of(SECRET,SECRET),List.of(input),List.of(new Expect(SECRET,SECRET,SECRET)),20);
        var bad=new Block(SECRET,SECRET,SECRET,20,30,Map.of(SECRET,SECRET,"state",SECRET,"value",SECRET));
        var send=new Block("send","SEND",SECRET,40,50,Map.of("format",SECRET,"message",SECRET,"value",SECRET,"field."+SECRET,SECRET));
        var flow=new Flow(SECRET,SECRET,SECRET,1,List.of(bad,send),List.of(new Edge(SECRET,SECRET,"send")));
        var e=s.listeners().getFirst();
        var endpoint=new Endpoint(SECRET,SECRET,SECRET,1,"/"+SECRET,1,e.profile(),e.revision(),e.framing());
        return new Server(FORMAT,s.id(),SECRET,SECRET,SECRET,s.version(),List.of(endpoint),s.profiles(),List.of(flow),
                List.of(new Variable(SECRET,SECRET,SECRET,SECRET)),List.of(SECRET),SECRET,List.of(SECRET),List.of(fixture),s.limits());
    }

    @Test void allEntriesRedactHostileDraftAndExecutionDataAndKeepLabJoins()throws Exception{
        try(var store=new ProjectStore(temp.resolve("root"))){
            var project=store.create(SECRET,SECRET);
            var db=new ServerStore(store,project);
            var server=db.create(ScenarioKit.template("DEMO"));
            var profile=new LabStore(store,project).create(server.profiles().getFirst(),List.of());
            db.save(draft(server));
            db.persist(server.id(),Map.of(SECRET,SECRET));
            db.put(server.id(),new Item(SECRET,SECRET,"STRING",SECRET));
            var outcomes=new ArrayList<Result>();
            for(String status:List.of("PASS","FAIL","NOT TESTED"))outcomes.add(new Result(SECRET,status,19,SECRET,SECRET,SECRET));
            db.record(new Run(0,server.id(),1,1,"TEST","FAIL",SECRET,outcomes));
            db.record(new Run(0,server.id(),1,2,"LIVE","STOPPED",SECRET,List.of()),Map.of("sent",0L,"received",2L));
            db.archive(server.id(),true);
            Path file=temp.resolve("v8.zip");
            ShareArchive.codexV8(store,project,file);
            var bytes=SECRET.getBytes(UTF_8);
            var all=inspect(file,SECRET,server.id(),profile.id(),project.id(),profile.name(),
                    Base64.getEncoder().encodeToString(bytes),HexFormat.of().formatHex(bytes));
            var manifest=all.get("SERVER_EXPORT_MANIFEST").getAsJsonObject();
            for(String field:List.of("servers","passed","failed","not_tested"))assertEquals(1,manifest.get(field).getAsInt());
            assertEquals(2,manifest.get("versions").getAsInt());
            assertEquals(2,manifest.get("runs").getAsInt());
            var rev=manifest.getAsJsonArray("revisions");
            assertEquals("PASS",rev.get(0).getAsJsonObject().get("validation").getAsString());
            assertEquals("FAIL",rev.get(1).getAsJsonObject().get("validation").getAsString());
            var inventory=row(all,"SERVER_INVENTORY",0);
            assertTrue(inventory.get("archived").getAsBoolean());
            assertEquals(2,inventory.get("simulation_items").getAsInt());
            assertEquals(inventory.get("server"),row(all,"SERVER_DEFINITIONS",0).get("server"));
            var binding=row(all,"SERVER_DEFINITIONS",0).getAsJsonArray("listeners").get(0).getAsJsonObject();
            assertEquals(binding.get("profile"),row(all,"PROTOCOL_PROFILES",0).get("profile"));
            var graph=row(all,"SCENARIO_GRAPHS",0);
            var flow=row(all,"SCENARIO_DEFINITIONS",0);
            assertEquals(binding.get("listener"),flow.get("listener"));
            assertEquals(flow.get("scenario"),graph.get("scenario"));
            var root=graph.getAsJsonArray("nodes").get(0).getAsJsonObject();
            assertEquals(root.get("node"),graph.getAsJsonArray("edges").get(0).getAsJsonObject().get("from"));
            assertEquals(root.get("message"),row(all,"MESSAGE_STRUCTURES",0).get("message"));
            assertTrue(row(all,"SCENARIO_VERSION_DIFF",0).get("states_changed").getAsBoolean());
            assertEquals(3,all.get("SCENARIO_TEST_RESULTS").getAsJsonArray().size());
            assertEquals(row(all,"SERVER_RUNTIME_SUMMARY",0).get("run"),row(all,"SCENARIO_TEST_RESULTS",0).get("run"));
            var live=row(all,"SERVER_RUNTIME_SUMMARY",1);
            assertTrue(live.get("rejected").isJsonNull());
            assertEquals(0,live.get("sent").getAsInt());
            assertEquals(2,live.get("received").getAsInt());
            Path second=temp.resolve("another.zip");
            ShareArchive.codexV8(store,project,second);
            assertNotEquals(inventory.get("server"),row(inspect(second,SECRET),"SERVER_INVENTORY",0).get("server"));
            assertThrows(IOException.class,()->ShareArchive.codexV8(store,project,file));
            assertThrows(IOException.class,()->ShareArchive.codexV8(store,project,temp.resolve("wrong.json")));
        }
    }

    @Test void conditionAndResponseChangesAreTraceableWithoutDisclosingLiterals()throws Exception{
        try(var store=new ProjectStore(temp.resolve("root"))){
            var project=store.create("Diff","");
            var db=new ServerStore(store,project);
            var first=db.create(ScenarioKit.template("PING_PONG"));
            db.save(ScenarioKit.simple("x","TCP",0,SECRET,SECRET,"TEXT").identity(first.id(),"y"));
            var target=temp.resolve("diff.zip");
            ShareArchive.codexV8(store,project,target);
            var all=inspect(target,SECRET,first.id(),"PING","PONG");
            var changes=row(all,"SCENARIO_VERSION_DIFF",0).getAsJsonObject("node_changes");
            var nodes=row(all,"SCENARIO_GRAPHS",1).getAsJsonArray("nodes");
            assertEquals(2,changes.size());
            for(var item:nodes){
                var b=item.getAsJsonObject();
                String kind=b.get("kind").getAsString();
                if(kind.equals("IF")||kind.equals("SEND")){
                    var fields=changes.getAsJsonArray(b.get("node").getAsString());
                    assertTrue(fields.contains(new JsonPrimitive(kind.equals("IF")?"CONDITION":"RESPONSE")));
                }
            }
        }
    }

    @Test void sameOutputContractForEmptyProjectsAndCorruptionLeavesNoPartialZip()throws Exception{
        try(var store=new ProjectStore(temp.resolve("root"))){
            var project=store.create(SECRET,"");
            var file=temp.resolve("empty.zip");
            ShareArchive.codexV8(store,project,file);
            assertEquals(0,inspect(file,SECRET).get("SERVER_INVENTORY").getAsJsonArray().size());
            new ServerStore(store,project).create(ScenarioKit.template("TCP_ECHO"));
            try(var sql=store.connect(project)){
                Database.execute(sql,"UPDATE server_versions SET digest=zeroblob(32)");
            }
            Path broken=temp.resolve("broken.zip");
            assertThrows(IllegalArgumentException.class,()->ShareArchive.codexV8(store,project,broken));
            assertFalse(Files.exists(broken));
            try(var files=Files.list(temp)){assertFalse(files.anyMatch(p->p.toString().endsWith(".partial")));}
        }
    }
}
