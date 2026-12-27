package openthedoor.scenario;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import openthedoor.network.*;
import openthedoor.storage.*;
import static openthedoor.scenario.Scenario.*;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(25)
class ServerWorkflowTest {
    @TempDir Path temp;

    @Test void cancelDuringStartupDelayLeavesNoBoundSlot()throws Exception{
        var sample=ScenarioKit.template("PING_PONG");
        var flow=new Flow("setup","setup","main",0,List.of(
            new Block("entry","START","",0,0,Map.of()),new Block("wait","WAIT","",100,0,Map.of("ms","5000")),
            new Block("end","STOP","",200,0,Map.of())),List.of(new Edge("entry","NEXT","wait"),new Edge("wait","NEXT","end")));
        var server=new Server(sample.format(),sample.id(),sample.name(),"","Local",1,sample.listeners(),List.of(),
            List.of(flow),List.of(),sample.states(),sample.initial(),sample.terminal(),List.of(),sample.limits());
        var engine=ScenarioEngine.compile(server);
        try(var store=new ProjectStore(temp);var network=new NetworkService(store,store.create("delay",""))){
            var stop=new java.util.concurrent.CompletableFuture<Void>();
            long before=System.nanoTime();
            Thread cancel=Thread.startVirtualThread(()->{
                try{Thread.sleep(150);}catch(InterruptedException ex){Thread.currentThread().interrupt();}
                stop.complete(null);
            });
            assertThrows(java.util.concurrent.CancellationException.class,
                ()->LiveServer.start(network,engine,false,"",new char[0],stop));
            cancel.join();
            assertTrue(network.listeners().isEmpty());
            assertTrue(System.nanoTime()-before<3_000_000_000L);
        }
    }
    @Test void builtInFixtureAndFileLimitAreChecked()throws Exception{
        var fixture=ServerFiles.read(Path.of("docs/examples/orbite-server.json"));
        assertEquals("PASS",ScenarioTests.status(ScenarioTests.run(fixture,()->false)));
        var file=temp.resolve("sample.dat");
        Files.write(file,new byte[65536]);assertEquals(65536,ServerFiles.readFixture(file).length);
        Files.write(file,new byte[65537]);assertThrows(IOException.class,()->ServerFiles.readFixture(file));
        assertEquals("PASS",ScenarioTests.status(ScenarioTests.run(ScenarioKit.simple("hex","TCP",0,"PING","01 02","HEX"),()->false)));
    }
    @Test void allTemplatesAndSnapshotsMatchTheirExactGoldenVectors(){
        int checks=0;
        for(var name:ScenarioKit.templates()){
            var server=ScenarioKit.template(name);
            var copy=ServerJson.parse(ServerJson.write(server));
            assertEquals(server,copy);
            var report=ScenarioTests.run(copy,()->false);
            assertEquals("PASS",ScenarioTests.status(report),name+" "+report);
            checks+=report.size();
        }
        assertEquals(17,checks);
    }
    @Test void emptyInvalidOrCancelledSuitesAreNotSuccess(){
        var s=ScenarioKit.template("DEMO");
        assertEquals("NOT TESTED",ScenarioTests.status(ScenarioTests.run(s.withTests(List.of()),()->false)));
        assertEquals("NOT TESTED",ScenarioTests.status(ScenarioTests.run(s,()->true)));
        var faulty=new Fixture("Broken","",Map.of(),List.of(),List.of(),0);
        assertThrows(IllegalArgumentException.class,()->ScenarioEngine.compile(s.withTests(List.of(faulty))));
        assertFalse(ScenarioTests.validate(s.withTests(List.of(faulty))).isEmpty());
    }
    private static String check(Server s,Expect... expectations){
        Fixture f=s.tests().getFirst();
        var next=new Fixture(f.name(),f.state(),f.initial(),f.events(),List.of(expectations),f.maxMillis());
        return ScenarioTests.status(ScenarioTests.run(s.withTests(List.of(next)),()->false));
    }
    @Test void replyAloneIsInsufficientAndNumbersAreExact(){
        var http=ScenarioKit.simple("route","HTTP",0,"/status","{\"a\":[null],\"b\":9007199254740993}","JSON");
        assertEquals("PASS",check(http,new Expect("JSON","","{\"b\":9007199254740993,\"a\":[null]}"),
            new Expect("HTTP","","200"),new Expect("PRESENT","/a/0",""),new Expect("ABSENT","/a/1","")));
        assertEquals("FAIL",check(http,new Expect("JSON","","{\"a\":[null],\"b\":9007199254740992}")));
        assertEquals("FAIL",check(http,new Expect("HTTP","","201")));
        assertEquals("FAIL",check(ScenarioKit.template("PING_PONG"),new Expect("TEXT","","PONG")));
        assertEquals("FAIL",check(ScenarioKit.template("PING_PONG"),new Expect("HTTP","","200")));
        assertEquals("FAIL",check(ScenarioKit.template("ERRORS"),new Expect("REPLIES","","0")));
    }
    @Test void strictDocumentRejectsExtraMissingDuplicateWrongTypeAndUnboundedValues(){
        String source=ServerJson.write(ScenarioKit.template("DEMO"));
        for(String invalid:List.of("{\"exec\":true,"+source.substring(1),"{\"format\":\"x\","+source.substring(1),
                source.replaceFirst("\"version\": 1","\"version\": \"1\""),
                source.replace("\"Orbite\"","null"),source.replace("otd.scenario/1","otd.scenario/2"),
                source+"[]"," ".repeat(ServerJson.LIMIT+1),source.replace("000181","z".repeat(131073))))
            assertThrows(IllegalArgumentException.class,()->ServerJson.parse(invalid));
    }
    @Test void privateRoundTripCopiesIdentityNoOverwriteAndRefusesExtraEntries()throws Exception{
        var server=ScenarioKit.template("DEMO");
        for(String type:List.of("JSON","ZIP")){
            var path=temp.resolve("sample."+type.toLowerCase(Locale.ROOT));
            ServerFiles.write(path,type,server);
            assertEquals(server,ServerFiles.read(path));var copy=ServerFiles.copy(path);
            assertNotEquals(server.id(),copy.id());assertEquals(server.tests(),copy.tests());
            assertThrows(IOException.class,()->ServerFiles.write(path,type,ScenarioKit.template("BINARY")));
            assertEquals(server,ServerFiles.read(path));
        }
        var invalid=temp.resolve("bad.zip");
        try(var out=new ZipOutputStream(Files.newOutputStream(invalid))){
            ServerFiles.put(out,"../file",new byte[0]);ServerFiles.put(out,"server.json",new byte[0]);
        }
        assertThrows(IOException.class,()->ServerFiles.read(invalid));assertFalse(Files.exists(temp.resolve("file")));
        var md=temp.resolve("server.md");ServerFiles.write(md,"MD",server);
        assertTrue(Files.readString(md).contains("Orbite"));
    }
    @Test void profileTransferCreatesNoResponseAndDifferencesIdentifyTheChangedAction(){
        var s=ScenarioKit.template("DEMO");var copy=ScenarioKit.fromProfile(s.profiles().getFirst());
        var out=ScenarioEngine.compile(copy).session().run(s.tests().getFirst().events().getLast(),()->false);
        assertEquals("UNKNOWN",out.status());assertTrue(out.replies().isEmpty());
        var a=ScenarioKit.template("PING_PONG");var b=ScenarioKit.simple(a.name(),"TCP",0,"PING","HELLO","TEXT");
        var delta=ServerDiff.compare(a,b);
        assertTrue(delta.stream().anyMatch(x->x.path().endsWith("/SEND/value")&&x.prior().equals("PONG")&&x.next().equals("HELLO")));
        assertTrue(ServerDiff.compare(a,a.version(2)).isEmpty());
    }
    private static Socket socket(int port)throws Exception{
        var s=new Socket("127.0.0.1",port);s.setSoTimeout(3500);return s;
    }
    private static void exchange(Socket socket,ScenarioEngine.Session sim,int code,String expected)throws Exception{
        var wire=new byte[]{0,1,(byte)code};
        var out=sim.run(new Input("main","MESSAGE",wire,"","",Map.of(),Map.of(),true,0),()->false);
        assertEquals("OK",out.status());
        assertEquals(expected,HexFormat.of().formatHex(out.replies().getFirst().body()));
        socket.getOutputStream().write(wire);
        assertArrayEquals(out.replies().getFirst().body(),socket.getInputStream().readNBytes(expected.length()/2));
    }
    @Test void offlineAndTwoIndependentSocketsAgreeIncludingOrderIsolationAndClose()throws Exception{
        try(var store=new ProjectStore(temp)){
            var project=store.create("local","");
            var db=new ServerStore(store,project);var server=db.create(ScenarioKit.template("DEMO"));
            var engine=ScenarioEngine.compile(server);var first=engine.session();var second=engine.session();
            assertEquals("PASS",ServerRuntime.test(db,server,()->false).status());
            try(var network=new NetworkService(store,project);
                var app=new ServerRuntime(db,server,network,false,false,"",new char[0])){
                int port=network.listener(app.live().listeners().get("main")).port();
                try(var a=socket(port);var b=socket(port)){
                    exchange(a,first,1,"000181");exchange(b,second,1,"000181");
                    exchange(a,first,2,"000182");exchange(b,second,2,"000182");
                    exchange(a,first,3,"00058300000001");exchange(b,second,4,"00058300000000");
                    exchange(a,first,4,"00058300000001");
                    exchange(a,first,5,"000184");assertEquals(-1,a.getInputStream().read());
                    exchange(b,second,5,"000184");assertEquals(-1,b.getInputStream().read());
                }
            }
            assertEquals(2,db.history(server.id()).size());
            assertTrue(db.history(server.id()).getFirst().note().contains("Orbite"));
            assertTrue(store.integrity(project));
        }
    }
    @Test void runtimePersistenceRequiresConsentAndSurvivesOnlyUnderCorrectServer()throws Exception{
        try(var store=new ProjectStore(temp)){
            var p=store.create("private","");
            var db=new ServerStore(store,p);
            var s=db.create(ServerJson.parse(ServerJson.write(ScenarioKit.template("DEMO")).replace("\"SESSION\"","\"PERSISTENT\"")));
            try(var network=new NetworkService(store,p)){
                for(boolean enabled:List.of(false,true,true)){
                    boolean prior=!db.items(s.id()).isEmpty();
                    try(var app=new ServerRuntime(db,s,network,false,enabled,"",new char[0]);
                        var client=socket(network.listener(app.live().listeners().get("main")).port())){
                        var local=ScenarioEngine.compile(s);
                        if(prior)local.restore(Map.of("count","1"));
                        var sim=local.session();
                        exchange(client,sim,1,"000181");exchange(client,sim,2,"000182");
                        exchange(client,sim,3,prior?"00058300000002":"00058300000001");
                    }
                    assertEquals(enabled,!db.items(s.id()).isEmpty());
                }
            }
            assertEquals("2",db.items(s.id()).getFirst().value());
            assertTrue(db.items(db.create(ScenarioKit.template("DEMO")).id()).isEmpty());
        }
    }
}
