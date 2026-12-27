package openthedoor.scenario;

import java.util.*;
import openthedoor.lab.*;
import openthedoor.network.MockRoute;

import static openthedoor.scenario.Scenario.*;
import static openthedoor.scenario.ScenarioValues.*;

/** Compiles only closed, acyclic workflows into indexed dispatch tables. */
final class ScenarioCompiler {
    record Graph(Flow flow,Map<String,Block> nodes,Map<String,Map<String,String>> exits) {}
    record Trigger(Graph graph,Block root,String event) {
        boolean matches(Input in,String state,String message) {
            return graph.flow.listener().equals(in.listener()) && accepts("state",state) &&
                    accepts("method",in.method()) && accepts("path",in.path()) && accepts("message",message);
        }
        boolean accepts(String key,String value) {
            String filter=read(root,key);
            return filter.isEmpty() || filter.equals(value);
        }
    }
    private static final List<String> FILTERS=List.of("method","path","state","message");
    final Server server;
    final List<Problem> problems=new ArrayList<>();
    final List<Trigger> triggers=new ArrayList<>();
    final Map<String,Endpoint> listeners=new LinkedHashMap<>();
    final Map<String,Protocol.Profile> profiles=new HashMap<>();
    final Map<String,Variable> variables=new LinkedHashMap<>();

    ScenarioCompiler(Server server) {
        this.server=server;
        try {
            compile();
        } catch (RuntimeException invalid) {
            error("","","SERVER");
        }
    }

    private void error(String flow,String node,String code) {
        note("ERROR",flow,node,code,"");
    }
    private void note(String severity,String flow,String node,String code,String detail) {
        if (problems.size()<512) problems.add(new Problem(severity,flow,node,code,detail));
        else if (problems.size()==512) problems.add(new Problem("ERROR","","","LIMIT",""));
    }

    private void compile() {
        Limits l=server.limits();
        if (l.steps()<1 || l.steps()>512 || l.replies()<1 || l.replies()>32 || l.bytes()<1 || l.bytes()>1048576 ||
                l.delay()<0 || l.delay()>60000 || l.sessions()<1 || l.sessions()>256 ||
                server.listeners().size()>16 || server.profiles().size()>16 || server.flows().size()>128 ||
                server.variables().size()>128 || server.states().size()>128 ||
                server.flows().stream().mapToLong(f->f.nodes().size()).sum()>1024) {
            error("","","LIMIT");
            return;
        }
        if (!FORMAT.equals(server.format()) || server.version()<1 || !UUID.fromString(server.id()).toString().equals(server.id()) ||
                server.name().isBlank() || server.name().length()>128) error("","","SERVER");
        var states=new HashSet<String>();
        for (String state:server.states()) if (!ID.matcher(state).matches() || !states.add(state))
            note("ERROR","","","STATE",state);
        if (!states.contains(server.initial()) || !states.containsAll(server.terminal()) ||
                new HashSet<>(server.terminal()).size()!=server.terminal().size()) error("","","STATE");

        Map<String,Map<String,String>> initial=new HashMap<>();
        for (Variable v:server.variables()) {
            if (!ID.matcher(v.name()).matches() || variables.putIfAbsent(v.name(),v)!=null ||
                    !Set.of("GLOBAL","PERSISTENT","SESSION","MESSAGE").contains(v.scope())) {
                note("ERROR","","","VARIABLE",v.name());
                continue;
            }
            try {
                var values=initial.computeIfAbsent(v.scope(),s->new HashMap<>());
                values.put(v.name(),convert(v,v.initial()));
                volume(values);
            } catch (IllegalArgumentException ex) {
                note("ERROR","","","TYPE",v.name());
            }
        }
        var profilesByVersion=new HashMap<String,Protocol.Profile>();
        for (var profile:server.profiles()) {
            try {
                ProfileJson.validate(profile);
                require(!profile.id().isEmpty() && profilesByVersion.putIfAbsent(profile.id()+"/"+profile.version(),profile)==null,"PROFILE");
            } catch (IllegalArgumentException ex) {
                error("","","PROFILE");
                return;
            }
        }
        ServerJson.write(server);
        if (server.listeners().isEmpty()) error("","","LISTENER");
        var bound=new HashSet<String>();
        for (var endpoint:server.listeners()) {
            String id=endpoint.id();
            if (!ID.matcher(id).matches() || listeners.putIfAbsent(id,endpoint)!=null) note("ERROR","","","ID",id);
            if (!Set.of("TCP","UDP","HTTP","HTTPS","WS","WSS").contains(endpoint.transport()) ||
                    endpoint.timeout()<1 || endpoint.timeout()>3600 || endpoint.name().isBlank() || endpoint.name().length()>80 ||
                    endpoint.name().chars().anyMatch(Character::isISOControl)) note("ERROR","","","LISTENER",id);
            if (endpoint.port()<0 || endpoint.port()>65535 || endpoint.port()!=0 &&
                    !bound.add((endpoint.transport().equals("UDP")?"U":"T")+endpoint.port())) note("ERROR","","","PORT",id);
            try { path(endpoint.path()); }
            catch (RuntimeException ex) { note("ERROR","","","LISTENER",id); }
            try {
                LabFraming.validate(endpoint.framing());
                boolean single=endpoint.framing().kind().equals("SINGLE");
                var framing=endpoint.framing();
                if ((endpoint.transport().equals("TCP") ? single : !single && endpoint.profile().isEmpty()) ||
                        framing.min()>l.bytes() || framing.kind().equals("FIXED") && framing.size()>l.bytes())
                    note("ERROR","","","FRAMING",id);
            } catch (RuntimeException ex) { note("ERROR","","","FRAMING",id); }
            if (endpoint.profile().isEmpty()) {
                if (endpoint.revision()!=0) note("ERROR","","","VERSION",id);
            } else {
                var profile=profilesByVersion.get(endpoint.profile()+"/"+endpoint.revision());
                if (profile==null) note("ERROR","","","VERSION",id);
                else {
                    if (!profile.framing().equals(endpoint.framing())) note("ERROR","","","FRAMING",id);
                    if (!Set.of("ANY",transport(endpoint)).contains(profile.transport()) &&
                            !endpoint.transport().equals(profile.transport())) note("ERROR","","","TRANSPORT",id);
                    profiles.put(id,profile);
                    note("WARNING","","","UNVERIFIED",id);
                }
            }
        }

        Set<String> flowIds=new HashSet<>();
        if (server.flows().isEmpty()) error("","","TRIGGER");
        for (Flow f:server.flows()) {
            if (!ID.matcher(f.id()).matches() || !flowIds.add(f.id())) {
                error(f.id(),"","ID");
                continue;
            }
            Endpoint endpoint=listeners.get(f.listener());
            if (endpoint==null) error(f.id(),"","LISTENER");
            else graph(f,endpoint);
        }
        triggers.sort(Comparator.comparingInt((Trigger t)->t.graph.flow.priority()).reversed());
        for (int i=0;i<triggers.size() && problems.size()<=512;i++) {
            Trigger t=triggers.get(i);
            Flow f=t.graph.flow;
            for (int j=0;j<i && problems.size()<=512;j++) {
                Trigger other=triggers.get(j);
                if (!other.event.equals(t.event) || !other.graph.flow.listener().equals(f.listener())) continue;
                if (FILTERS.stream().anyMatch(k->!other.accepts(k,read(t.root,k)) && !read(t.root,k).isEmpty())) continue;
                if (other.graph.flow.priority()==f.priority())
                    note("ERROR",f.id(),t.root.id(),"AMBIGUOUS",other.graph.flow.id()+"."+other.root.id());
                else if (FILTERS.stream().allMatch(k->other.accepts(k,read(t.root,k))))
                    note("WARNING",f.id(),t.root.id(),"SHADOWED",other.graph.flow.id()+"."+other.root.id());
            }
        }
        for (String id:listeners.keySet()) if (triggers.stream().noneMatch(t->t.graph.flow.listener().equals(id)))
            note("WARNING","","","UNUSED",id);
        problems.addAll(ScenarioTests.validate(server));
        if (problems.stream().noneMatch(p->"ERROR".equals(p.severity()))) note("INFORMATION","","","VALID","");
    }

    private static void path(String path) {
        new MockRoute("GET",path,200,"text/plain",Map.of(),new byte[0]);
    }

    private void graph(Flow f,Endpoint endpoint) {
        if (f.nodes().size()>512 || f.edges().size()>1024) { error(f.id(),"","LIMIT"); return; }
        var nodes=new LinkedHashMap<String,Block>();
        var exits=new HashMap<String,Map<String,String>>();
        var incoming=new HashMap<String,Integer>();
        var wireSizes=new HashMap<String,Integer>();
        Graph graph=new Graph(f,nodes,exits);
        boolean root=false;
        for (Block b:f.nodes()) {
            String id=b.id();
            if (!ID.matcher(id).matches() || nodes.putIfAbsent(id,b)!=null) {
                error(f.id(),id,"ID");
                return;
            }
            exits.put(id,new TreeMap<>());
            incoming.put(id,0);
            if (!ScenarioEngine.kinds().contains(b.kind())) error(f.id(),id,"KIND");
            else try { check(b,endpoint,wireSizes); }
            catch (IllegalArgumentException ex) {
                String code=ex.getMessage();
                error(f.id(),id,code!=null && code.matches("[A-Z_]{1,32}") ? code : "PARAM");
                continue;
            }
            if (EVENTS.contains(b.kind())) {
                root=true;
                triggers.add(new Trigger(graph,b,event(endpoint,b.kind())));
            }
        }
        if (!root) error(f.id(),"","TRIGGER");
        for (Edge e:f.edges()) {
            Block from=nodes.get(e.from()),to=nodes.get(e.to());
            if (from==null || to==null || EVENTS.contains(to.kind()) || "COMMENT".equals(to.kind()) ||
                    !ports(from).contains(e.port()) || exits.get(e.from()).putIfAbsent(e.port(),e.to())!=null) {
                error(f.id(),e.from(),"EDGE");
            } else incoming.merge(e.to(),1,Integer::sum);
        }
        var queue=new ArrayDeque<String>();
        for (Block b:f.nodes()) {
            if (!exits.get(b.id()).keySet().equals(ports(b))) error(f.id(),b.id(),"EXIT");
            if (incoming.get(b.id())==0) {
                queue.add(b.id());
                if (!EVENTS.contains(b.kind()) && !"COMMENT".equals(b.kind())) error(f.id(),b.id(),"UNREACHABLE");
            }
        }
        // Topological propagation of independent worst-case budgets, including branch joins.
        Map<String,Cost> costs=new HashMap<>();
        Limits l=server.limits();
        while (!queue.isEmpty()) {
            String id=queue.remove();
            Block b=nodes.get(id);
            Cost prior=costs.getOrDefault(id,new Cost(0,0,0,0,false,false));
            boolean noSend=Set.of("START","DISCONNECT","TIMEOUT","ERROR").contains(b.kind()) ||
                    EVENTS.contains(b.kind()) && transport(endpoint).equals("HTTP") && !DATA.contains(b.kind());
            int ms=read(b,"ms").matches("[0-9]{1,5}") ? Integer.parseInt(read(b,"ms")) : 0;
            boolean terminal=b.kind().equals("STATE") && server.terminal().contains(read(b,"name"));
            Cost cost=new Cost(prior.steps+1,prior.replies+(b.kind().equals("SEND")?1:0),prior.delay+ms,
                    prior.bytes+wireSizes.getOrDefault(id,0),
                    prior.noSend || noSend,prior.terminal || terminal);
            if (cost.steps>l.steps() || cost.replies>l.replies() || cost.delay>l.delay() || cost.bytes>l.bytes())
                error(f.id(),id,"LIMIT");
            if (b.kind().equals("SEND") && (cost.noSend || transport(endpoint).equals("HTTP") && cost.replies>1))
                error(f.id(),id,"TRANSPORT");
            if (b.kind().equals("STATE") && prior.terminal) error(f.id(),id,"STATE");
            for (String next:exits.get(id).values()) {
                costs.merge(next,cost,Cost::merge);
                if (incoming.merge(next,-1,Integer::sum)==0) queue.add(next);
            }
        }
        for (String id:nodes.keySet()) if (incoming.get(id)>0) { error(f.id(),id,"CYCLE"); break; }
    }

    private record Cost(int steps,int replies,int delay,int bytes,boolean noSend,boolean terminal) {
        Cost merge(Cost o) {return new Cost(Math.max(steps,o.steps),Math.max(replies,o.replies),
                Math.max(delay,o.delay),Math.max(bytes,o.bytes),noSend || o.noSend,terminal || o.terminal);}
    }

    private static Set<String> ports(Block b) {
        if (FINAL.contains(b.kind())) return Set.of();
        return b.kind().equals("IF") ? Set.of("YES","NO") : Set.of("NEXT");
    }

    private void check(Block b,Endpoint endpoint,Map<String,Integer> wireSizes) {
        String kind=b.kind(),name=read(b,"name"),value=read(b,"value");
        boolean http=transport(endpoint).equals("HTTP");
        Protocol.Profile profile=profiles.get(endpoint.id());
        var params=ScenarioEngine.parameters(kind);
        boolean encoding="SEND".equals(kind) && "PROFILE".equals(read(b,"format"));
        require(b.params().size()<=128,"LIMIT");
        for (String key:b.params().keySet())
            require(params.contains(key) || encoding && key.startsWith("field."),"PARAM");

        if (EVENTS.contains(kind)) {
            String state=read(b,"state"),message=read(b,"message");
            require(state.isEmpty() || server.states().contains(state) &&
                    !(DATA.contains(kind) && server.terminal().contains(state)),"STATE");
            if (DATA.contains(kind)) {
                require(kind.equals("MESSAGE") || transport(endpoint).equals(kind),"TRANSPORT");
                if (!message.isEmpty()) message(profile,message,"A");
                String method=read(b,"method"),route=read(b,"path");
                require(method.isEmpty() || http && MockRoute.METHODS.contains(method),"TRANSPORT");
                if (!route.isEmpty()) {
                    require(http,"TRANSPORT");
                    try {path(route);} catch (IllegalArgumentException ex) {throw new IllegalArgumentException("TRANSPORT");}
                }
            }
            return;
        }
        switch (kind) {
            case "IF" -> {
                String op=read(b,"op");
                require(OPS.contains(op),"CONDITION");
                require(b.params().containsKey("left") &&
                        (op.equals("PRESENT") || op.equals("ABSENT") || b.params().containsKey("right")),"REQUIRED");
                for (String key:List.of("left","right")) {
                    String operand=read(b,key);
                    template(operand,endpoint);
                    if (NUMERIC.contains(op) && !operand.contains("${")) number(operand);
                }
            }
            case "SET","ADD","RESET" -> {
                Variable variable=variables.get(name);
                require(variable!=null,"VARIABLE");
                if (!kind.equals("RESET")) {
                    require(b.params().containsKey("value"),"REQUIRED");
                    if (kind.equals("ADD")) require(Set.of("DECIMAL","INTEGER").contains(variable.type()),"TYPE");
                    template(value,endpoint);
                    if (!value.contains("${")) convert(variable,value);
                }
            }
            case "WAIT" -> require(read(b,"ms").matches("[0-9]{1,5}"),"REQUIRED");
            case "LOG" -> {
                require(!value.isEmpty(),"REQUIRED");
                template(value,endpoint);
            }
            case "STATE" -> require(server.states().contains(name),"STATE");
            case "FAIL" -> {
                String code=read(b,"code");
                require((code.isEmpty() || value.isEmpty()) && (code+value).matches("[A-Za-z0-9_]{0,48}"),"PARAM");
            }
            case "SEND" -> {
                String format=read(b,"format"),content=read(b,"contentType");
                require(Set.of("PROFILE","TEXT","ECHO","HEX","JSON","XML").contains(format),"FORMAT");
                require(http || read(b,"status").isEmpty() && content.isEmpty(),"TRANSPORT");
                require(content.isEmpty() || content.matches("[ -~]{1,160}") && !content.isBlank(),"RESPONSE");
                int status=status(b);
                boolean dynamic=false;
                if (encoding) {
                    require(value.isEmpty(),"PARAM");
                    Protocol.Message m=message(profile,read(b,"message"),"B");
                    require(profile.pipeline().isEmpty(),"PROFILE");
                    for (var entry:new TreeMap<>(b.params()).entrySet()) if (entry.getKey().startsWith("field.")) {
                        require(field(m.fields(),entry.getKey().substring(6)),"REFERENCE");
                        template(entry.getValue(),endpoint);
                        dynamic |= entry.getValue().contains("${");
                    }
                    for (var field:m.fields()) {
                        if (field.type().equals("STRUCT") || !field.condition().isEmpty() || !field.constant().isEmpty() ||
                                !field.countFrom().isEmpty() || field.count()!=1 ||
                                m.fields().stream().anyMatch(x->field.name().equals(x.lengthFrom()))) continue;
                        require(b.params().containsKey("field."+field.name()),"REQUIRED");
                    }
                } else {
                    require(read(b,"message").isEmpty(),"PARAM");
                    if (format.equals("ECHO")) {
                        require(value.isEmpty(),"PARAM");
                        return;
                    }
                    require(b.params().containsKey("value"),"REQUIRED");
                    template(value,endpoint);
                    dynamic=value.contains("${");
                }
                if (!dynamic) {
                    try {
                        byte[] wire=encode(b,endpoint,profile,s->s,()->false);
                        wireSizes.put(b.id(),wire.length);
                        require(wire.length<=server.limits().bytes() &&
                                (!endpoint.transport().equals("UDP") || wire.length<=65507) &&
                                (status!=204 && status!=205 && status!=304 || wire.length==0),"RESPONSE");
                    } catch (IllegalArgumentException ex) {throw new IllegalArgumentException("RESPONSE");}
                }
            }
            default -> { /* POINT, COMMENT, STOP and CLOSE have no operands. */ }
        }
    }

    private static Protocol.Message message(Protocol.Profile profile,String name,String direction) {
        require(profile!=null,"PROFILE");
        return profile.messages().stream().filter(m->m.name().equals(name) &&
                (m.direction().equals("BOTH") || m.direction().equals(direction))).findFirst()
                .orElseThrow(()->new IllegalArgumentException("MESSAGE"));
    }

    private static boolean field(List<Protocol.Field> fields,String path) {
        int dot=path.indexOf('.');
        String key=dot<0 ? path : path.substring(0,dot);
        int start=key.indexOf('[');
        String name=start<0 ? key : key.substring(0,start);
        for (var f:fields) {
            if (!f.name().equals(name)) continue;
            if (start<0) {
                if (f.count()!=1 || !f.countFrom().isEmpty()) return false;
            } else {
                if ((f.count()==1 && f.countFrom().isEmpty()) || !key.substring(start).matches("\\[[0-9]{1,5}\\]")) return false;
                int index=Integer.parseInt(key.substring(start+1,key.length()-1));
                if (index >= (f.countFrom().isEmpty() ? f.count() : 4096)) return false;
            }
            return dot<0 ? !f.type().equals("STRUCT") : field(f.children(),path.substring(dot+1));
        }
        return false;
    }

    private void template(String source,Endpoint endpoint) {
        Protocol.Profile profile=profiles.get(endpoint.id());
        boolean http=transport(endpoint).equals("HTTP");
        render(source,key->{
            boolean valid=switch (key) {
                case "text","hex","size","state","binary","format","direction" -> true;
                case "message" -> profile!=null;
                case "method","path" -> http;
                default -> key.startsWith("var.") && variables.containsKey(key.substring(4)) ||
                        key.startsWith("field.") && profile!=null && profile.messages().stream().anyMatch(m->
                                !m.direction().equals("B") && field(m.fields(),key.substring(6))) ||
                        http && (key.matches("query\\.[A-Za-z0-9_.-]{1,64}") ||
                                key.matches("header\\.(accept|accept-language|content-type|content-length|user-agent|x-test[-a-z0-9]{0,48})"));
            };
            require(valid,"REFERENCE");
            return "";
        },131072);
    }
}
