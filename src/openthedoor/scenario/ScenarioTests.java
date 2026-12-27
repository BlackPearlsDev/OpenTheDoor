package openthedoor.scenario;

import java.util.*;
import java.util.function.BooleanSupplier;
import static java.nio.charset.StandardCharsets.UTF_8;
import static openthedoor.scenario.Scenario.*;
import static openthedoor.scenario.ScenarioValues.*;
import com.google.gson.*;

/** Same engine and complete wire bytes as a live listener, with an explicit logical clock. */
public final class ScenarioTests {
    public static final List<String> KINDS=List.of("TEXT","HEX","JSON","HTTP","STATE","VAR","NUMBER","PRESENT",
        "ABSENT","MESSAGE","REPLIES","ERROR","STATUS");
    private ScenarioTests(){}

    public static List<Problem> validate(Server s){
        var issues=new ArrayList<Problem>();
        if(s.tests().size()>128)return List.of(new Problem("ERROR","","","TEST_LIMIT","128"));
        var names=new HashSet<String>();
        var variables=new HashMap<String,Variable>();
        s.variables().forEach(v->variables.put(v.name(),v));
        int events=0;
        for(var f:s.tests())try{
            require(!f.name().isBlank()&&f.name().length()<=128&&names.add(f.name()),"TEST_NAME");
            require(f.state().isEmpty()||s.states().contains(f.state()),"TEST_STATE");
            require(f.maxMillis()>=0&&f.maxMillis()<=3600000,"TEST_TIME");
            require(!f.events().isEmpty()&&f.events().size()<=128&&(events+=f.events().size())<=1024,"TEST_EVENTS");
            require(!f.checks().isEmpty()&&f.checks().size()<=32,"TEST_CHECKS");
            f.initial().forEach((key,value)->{
                var v=variables.get(key);
                require(v!=null&&!v.scope().equals("MESSAGE"),"TEST_VARIABLE");
                convert(v,value);
            });
            long now=0;
            for(var e:f.events()){
                var endpoint=s.endpoint(e.listener());
                require(EVENTS.contains(e.event())&&(!DATA.contains(e.event())||e.event().equals(ScenarioKit.event(endpoint))),"TEST_EVENT");
                require(e.now()>=now&&e.now()<=Long.MAX_VALUE-60000,"TEST_TIME");
                now=e.now();
            }
            for(var x:f.checks()){
                String val=x.value();
                require(KINDS.contains(x.kind()),"TEST_CHECK");
                if(Set.of("VAR","NUMBER").contains(x.kind())||Set.of("PRESENT","ABSENT").contains(x.kind())&&!x.key().startsWith("/"))
                    require(variables.containsKey(x.key()),"TEST_VARIABLE");
                switch(x.kind()){
                    case "STATE"->require(s.states().contains(val),"TEST_STATE");
                    case "JSON"->json(val);
                    case "NUMBER"->number(val);
                    case "STATUS"->require(Set.of("OK","ERROR","UNKNOWN").contains(val),"TEST_STATUS");
                    case "ERROR"->require(!val.isBlank(),"TEST_ERROR");
                    case "HEX"->hex(val);
                    case "REPLIES","HTTP"->require(val.matches("[0-9]{1,6}"),"TEST_COUNT");
                }
            }
        }catch(IllegalArgumentException ex){
            issues.add(new Problem("ERROR","","","TEST",f.name()+" · "+ex.getMessage()));
        }
        return issues;
    }
    private static JsonElement json(String value){
        structured("JSON",value.getBytes(UTF_8),()->false);
        return JsonParser.parseString(value);
    }
    private static boolean same(JsonElement a,JsonElement b){
        if(a.isJsonObject()&&b.isJsonObject()){
            var x=a.getAsJsonObject();var y=b.getAsJsonObject();
            return x.keySet().equals(y.keySet())&&x.keySet().stream().allMatch(k->same(x.get(k),y.get(k)));
        }
        if(a.isJsonArray()&&b.isJsonArray()){
            var x=a.getAsJsonArray();var y=b.getAsJsonArray();
            if(x.size()!=y.size())return false;
            for(int i=0;i<x.size();i++)if(!same(x.get(i),y.get(i)))return false;
            return true;
        }
        if(a.isJsonPrimitive()&&b.isJsonPrimitive()&&a.getAsJsonPrimitive().isNumber()&&b.getAsJsonPrimitive().isNumber())
            return a.getAsBigDecimal().compareTo(b.getAsBigDecimal())==0;
        return a.equals(b);
    }
    private static boolean present(String key,Output out,byte[] data){
        if(!key.startsWith("/"))return out.values().containsKey(key);
        require(data!=null,"JSON");
        JsonElement element=json(Objects.requireNonNull(utf8(data)));
        for(var part:key.substring(1).split("/",-1)){
            String name=part.replace("~1","/").replace("~0","~");
            if(element.isJsonObject())element=element.getAsJsonObject().get(name);
            else if(element.isJsonArray()&&name.matches("0|[1-9][0-9]{0,7}")){
                int index=Integer.parseInt(name);
                if(index>=element.getAsJsonArray().size())return false;
                element=element.getAsJsonArray().get(index);
            }else return false;
            if(element==null)return false;
        }
        return true;
    }
    private static String clip(String s){
        if(s.length()<=360)return s;
        return s.substring(0,Character.isHighSurrogate(s.charAt(359))?359:360)+"…";
    }
    public static String status(List<Result> results){
        if(results.stream().anyMatch(r->r.status().equals("FAIL")))return "FAIL";
        return results.isEmpty()||results.stream().anyMatch(r->!r.status().equals("PASS"))?"NOT TESTED":"PASS";
    }
    public static List<Result> run(Server server,BooleanSupplier stop){
        var results=new ArrayList<Result>();
        boolean invalid=ScenarioEngine.validate(server).stream().anyMatch(p->"ERROR".equals(p.severity()));
        for(var test:server.tests()){
            if(invalid||stop.getAsBoolean()){
                results.add(new Result(test.name(),"NOT TESTED",0,"","",invalid?"INVALID":"CANCELLED"));
                continue;
            }
            long start=System.nanoTime();
            List<String> want=new ArrayList<>(),got=new ArrayList<>();
            String error="";
            try{
                var session=ScenarioEngine.compile(server).session(test.state(),test.initial());
                long delay=0;
                int count=0;
                Output out=null;
                for(var input:test.events()){
                    if(stop.getAsBoolean())break;
                    if(out!=null&&(out.close()||out.status().equals("ERROR"))){error="EARLY_END "+out.error();break;}
                    out=session.run(input,stop);
                    delay+=out.delay();count+=out.replies().size();
                }
                if(out!=null){
                    if(out.status().equals("ERROR")&&test.checks().stream().noneMatch(c->c.kind().equals("ERROR")
                            ||c.kind().equals("STATUS")&&c.value().equals("ERROR")))error=out.error().isEmpty()?"ERROR":out.error();
                    var reply=out.replies().isEmpty()?null:out.replies().getLast();
                    byte[] bytes=reply==null?null:reply.body();
                    for(var c:test.checks()){
                        String val=c.value();
                        String actual=switch(c.kind()){
                            case "TEXT","JSON" -> bytes==null?null:utf8(bytes);
                            case "HEX" -> bytes==null?null:HexFormat.of().formatHex(bytes);
                            case "HTTP" -> reply==null||!test.events().getLast().event().equals("HTTP")?null:String.valueOf(reply.status());
                            case "STATE" -> out.state();
                            case "MESSAGE" -> out.message();
                            case "STATUS" -> out.status();
                            case "ERROR" -> out.error();
                            case "REPLIES" -> String.valueOf(count);
                            case "VAR","NUMBER" -> out.values().get(c.key());
                            case "PRESENT","ABSENT" -> present(c.key(),out,bytes)?"PRESENT":"ABSENT";
                            default -> throw new IllegalArgumentException("CHECK");
                        };
                        if(c.kind().equals("PRESENT")||c.kind().equals("ABSENT"))val=c.kind();
                        String key=c.kind()+(c.key().isEmpty()?"":"["+c.key()+"]")+" = ";
                        want.add(key+clip(val));got.add(key+(actual==null?"∅":clip(actual)));
                        boolean matches=actual!=null&&switch(c.kind()){
                            case "HEX"->Arrays.equals(hex(val),bytes);
                            case "NUMBER"->number(val).compareTo(number(actual))==0;
                            case "JSON"->same(json(val),json(actual));
                            default->val.equals(actual);
                        };
                        if(!matches&&error.isEmpty())error=c.kind()+" #"+want.size();
                    }
                    if(delay>test.maxMillis())error="DELAY "+delay+" > "+test.maxMillis();
                }
            }catch(RuntimeException ex){error="INVALID_RESULT";}
            boolean cancelled=stop.getAsBoolean();
            results.add(new Result(test.name(),cancelled?"NOT TESTED":error.isEmpty()?"PASS":"FAIL",
                (System.nanoTime()-start)/1000,clip(String.join("\n",want)),clip(String.join("\n",got)),cancelled?"CANCELLED":error));
        }
        return List.copyOf(results);
    }
}
