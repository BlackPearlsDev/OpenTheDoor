package openthedoor.scenario;

import java.util.*;
import static openthedoor.scenario.Scenario.*;

/** Private structured comparison, keyed by stable identifiers rather than canvas order. */
public final class ServerDiff {
    private ServerDiff(){}
    public record Change(String path,String prior,String next){}
    public static List<Change> compare(Server a,Server b){
        var from=flatten(a);var to=flatten(b);
        var paths=new TreeSet<>(from.keySet());paths.addAll(to.keySet());
        var delta=new ArrayList<Change>();
        for(var path:paths)if(!Objects.equals(from.get(path),to.get(path)))
            delta.add(new Change(path,display(from.get(path)),display(to.get(path))));
        return List.copyOf(delta);
    }
    private static String display(Object o){
        if(o==null)return "∅";
        var s=o instanceof Input in?in.event()+" "+in.now()+" "+HexFormat.of().formatHex(in.body())+" "+in.path()
                +" "+in.method()+" "+in.query()+" "+in.headers()+" "+in.listener()+" "+in.binary():o.toString();
        return s.length()>600?s.substring(0,600)+"…":s;
    }
    private static Map<String,Object> flatten(Server s){
        var all=new LinkedHashMap<String,Object>();
        all.put("name",s.name());all.put("description",s.description());all.put("author",s.author());all.put("limits",s.limits());
        all.put("states",s.states());all.put("initial",s.initial());all.put("terminal",s.terminal());
        for(var e:s.listeners())all.put("listeners/"+e.id(),e);
        for(var p:s.profiles())all.put("profiles/"+p.id()+"/"+p.version(),p);
        for(var v:s.variables())all.put("variables/"+v.name(),v);
        for(var f:s.tests()){
            var key="tests/"+f.name()+"/";
            all.put(key+"state",f.state());all.put(key+"initial",f.initial());
            all.put(key+"ms",f.maxMillis());all.put(key+"checks",f.checks());
            for(int i=0;i<f.events().size();i++)all.put(key+i,f.events().get(i));
        }
        for(var f:s.flows()){
            String key=f.id()+"/";
            all.put(key+"flow",List.of(f.name(),f.listener(),f.priority()));
            for(var node:f.nodes()){
                String id=key+"nodes/"+node.id()+"/"+node.kind();
                all.put(id,List.of(node.title(),node.x(),node.y()));
                node.params().forEach((k,v)->all.put(id+"/"+k,v));
            }
            for(var e:f.edges())all.put(key+"edges/"+e.from()+"/"+e.port(),e.to());
        }
        return all;
    }
}
