package openthedoor.scenario;

import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import openthedoor.lab.LabService;
import openthedoor.lab.Protocol;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static java.nio.charset.StandardCharsets.UTF_8;
import static openthedoor.scenario.Scenario.*;
import static org.junit.jupiter.api.Assertions.*;

/** Synthetic protocol and graph corpus. No user payloads, database or sockets. */
@Timeout(20)
class ScenarioEngineTest {
    private static Block node(String id,String kind,String... args) {
        var p=new HashMap<String,String>();
        for (int i=0;i<args.length;i+=2) p.put(args[i],args[i+1]);
        return new Block(id,kind,id,0,0,p);
    }

    private static Flow chain(String key,int priority,Block... blocks) {
        var edges=new ArrayList<Edge>();
        for (int i=1;i<blocks.length;i++) edges.add(new Edge(blocks[i-1].id(),"NEXT",blocks[i].id()));
        return new Flow(key,key,"main",priority,List.of(blocks),edges);
    }

    private static Server model(Server base,List<Flow> flows,Variable... vars) {
        return new Server(FORMAT,base.id(),"Synthetic","","",1,base.listeners(),base.profiles(),
                flows,List.of(vars),base.states(),base.initial(),base.terminal(),List.of(),Limits.defaults());
    }
    private static Server udp(Flow... flows) {
        return model(ScenarioKit.template("UDP_ECHO"),List.of(flows));
    }
    private static Block root() {return node("in","MESSAGE");}
    private static Block stop() {return node("end","STOP");}
    private static Block send(String value) {return node("out","SEND","format","TEXT","value",value);}
    private static Input input(String text) {
        return new Input("main","UDP",text.getBytes(UTF_8),"","",Map.of(),Map.of(),false,30);
    }
    private static Input wire(String hex) {
        return new Input("main","MESSAGE",HexFormat.of().parseHex(hex),"","",Map.of(),Map.of(),true,30);
    }
    private static String body(Output output) {return new String(output.replies().getFirst().body(),UTF_8);}
    private static void invalid(Server model,String code) {
        List<Problem> issues=ScenarioEngine.validate(model);
        assertTrue(issues.stream().anyMatch(x->x.code().equals(code) && x.severity().equals("ERROR")),issues.toString());
        assertThrows(IllegalArgumentException.class,()->ScenarioEngine.compile(model));
    }

    @Test void priorityNormalizedAcrossGenericAndTransportRoots() {
        var any=chain("any",0,root(),send("A"),stop());
        var first=chain("first",0,node("udp","UDP","state","CONNECTED"),send("B"),stop());
        invalid(udp(any,first),"AMBIGUOUS");
        var specific=new Flow(first.id(),"","main",1,first.nodes(),first.edges());
        var engine=ScenarioEngine.compile(udp(any,specific));
        assertEquals("B",body(engine.session().run(input("hello"),()->false)));
        assertEquals("A",body(engine.session("ACTIVE",Map.of()).run(input("hello"),()->false)));
        var closed=engine.session("CLOSED",Map.of()).run(input("hello"),()->false);
        assertEquals("UNKNOWN",closed.status());
        assertTrue(closed.replies().isEmpty());
    }

    @Test void invalidGraphAndReferencesBlockStart() {
        invalid(udp(chain("test",0,root(),node("go","STATE","name","BROKEN"),stop())),"STATE");
        invalid(udp(chain("test",0,root(),node("x","STATE","name","CLOSED"),node("y","STATE","name","READY"),stop())),"STATE");
        invalid(udp(chain("test",0,root(),send("${var.nope}"),stop())),"REFERENCE");
        invalid(udp(chain("test",0,root(),send("${text"),stop())),"TEMPLATE");
        invalid(udp(chain("test",0,root(),node("exec","SCRIPT"),stop())),"KIND");
        invalid(udp(chain("test",0,root(),node("next","POINT","command","none"),stop())),"PARAM");
        invalid(udp(chain("test",0,root(),send("x"))),"EXIT");
        invalid(udp(chain("test",0,root(),node("delay","WAIT","ms","5001"),stop())),"LIMIT");
        invalid(udp(chain("test",0,node("start","TIMEOUT"),send("x"),stop())),"TRANSPORT");
        invalid(udp(chain("test",0,root(),node("bad","SEND","format","JSON","value","{"),stop())),"RESPONSE");
        invalid(udp(chain("test",0,root(),node("bad","SEND","format","HEX","value","ABC"),stop())),"RESPONSE");
        invalid(udp(new Flow("f","f","main",0,List.of(root(),stop(),send("x")),List.of(new Edge("in","NEXT","end")))),"UNREACHABLE");
        invalid(udp(new Flow("f","f","main",0,List.of(root(),send("x")),
                List.of(new Edge("in","NEXT","out"),new Edge("out","NEXT","out")))),"CYCLE");
        invalid(udp(new Flow("f","f","main",0,List.of(root(),stop()),List.of(new Edge("in","NEXT","nope")))),"EDGE");
    }

    @Test void debuggerPreviewAndStaleOrCancelledCursorsNeverMutate() {
        var model=udp(chain("f",0,root(),node("set","STATE","name","READY"),node("wait","WAIT","ms","5"),
                send("${state} ${size}"),node("log","LOG","value","${state}"),stop()));
        var session=ScenarioEngine.compile(model).session();
        var cancel=new AtomicBoolean();
        var cursor=session.begin(input("é"),cancel::get);
        assertEquals("f",cursor.flow());
        assertEquals("in",cursor.current());
        for (int i=0;i<4;i++) cursor.step();
        assertEquals("RUNNING",cursor.snapshot().status());
        assertEquals("READY 2",body(cursor.snapshot()));
        assertEquals(35,cursor.snapshot().trace().getLast().at());
        assertEquals("CONNECTED",session.state());
        cancel.set(true);
        cursor.step();
        assertTrue(cursor.done());
        assertEquals("CANCELLED",cursor.snapshot().error());
        assertTrue(cursor.snapshot().replies().isEmpty());
        assertEquals("CONNECTED",session.state());
        var stale=session.begin(input("old"),()->false);
        var ok=session.run(input("new"),()->false);
        assertEquals("READY",session.state());
        assertEquals(5,ok.replies().getFirst().delay());
        assertEquals("READY",ok.trace().get(4).note());
        while (!stale.done()) stale.step();
        assertEquals("STALE",stale.snapshot().error());
        assertTrue(stale.snapshot().replies().isEmpty());
    }

    @Test void concurrentSessionsShareOnlyExplicitScopes() throws Exception {
        Flow flow=chain("f",0,root(),node("a","ADD","name","temp","value","1"),
                node("b","ADD","name","local","value","1"),node("c","ADD","name","global","value","1"),
                node("d","ADD","name","saved","value","-0.01"),send("${var.temp} ${var.local}"),stop());
        Server s=model(ScenarioKit.template("UDP_ECHO"),List.of(flow),
                new Variable("temp","MESSAGE","INTEGER","0"),new Variable("local","SESSION","INTEGER","0"),
                new Variable("global","GLOBAL","INTEGER","0"),new Variable("saved","PERSISTENT","DECIMAL","0"));
        var engine=ScenarioEngine.compile(s);
        try (var pool=Executors.newFixedThreadPool(8)) {
            var tasks=new ArrayList<java.util.concurrent.Future<?>>();
            for (int worker=0;worker<8;worker++) tasks.add(pool.submit(()->{
                var session=engine.session();
                for (int i=1;i<=100;i++) assertEquals("1 "+i,body(session.run(input("x"),()->false)));
                assertFalse(session.values().containsKey("temp"));
            }));
            for (var task:tasks) task.get(10,TimeUnit.SECONDS);
        }
        assertEquals("800",engine.session().values().get("global"));
        assertEquals("0",engine.session().values().get("local"));
        assertEquals(Map.of("saved","-8"),engine.persistent());
        var restarted=ScenarioEngine.compile(s);
        assertEquals("0",restarted.session().values().get("global"));
        restarted.restore(engine.persistent());
        assertThrows(IllegalArgumentException.class,()->restarted.restore(Map.of("global","1")));
        assertThrows(IllegalArgumentException.class,()->restarted.restore(Map.of("saved","1E999999")));
        assertEquals(engine.persistent(),restarted.persistent());
    }

    @Test void closedTypesAndAtomicRollbackAfterFailedEncoding() {
        var model=model(ScenarioKit.template("UDP_ECHO"),List.of(chain("f",0,root(),
                node("set","SET","name","list","value","[1]"),node("b","SET","name","bytes","value","fF 00"),
                node("state","STATE","name","READY"),send("${var.bytes}"),
                node("json","SEND","format","JSON","value","${text}"),stop())),
                new Variable("list","PERSISTENT","LIST","[]"),new Variable("bytes","SESSION","BYTES",""),
                new Variable("flag","SESSION","BOOLEAN","false"),new Variable("object","MESSAGE","STRUCT","{}"));
        var e=ScenarioEngine.compile(model);
        var session=e.session();
        var failed=session.run(input("{"),()->false);
        assertEquals("ERROR",failed.status());
        assertTrue(failed.replies().isEmpty());
        assertEquals("CONNECTED",session.state());
        assertEquals("",session.values().get("bytes"));
        assertEquals("[]",e.persistent().get("list"));
        var ok=session.run(input("{\"a\":1}"),()->false);
        assertEquals("ff00",body(ok));
        assertEquals("application/json",ok.replies().getLast().contentType());
        assertEquals("[1]",e.persistent().get("list"));
        assertThrows(IllegalArgumentException.class,()->e.session("",Map.of("flag","0")));
        assertThrows(IllegalArgumentException.class,()->e.session("",Map.of("list","{}")));
    }

    @Test void profileStrictDecodeNeverDispatchesAmbiguousOrPartialInput() {
        var p=LabService.demo();
        byte[] beacon=LabService.encode(p,"Beacon",Map.of("level","42","name","x"),()->false);
        var in=new Input("main","MESSAGE",beacon,"","",Map.of(),Map.of(),true,1);
        var f=chain("f",0,node("in","MESSAGE","message","Beacon"),
                node("out","SEND","format","PROFILE","message","Beacon",
                        "field.name","${field.name}","field.level","${field.level}"),stop());
        var valid=model(ScenarioKit.fromProfile(p),List.of(f));
        var session=ScenarioEngine.compile(valid).session();
        assertArrayEquals(beacon,session.run(in,()->false).replies().getFirst().body());
        assertEquals("INCOMPLETE",session.run(wire("000501"),()->false).error());
        assertEquals("MULTIPLE",session.run(wire("0002000100020001"),()->false).error());
        assertEquals("UNKNOWN",session.run(wire("0001ff"),()->false).status());
        var other=new Protocol.Message("Twin","2","A",p.messages().getFirst().fields());
        var ambiguous=new Protocol.Profile(p.format(),p.id(),p.name(),"","",1,"TCP",p.framing(),
                List.of(p.messages().getFirst(),other),List.of());
        var engine=ScenarioEngine.compile(model(ScenarioKit.fromProfile(ambiguous),List.of(f)));
        var result=engine.session().run(in,()->false);
        assertEquals("UNKNOWN",result.status());
        assertTrue(result.replies().isEmpty());
        var wrong=new Server(valid.format(),valid.id(),valid.name(),"","",1,valid.listeners(),List.of(p.version(2)),
                valid.flows(),List.of(),valid.states(),valid.initial(),valid.terminal(),List.of(),valid.limits());
        invalid(wrong,"VERSION");
        invalid(model(valid,List.of(chain("f",0,root(),send("${field.wrong}"),stop()))),"REFERENCE");
    }

    @Test void httpMethodRouteAndTemplatesNoSecretHeadersOrRecursiveExpansion() {
        var base=ScenarioKit.template("JSON_API");
        var root=node("in","HTTP","method","POST","path","/test");
        var reply=node("reply","SEND","status","201","format","XML","value","<x>${query.x}:${header.x-test}</x>");
        var session=ScenarioEngine.compile(model(base,List.of(chain("f",0,root,reply,stop())))).session();
        var unknown=new Input("main","HTTP",new byte[0],"POST","/other",Map.of(),Map.of(),false,0);
        assertEquals("UNKNOWN",session.run(unknown,()->false).status());
        var post=new Input("main","HTTP","test".getBytes(UTF_8),"POST","/test",
                Map.of("x","${text}"),Map.of("x-test","ok"),false,0);
        var out=session.run(post,()->false);
        assertEquals("<x>${text}:ok</x>",body(out));
        assertEquals(201,out.replies().getFirst().status());
        invalid(model(base,List.of(chain("f",0,root,send("${header.authorization}"),stop()))),"REFERENCE");
        invalid(model(base,List.of(chain("f",0,root,send("${header.cookie}"),stop()))),"REFERENCE");
        invalid(model(base,List.of(chain("f",0,root,send("one"),reply,stop()))),"TRANSPORT");
        invalid(model(base,List.of(chain("f",0,root,
                node("x","SEND","format","TEXT","value","body","status","205"),stop()))),"RESPONSE");
    }

    @Test void exactByteBudgetAndNoPartialReplyPublication() {
        var s=model(ScenarioKit.template("WEBSOCKET"),List.of(chain("f",0,root(),send("${text}"),node("two","SEND","format","HEX","value","ff"),stop())));
        var e=ScenarioEngine.compile(s).session();
        assertEquals(2,e.run(new Input("main","WS","x".repeat(65535).getBytes(UTF_8),"","",Map.of(),Map.of(),false,1),()->false).replies().size());
        var over=e.run(new Input("main","WS","x".repeat(65536).getBytes(UTF_8),"","",Map.of(),Map.of(),false,1),()->false);
        assertEquals("LIMIT",over.error());
        assertTrue(over.replies().isEmpty());
        assertEquals("LIMIT",e.run(new Input("main","WS","x".repeat(65537).getBytes(UTF_8),"","",Map.of(),Map.of(),false,1),()->false).error());
        assertEquals("CLOCK",e.run(new Input("main","UDP",new byte[0],"","",Map.of(),Map.of(),false,Long.MAX_VALUE),()->false).error());
    }

    @Test void missingValuesDoNotSatisfyInequality() {
        assertFalse(ScenarioValues.compare(null,"NE","x"));
        assertTrue(ScenarioValues.compare(null,"ABSENT",null));
        assertTrue(ScenarioValues.compare("","PRESENT",null));
        assertTrue(ScenarioValues.compare("-1.1","GT","-1.11"));
        assertTrue(ScenarioValues.compare("abc","CONTAINS","bc"));
        assertTrue(ScenarioValues.compare("a".repeat(8192)+"b","CONTAINS","a".repeat(4000)+"b"));
        assertFalse(ScenarioValues.compare("a".repeat(8192),"CONTAINS","a".repeat(4000)+"b"));
        assertFalse(ScenarioValues.compare("abc","ENDS","ab"));
        assertThrows(IllegalArgumentException.class,()->ScenarioValues.compare("1e99","GT","0"));
        var model=ScenarioKit.template("PING_PONG");
        var session=ScenarioEngine.compile(model).session();
        var no=session.run(wire("ff0d0a"),()->false);
        assertEquals("UNKNOWN",no.status());
        assertEquals("NO",no.trace().get(1).note());
        assertTrue(no.replies().isEmpty());
    }

    @Test void rejectsOversizedStaticBranchAndTooManyConflictsWithBoundedReport() {
        invalid(udp(chain("test",0,root(),send("a".repeat(40000)),
                node("next","SEND","format","TEXT","value","b".repeat(40000)),stop())),"LIMIT");
        var blocks=new ArrayList<Block>();
        var edges=new ArrayList<Edge>();
        blocks.add(stop());
        for (int i=0;i<500;i++) {
            blocks.add(node("in"+i,"UDP"));
            edges.add(new Edge("in"+i,"NEXT","end"));
        }
        var model=udp(new Flow("f","f","main",0,blocks,edges));
        var diagnostics=ScenarioEngine.validate(model);
        assertEquals(513,diagnostics.size());
        assertEquals("LIMIT",diagnostics.getLast().code());
        assertThrows(IllegalArgumentException.class,()->ScenarioEngine.compile(model));
    }

    @Test void missingFinalReferenceStillConsumesTheExpansionBudget() {
        var blocks=new ArrayList<>(List.of(root(),stop()));
        var edges=new ArrayList<>(List.of(new Edge("in","NEXT","test0")));
        for (int i=0;i<33;i++) {
            String id="test"+i,next=i==32?"end":"test"+(i+1);
            blocks.add(node(id,"IF","op","PRESENT","left","${hex}${text}"));
            edges.add(new Edge(id,"YES",next));
            edges.add(new Edge(id,"NO",next));
        }
        var s=model(ScenarioKit.template("WEBSOCKET"),List.of(new Flow("f","f","main",0,blocks,edges)));
        byte[] binary=new byte[65536];
        binary[0]=(byte)255;
        var input=new Input("main","WS",binary,"","",Map.of(),Map.of(),true,0);
        var result=ScenarioEngine.compile(s).session().run(input,()->false);
        assertEquals("LIMIT",result.error());
        assertTrue(result.replies().isEmpty());
    }

    @Test void invalidDynamicProfileFieldAndArithmeticOverflowRollBack() {
        var demo=ScenarioKit.template("DEMO");
        var session=ScenarioEngine.compile(demo).session("ACTIVE",Map.of("count","4294967295"));
        var failed=session.run(wire("000103"),()->false);
        assertEquals("ERROR",failed.status());
        assertTrue(failed.replies().isEmpty());
        assertEquals("4294967295",session.values().get("count"));
        var overflow=ScenarioEngine.compile(demo).session("ACTIVE",Map.of("count",Long.toString(Long.MAX_VALUE)));
        assertEquals("OVERFLOW",overflow.run(wire("000103"),()->false).error());
        assertEquals(Long.toString(Long.MAX_VALUE),overflow.values().get("count"));
    }
}
