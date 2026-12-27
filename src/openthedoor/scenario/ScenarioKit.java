package openthedoor.scenario;

import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import openthedoor.lab.*;
import static openthedoor.scenario.Scenario.*;

/** Templates and wizard both produce ordinary, editable graphs. No special runtime paths. */
public final class ScenarioKit {
    private ScenarioKit(){}
    public static List<String> templates(){
        return List.of("TCP_ECHO","PING_PONG","UDP_ECHO","JSON_API","WEBSOCKET","BINARY","STATES","ERRORS","DEMO");
    }
    private static Protocol.Framing framing(String kind){
        return new Protocol.Framing(kind,0,0,2,"BE",0,false,1,65536,"");
    }
    private static Endpoint endpoint(String transport,int port){
        return new Endpoint("main",transport,transport,port,"/ws",30,"",0,
            transport.equals("TCP")?framing("CRLF"):Protocol.Framing.single());
    }
    public static byte[] packet(Endpoint e,String text){
        return e.transport().equals("TCP")?LabFraming.wrap(e.framing(),text.getBytes(UTF_8)):text.getBytes(UTF_8);
    }
    public static String event(Endpoint e){
        return switch(e.transport()){
            case "HTTP","HTTPS"->"HTTP";
            case "UDP"->"UDP";
            case "WS","WSS"->"WS";
            default->"MESSAGE";
        };
    }
    private static Server base(String title,Endpoint endpoint,List<Protocol.Profile> profiles,List<Flow> flows,
                               List<Variable> vars,List<Fixture> tests){
        return new Server(FORMAT,UUID.randomUUID().toString(),title,"","Local",1,List.of(endpoint),profiles,flows,
            vars,List.of("CONNECTED","READY","ACTIVE","CLOSED"),"CONNECTED",List.of("CLOSED"),tests,Limits.defaults());
    }
    private static Map<String,String> params(String... kv){
        var m=new LinkedHashMap<String,String>();
        for(int i=0;i<kv.length;i+=2)m.put(kv[i],kv[i+1]);
        return m;
    }
    private static final class Graph {
        final List<Block> blocks=new ArrayList<>();
        final List<Edge> edges=new ArrayList<>();
        int col,row;
        String prior;
        Graph root(String kind,String...kv){
            col=0;prior=null;row++;
            return add(kind,kv);
        }
        Graph add(String kind,String...kv){
            String key="n"+(blocks.size()+1);
            blocks.add(new Block(key,kind,"",40+col*226,44+(row-1)*150,params(kv)));
            if(prior!=null)edges.add(new Edge(prior,"NEXT",key));
            prior=key;col++;
            return this;
        }
        Graph condition(String left,String op,String right){
            add("IF","left",left,"op",op,"right",right);
            var id=prior;
            row++;prior=null;
            add("STOP");edges.add(new Edge(id,"NO",prior));
            String yes="n"+(blocks.size()+1);
            edges.add(new Edge(id,"YES",yes));
            prior=null;row--;col--;return this;
        }
        Flow build(String id){return new Flow(id,id,"main",0,blocks,edges);}
    }
    private static String hex(byte[] data){return HexFormat.of().formatHex(data);}
    private static Expect check(String kind,String value){return new Expect(kind,"",value);}
    private static Input data(Endpoint e,String value){
        boolean http=event(e).equals("HTTP");
        return new Input(e.id(),event(e),http?new byte[0]:packet(e,value),http?"GET":"",http?value:"",Map.of(),Map.of(),false,0);
    }
    public static Server simple(String name,String transport,int port,String request,String response,String format){
        Endpoint e=endpoint(transport,port);
        boolean http=event(e).equals("HTTP"),echo=format.equals("ECHO");
        var graph=new Graph();
        if(http)graph.root("HTTP","method","GET","path",request);
        else{
            graph.root(event(e));
            if(!request.isEmpty())graph.condition("${text}","EQ",request);
        }
        graph.add("SEND","format",format,"value",echo?"":response).add("STOP");
        String sample=request.isEmpty()?"hello":request;
        var input=data(e,sample);
        var expected=echo?input.body():format.equals("HEX")?ScenarioValues.hex(response):response.getBytes(UTF_8);
        if(transport.equals("TCP")&&!echo)expected=LabFraming.wrap(e.framing(),expected);
        var fixture=new Fixture("01","",Map.of(),List.of(input),
            List.of(check("REPLIES","1"),check("HEX",hex(expected))),1000);
        return base(name,e,List.of(),List.of(graph.build("Main")),List.of(),List.of(fixture));
    }
    public static Server fromProfile(Protocol.Profile p){
        ProfileJson.validate(p);
        String transport=Set.of("TCP","HTTP","HTTPS","WS","WSS","UDP").contains(p.transport())?p.transport():"TCP";
        if(p.framing().kind().equals("SINGLE")&&p.transport().equals("ANY"))transport="UDP";
        var e=new Endpoint("main",transport,transport,0,"/ws",30,p.id(),p.version(),p.framing());
        var graph=new Graph().root(event(e)).add("STOP");
        return base(p.name(),e,List.of(p),List.of(graph.build("Main")),List.of(),List.of());
    }
    private static Server errors(){
        var e=endpoint("TCP",0);
        var g=new Graph().root("MESSAGE").condition("${text}","EQ","FAIL").add("FAIL","code","DEMO_ERROR");
        return base("Error",e,List.of(),List.of(g.build("Main")),List.of(),
            List.of(new Fixture("01","",Map.of(),List.of(data(e,"FAIL")),
                List.of(check("STATUS","ERROR"),check("ERROR","DEMO_ERROR"),check("REPLIES","0")),1000)));
    }
    private static Server states(){
        var e=endpoint("TCP",0);
        var g=new Graph().root("MESSAGE","state","CONNECTED").condition("${text}","EQ","READY")
                .add("STATE","name","READY").add("SEND","format","TEXT","value","OK").add("STOP");
        g.row++;
        g.root("MESSAGE","state","READY").condition("${text}","EQ","GO")
                .add("STATE","name","ACTIVE").add("SEND","format","TEXT","value","GO").add("STOP");
        return base("READY → ACTIVE",e,List.of(),List.of(g.build("Main")),List.of(),
            List.of(new Fixture("01","",Map.of(),List.of(data(e,"READY"),data(e,"GO")),
                List.of(check("REPLIES","2"),check("STATE","ACTIVE"),check("TEXT","GO\r\n")),1000)));
    }
    public static Server template(String key){
        return switch(key){
            case "TCP_ECHO"->simple("TCP Echo","TCP",0,"","","ECHO");
            case "PING_PONG"->simple("Ping / Pong","TCP",0,"PING","PONG","TEXT");
            case "UDP_ECHO"->simple("UDP Echo","UDP",0,"","","ECHO");
            case "JSON_API"->simple("JSON API","HTTP",0,"/status","{\"status\":\"OK\"}","JSON");
            case "WEBSOCKET"->simple("WebSocket","WS",0,"Hello","Hello!","TEXT");
            case "STATES"->states();
            case "ERRORS"->errors();
            case "BINARY"->orbite(false);
            case "DEMO"->orbite(true);
            default->throw new IllegalArgumentException("TEMPLATE");
        };
    }

    private static Protocol.Profile protocol(){
        var defs=new ArrayList<Protocol.Message>();
        for(var pair:List.of("1 READY","2 PING","3 INC","4 GET","5 BYE","6 FAULT",
                             "129 WELCOME","130 PONG","131 COUNT","132 END")){
            var split=pair.split(" ");
            String id=split[0],name=split[1];
            var fields=new ArrayList<Protocol.Field>();
            fields.add(new Protocol.Field("kind","UINT8",-1,-1,"BE","","",1,"",id,"","","",0,Map.of(),"",List.of()));
            if(name.equals("COUNT"))fields.add(Protocol.Field.of("value","UINT32"));
            defs.add(new Protocol.Message(name,id,Integer.parseInt(id)<128?"A":"B",fields));
        }
        return new Protocol.Profile(Protocol.FORMAT,"c03f10ae-3e0e-4e16-bc20-000000000009",
                "Orbite / V4","TCP 16 BE","OpenTheDoor",1,"TCP",framing("LENGTH"),defs,List.of());
    }
    private static Fixture vector(String name,String state,List<Expect> checks,String... frames){
        var events=new ArrayList<Input>();
        for(String frame:frames){
            boolean life=Set.of("CONNECT","DISCONNECT","TIMEOUT").contains(frame);
            events.add(new Input("main",life?frame:"MESSAGE",life?new byte[0]:HexFormat.of().parseHex(frame),"","",
                    Map.of(),Map.of(),true,events.size()*50L));
        }
        return new Fixture(name,state,Map.of(),events,checks,1000);
    }
    private static Server orbite(boolean full){
        var p=protocol();
        var e=new Endpoint("main","Orbite","TCP",0,"/ws",30,p.id(),p.version(),p.framing());
        var g=new Graph();
        var suite=new ArrayList<Fixture>();
        suite.add(vector("PING",full?"READY":"CONNECTED",List.of(check("HEX","000182"),check("MESSAGE","PING"),
                check("REPLIES","1")),"000102"));
        if(!full){
            g.root("MESSAGE","message","PING").add("SEND","format","PROFILE","message","PONG").add("STOP");
            return base("01 • PING",e,List.of(p),List.of(g.build("Main")),List.of(),suite);
        }
        g.root("MESSAGE","message","READY","state","CONNECTED")
             .add("STATE","name","READY").add("SEND","format","PROFILE","message","WELCOME").add("STOP");
        g.root("MESSAGE","message","PING").condition("${state}","NE","CONNECTED")
             .add("STATE","name","ACTIVE").add("SEND","format","PROFILE","message","PONG").add("STOP");
        g.row++;
        g.root("MESSAGE","message","INC","state","ACTIVE").add("ADD","name","count","value","1")
             .add("SEND","format","PROFILE","message","COUNT","field.value","${var.count}").add("STOP");
        g.root("MESSAGE","message","GET","state","ACTIVE")
             .add("SEND","format","PROFILE","message","COUNT","field.value","${var.count}").add("STOP");
        g.root("MESSAGE","message","BYE").add("SEND","format","PROFILE","message","END")
             .add("STATE","name","CLOSED").add("CLOSE");
        var fault=new Graph();
        fault.root("MESSAGE","message","FAULT").add("FAIL","code","DEMO_ERROR");
        fault.root("TIMEOUT").add("STATE","name","CLOSED").add("CLOSE");
        suite.addFirst(vector("READY","CONNECTED",List.of(check("HEX","000181"),check("STATE","READY")),"CONNECT","000101"));
        suite.add(vector("INC + GET","CONNECTED",List.of(check("STATE","ACTIVE"),check("REPLIES","4"),
                new Expect("VAR","count","1"),check("HEX","00058300000001")),"CONNECT","000101","000102","000103","000104"));
        suite.add(vector("GET","ACTIVE",List.of(check("HEX","00058300000000"),new Expect("VAR","count","0")),"000104"));
        suite.add(vector("BYE","ACTIVE",List.of(check("STATE","CLOSED"),check("HEX","000184")),"000105"));
        suite.add(vector("TIMEOUT","READY",List.of(check("STATE","CLOSED"),check("REPLIES","0")),"TIMEOUT"));
        suite.add(vector("0xff","CONNECTED",List.of(check("STATUS","UNKNOWN"),check("REPLIES","0")),"0001ff"));
        suite.add(vector("FAULT","ACTIVE",List.of(check("ERROR","DEMO_ERROR"),check("STATUS","ERROR")),"000106"));
        suite.add(vector("00 01 …","READY",List.of(check("STATUS","ERROR"),check("REPLIES","0")),"0001"));
        return base("Orbite",e,List.of(p),List.of(g.build("Orbite"),fault.build("Timeout")),
                List.of(new Variable("count","SESSION","INTEGER","0")),suite);
    }
}
