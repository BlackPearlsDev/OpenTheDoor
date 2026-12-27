package openthedoor.scenario;

import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import openthedoor.detect.ProtocolDetector;
import openthedoor.lab.*;

import static openthedoor.scenario.Scenario.*;
import static openthedoor.scenario.ScenarioValues.*;

/** One compiled definition and its shared simulation variables. No network, UI or database access. */
public final class ScenarioEngine {
    private static final List<String> KINDS=List.of("START","CONNECT","DISCONNECT","MESSAGE","HTTP","UDP","WS",
            "TIMEOUT","ERROR","IF","SET","ADD","RESET","STATE","WAIT","LOG","SEND","CLOSE","STOP","FAIL","POINT","COMMENT");
    public static List<String> kinds() {return KINDS;}
    public static List<String> parameters(String kind) {
        return switch (kind) {
            case "MESSAGE","HTTP" -> List.of("state","message","method","path");
            case "UDP","WS" -> List.of("state","message");
            case "START","CONNECT","DISCONNECT","TIMEOUT","ERROR" -> List.of("state");
            case "IF" -> List.of("left","op","right");
            case "SET","ADD" -> List.of("name","value");
            case "RESET","STATE" -> List.of("name");
            case "WAIT" -> List.of("ms");
            case "LOG" -> List.of("value");
            case "FAIL" -> List.of("code","value");
            case "SEND" -> List.of("format","value","message","status","contentType");
            default -> List.of();
        };
    }

    public static List<Problem> validate(Server server) {
        return List.copyOf(new ScenarioCompiler(server).problems);
    }
    public static ScenarioEngine compile(Server server) {
        var compiler=new ScenarioCompiler(server);
        for (Problem p:compiler.problems) if ("ERROR".equals(p.severity())) throw new IllegalArgumentException(p.code());
        return new ScenarioEngine(compiler);
    }

    private final ScenarioCompiler plan;
    private final Map<String,String> defaults;
    private final boolean shared;
    private final Object sharedLock=new Object();
    private Map<String,String> globals,persistent;
    private long revision;

    private ScenarioEngine(ScenarioCompiler plan) {
        this.plan=plan;
        Map<String,String> initial=new LinkedHashMap<>();
        plan.variables.forEach((name,v)->initial.put(name,convert(v,v.initial())));
        defaults=Map.copyOf(initial);
        globals=scope(defaults,"GLOBAL");
        persistent=scope(defaults,"PERSISTENT");
        shared=!globals.isEmpty() || !persistent.isEmpty();
    }
    private Map<String,String> scope(Map<String,String> values,String scope) {
        Map<String,String> target=new LinkedHashMap<>();
        for (var v:plan.variables.values()) if (v.scope().equals(scope)) target.put(v.name(),values.get(v.name()));
        volume(target);
        return Map.copyOf(target);
    }

    public Server server() {return plan.server;}
    public Map<String,String> persistent() {
        synchronized (sharedLock) {return persistent;}
    }
    public void restore(Map<String,String> saved) {
        synchronized (sharedLock) {
            Map<String,String> next=new HashMap<>(scope(defaults,"PERSISTENT"));
            saved.forEach((key,value)->{
                require(next.containsKey(key),"VARIABLE");
                next.put(key,convert(plan.variables.get(key),value));
            });
            volume(next);
            persistent=Map.copyOf(next);
            if (shared) revision++;
        }
    }

    public Session session() {return session("",Map.of());}
    public Session session(String state,Map<String,String> overrides) {
        String start=state.isEmpty()?server().initial():state;
        require(server().states().contains(start),"STATE");
        synchronized (sharedLock) {
            Map<String,String> values=new HashMap<>(defaults);
            values.putAll(globals);
            values.putAll(persistent);
            overrides.forEach((key,value)->{
                Variable v=plan.variables.get(key);
                require(v!=null && !v.scope().equals("MESSAGE"),"VARIABLE");
                values.put(key,convert(v,value));
            });
            var local=scope(values,"SESSION");
            if (shared && !overrides.isEmpty()) publish(values);
            return new Session(start,local);
        }
    }

    private void publish(Map<String,String> values) {
        var g=scope(values,"GLOBAL");
        var p=scope(values,"PERSISTENT");
        if (!globals.equals(g) || !persistent.equals(p)) revision++;
        globals=g;
        persistent=p;
    }

    public final class Session {
        private final Object lock=shared ? sharedLock : new Object();
        private Map<String,String> local;
        private String state;
        private long generation;

        private Session(String state,Map<String,String> local) {
            this.state=state;
            this.local=local;
        }
        public String state() {synchronized (lock) {return state;}}
        public Map<String,String> values() {
            synchronized (lock) {
                if (!shared) return local;
                var all=new HashMap<>(local);
                all.putAll(globals);
                all.putAll(persistent);
                return Map.copyOf(all);
            }
        }

        /** Normal processing serializes one event. Paused executions use optimistic commit. */
        public Output run(Input input,BooleanSupplier cancel) {
            synchronized (lock) {
                Execution execution=begin(input,cancel);
                while (!execution.done()) execution.step();
                return execution.snapshot();
            }
        }
        public Execution begin(Input input,BooleanSupplier cancel) {
            synchronized (lock) {return new Execution(this,input,cancel);}
        }
    }

    /** Single-consumer debugger cursor. A discarded or failed cursor publishes no effects. */
    public final class Execution {
        private final Session session;
        private final Input input;
        private final BooleanSupplier cancel;
        private final Limits limits=server().limits();
        private final long generation,sharedRevision;
        private final String original;
        private final Map<String,String> initial;
        private final Map<String,String> values=new HashMap<>(),fields=new HashMap<>();
        private final List<Reply> replies=new ArrayList<>();
        private final List<Trace> trace=new ArrayList<>();
        private final Endpoint endpoint;
        private final Protocol.Profile profile;
        private final byte[] wire;
        private byte[] body;
        private ScenarioCompiler.Graph graph;
        private String current="",status="RUNNING",error="",message="",state;
        private long delay;
        private int sent,expanded;
        private boolean close,changed;
        private boolean invalidText;
        private final boolean data;
        private final Map<String,String> cache=new HashMap<>();

        private Execution(Session session,Input input,BooleanSupplier cancel) {
            this.session=session;
            this.input=input;
            this.cancel=cancel;
            generation=session.generation;
            sharedRevision=revision;
            state=original=session.state;
            values.putAll(defaults);
            values.putAll(session.values());
            initial=Map.copyOf(values);
            endpoint=plan.listeners.get(input.listener());
            profile=plan.profiles.get(input.listener());
            wire=body=input.body();
            data=DATA.contains(input.event());
            try {
                check();
                require(endpoint!=null,"LISTENER");
                require(input.now()>=0 && input.now()<=Long.MAX_VALUE-limits.delay(),"CLOCK");
                require(EVENTS.contains(input.event()),"EVENT");
                String event=event(endpoint,input.event());
                if (data) {
                    require(event.equals(event(endpoint,"MESSAGE")),"TRANSPORT");
                    require(wire.length<=limits.bytes() && wire.length<=endpoint.framing().max() &&
                            (!event.equals("UDP") || wire.length<=65507),"LIMIT");
                    if (server().terminal().contains(state)) {status="UNKNOWN";return;}
                    if (event.equals("HTTP")) require(!input.method().isEmpty() && !input.path().isEmpty(),"REQUEST");
                    if (!decode()) {status="UNKNOWN";return;}
                } else require(wire.length==0,"EVENT");
                for (var trigger:plan.triggers) {
                    if (trigger.event().equals(event) && trigger.matches(input,state,message)) {
                        graph=trigger.graph();
                        current=trigger.root().id();
                        return;
                    }
                }
                status=data?"UNKNOWN":"OK";
            } catch (RuntimeException ex) {abort(code(ex));}
        }

        private boolean decode() {
            if (profile==null && endpoint.framing().kind().equals("SINGLE") && wire.length==0) return true;
            Protocol.Split split=LabFraming.split(endpoint.framing(),wire,cancel);
            require(split.status().equals("SUCCESS") && split.remaining()==0,"INCOMPLETE");
            require(split.parts().size()==1,"MULTIPLE");
            var part=split.parts().getFirst();
            if (part.bodyLength()!=wire.length) body=Arrays.copyOfRange(wire,part.bodyOffset(),part.bodyOffset()+part.bodyLength());
            if (profile==null) return true;
            var trial=LabService.decode(profile,"","A",wire,"COMPLETE",cancel);
            if (!trial.status().equals("SUCCESS") || trial.messages().size()!=1 || trial.remaining()!=0) return false;
            var decoded=trial.messages().getFirst().decoded();
            if (!decoded.status().equals("SUCCESS") || decoded.remaining()!=0) return false;
            message=decoded.message();
            for (var field:decoded.fields()) fields.put(field.path(),field.value());
            return true;
        }

        public boolean done() {return !status.equals("RUNNING");}
        public String current() {return current;}
        public String flow() {return graph==null ? "" : graph.flow().id();}
        public Output snapshot() {
            return new Output(status,state,values,replies,trace,close,delay,error,message);
        }

        private void check() {
            if (cancel.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new CancellationException();
        }

        private void abort(String code) {
            status="ERROR";
            error=code;
            state=original;
            values.clear();
            values.putAll(initial);
            replies.clear();
            close=false;
            delay=0;
            current="";
        }

        private String code(RuntimeException ex) {
            if (ex instanceof CancellationException) return "CANCELLED";
            if (ex instanceof ArithmeticException) return "OVERFLOW";
            if (ex instanceof IllegalArgumentException && ex.getMessage()!=null && ex.getMessage().matches("[A-Z_]{1,32}"))
                return ex.getMessage();
            return "ACTION";
        }

        private String lookup(String key) {
            return switch (key) {
                case "text" -> {
                    if (invalidText) yield null;
                    String text=cache.computeIfAbsent("text",k->utf8(body));
                    invalidText=text==null;
                    yield text;
                }
                case "hex" -> cache.computeIfAbsent("hex",k->HexFormat.of().formatHex(body));
                case "size" -> Integer.toString(body.length);
                case "binary" -> Boolean.toString(input.binary());
                case "direction" -> "A";
                case "format" -> cache.computeIfAbsent("format",k->ProtocolDetector.detect(body).format());
                case "state" -> state;
                case "message" -> message.isEmpty() ? null : message;
                case "method" -> input.method();
                case "path" -> input.path();
                default -> {
                    if (key.startsWith("field.")) yield fields.get(key.substring(6));
                    if (key.startsWith("var.")) yield values.get(key.substring(4));
                    if (key.startsWith("query.")) yield input.query().get(key.substring(6));
                    if (key.startsWith("header.")) yield input.headers().get(key.substring(7));
                    yield null;
                }
            };
        }

        private String optional(String source) {
            // Charge partial renders too. An absent last reference must not reset the budget.
            int remaining=4194304-expanded;
            String result=render(source,key->{
                String value=lookup(key);
                if (value!=null) {
                    expanded+=value.length();
                    require(expanded<=4194304,"LIMIT");
                }
                return value;
            },Math.min(2097152,remaining));
            if (result!=null) expanded=4194304-remaining+result.length();
            return result;
        }
        private String expand(String source) {
            String result=optional(source);
            require(result!=null,"MISSING");
            return result;
        }

        private void send(Block b) {
            require(replies.size()<limits.replies(),"LIMIT");
            String format=read(b,"format");
            boolean binary=switch (format) {
                case "ECHO" -> input.binary();
                case "HEX","PROFILE" -> true;
                default -> false;
            };
            byte[] bytes=format.equals("ECHO") ? wire : encode(b,endpoint,profile,this::expand,cancel);
            int http=status(b);
            require(bytes.length==0 || http!=204 && http!=205 && http!=304,"RESPONSE");
            require((sent+=bytes.length)<=limits.bytes() &&
                    (!endpoint.transport().equals("UDP") || bytes.length<=65507),"LIMIT");
            if (transport(endpoint).equals("WS") && !binary) require(utf8(bytes)!=null,"TYPE");
            replies.add(new Reply(bytes,binary,http,contentType(b,binary),delay));
        }

        private void write(Block b) {
            String key=read(b,"name");
            Variable v=plan.variables.get(key);
            String next=switch (b.kind()) {
                case "RESET" -> defaults.get(key);
                case "ADD" -> add(v,values.get(key),expand(read(b,"value")));
                default -> convert(v,expand(read(b,"value")));
            };
            values.put(key,next);
            scope(values,v.scope());
            changed=true;
        }

        private void commit() {
            synchronized (session.lock) {
                check();
                require(generation==session.generation && sharedRevision==revision,"STALE");
                if (changed) {
                    var next=scope(values,"SESSION");
                    if (shared) publish(values);
                    session.local=next;
                    session.state=state;
                }
                session.generation++;
                status=data && replies.isEmpty() && !changed && !close ? "UNKNOWN" : "OK";
                current="";
            }
        }

        public void step() {
            if (done()) return;
            Block b=graph.nodes().get(current);
            String note="",port="NEXT";
            long at=input.now()+delay;
            try {
                check();
                require(trace.size()<limits.steps(),"LIMIT");
                switch (b.kind()) {
                    case "IF" -> {
                        String op=read(b,"op");
                        String left=optional(read(b,"left"));
                        String right=op.equals("PRESENT") || op.equals("ABSENT") ? null : optional(read(b,"right"));
                        note=port=compare(left,op,right)?"YES":"NO";
                    }
                    case "WAIT" -> {
                        delay+=Integer.parseInt(read(b,"ms"));
                        require(delay<=limits.delay(),"LIMIT");
                        note=Long.toString(delay);
                    }
                    case "LOG" -> {
                        note=expand(read(b,"value"));
                        require(note.length()<=512,"LIMIT");
                    }
                    case "STATE" -> {
                        require(!server().terminal().contains(state),"STATE");
                        note=state;
                        state=read(b,"name");
                        changed=true;
                    }
                    case "SET","ADD","RESET" -> {write(b);note=read(b,"name");}
                    case "SEND" -> {send(b);note=read(b,"format");}
                    case "CLOSE" -> close=true;
                    case "FAIL" -> {
                        String code=read(b,"code")+read(b,"value");
                        note=code.isEmpty()?"FAIL":code;
                        abort(note);
                    }
                    default -> { /* Event, POINT or STOP. */ }
                }
                if (!done()) {
                    if (FINAL.contains(b.kind())) commit();
                    else current=graph.exits().get(b.id()).get(port);
                }
            } catch (RuntimeException ex) {
                note=code(ex);
                abort(note);
            }
            trace.add(new Trace(at,flow(),b.id(),b.kind(),state,note));
        }
    }

    /** Preview one static response. Context-dependent blocks require the simulator. */
    public static byte[] preview(Block block,Endpoint endpoint,Protocol.Profile profile) {
        require(block.kind().equals("SEND") &&
                Set.of("TEXT","HEX","JSON","XML","PROFILE").contains(read(block,"format")) &&
                block.params().values().stream().noneMatch(value->value.contains("${")),"FORMAT");
        if (read(block,"format").equals("PROFILE")) require(profile!=null,"PROFILE");
        return encode(block,endpoint,profile,s->s,()->false);
    }
}
