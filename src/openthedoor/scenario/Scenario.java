package openthedoor.scenario;

import java.util.*;
import openthedoor.lab.Protocol;

/** Private, versioned data shared between the graph, compiler, simulator, runtime and storage. */
public final class Scenario {
    private Scenario(){}
    public static final String FORMAT="otd.scenario/1";
    public record Server(String format,String id,String name,String description,String author,int version,List<Endpoint> listeners,List<Protocol.Profile> profiles,List<Flow> flows,List<Variable> variables,List<String> states,String initial,List<String> terminal,List<Fixture> tests,Limits limits) {
        public Server {listeners=List.copyOf(listeners);profiles=List.copyOf(profiles);flows=List.copyOf(flows);variables=List.copyOf(variables);states=List.copyOf(states);terminal=List.copyOf(terminal);tests=List.copyOf(tests);}
        public Server version(int n){return new Server(format,id,name,description,author,n,listeners,profiles,flows,variables,states,initial,terminal,tests,limits);}
        public Server identity(String key,String title){return new Server(format,key,title,description,author,1,listeners,profiles,flows,variables,states,initial,terminal,tests,limits);}
        public Server withTests(List<Fixture> suite){return new Server(format,id,name,description,author,version,listeners,profiles,flows,variables,states,initial,terminal,suite,limits);}
        public Endpoint endpoint(String key){return listeners.stream().filter(e->e.id().equals(key)).findFirst().orElseThrow(()->new IllegalArgumentException("LISTENER"));}
    }
    public record Endpoint(String id,String name,String transport,int port,String path,int timeout,String profile,int revision,Protocol.Framing framing) {}
    public record Flow(String id,String name,String listener,int priority,List<Block> nodes,List<Edge> edges) {
        public Flow {nodes=List.copyOf(nodes);edges=List.copyOf(edges);}
    }
    public record Block(String id,String kind,String title,int x,int y,Map<String,String> params) {
        public Block {params=Map.copyOf(params);}
    }
    public record Edge(String from,String port,String to) {}
    public record Variable(String name,String scope,String type,String initial) {}
    public record Limits(int steps,int replies,int bytes,int delay,int sessions) {
        public static Limits defaults(){return new Limits(128,8,65536,5000,64);}
    }
    public record Input(String listener,String event,byte[] body,String method,String path,Map<String,String> query,Map<String,String> headers,boolean binary,long now) {
        public Input {query=Map.copyOf(query);headers=Map.copyOf(headers);body=body.clone();}
        @Override public byte[] body(){return body.clone();}
        @Override public boolean equals(Object other){
            return other instanceof Input x && Arrays.equals(body,x.body) && Objects.equals(listener,x.listener)
                    && Objects.equals(event,x.event)
                    && Objects.equals(method,x.method)
                    && Objects.equals(path,x.path)
                    && Objects.equals(query,x.query)
                    && Objects.equals(headers,x.headers)
                    && Objects.equals(binary,x.binary)
                    && Objects.equals(now,x.now);
        }
        @Override public int hashCode(){return Objects.hash(listener,event,Arrays.hashCode(body),method,path,query,headers,binary,now);}
    }
    public record Fixture(String name,String state,Map<String,String> initial,List<Input> events,List<Expect> checks,int maxMillis) {
        public Fixture {initial=Map.copyOf(initial);events=List.copyOf(events);checks=List.copyOf(checks);}
    }
    public record Expect(String kind,String key,String value) {}
    public record Problem(String severity,String flow,String node,String code,String detail) {}
    public record Reply(byte[] body,boolean binary,int status,String contentType,long delay) {
        public Reply {body=body.clone();}
        @Override public byte[] body(){return body.clone();}
        @Override public boolean equals(Object other){
            return other instanceof Reply x && Arrays.equals(body,x.body) && Objects.equals(binary,x.binary)
                    && Objects.equals(status,x.status)
                    && Objects.equals(contentType,x.contentType)
                    && Objects.equals(delay,x.delay);
        }
        @Override public int hashCode(){return Objects.hash(Arrays.hashCode(body),binary,status,contentType,delay);}
    }
    public record Trace(long at,String flow,String node,String kind,String state,String note) {}
    public record Output(String status,String state,Map<String,String> values,List<Reply> replies,List<Trace> trace,boolean close,long delay,String error,String message) {
        public Output {values=Map.copyOf(values);replies=List.copyOf(replies);trace=List.copyOf(trace);}
    }
    public record Result(String name,String status,long micros,String expected,String actual,String error) {}
    public record Run(long id,String server,int version,long at,String kind,String status,String note,List<Result> results) {
        public Run {results=List.copyOf(results);}
        public Run id(long key){return new Run(key,server,version,at,kind,status,note,results);}
    }
    public record Item(String collection,String key,String type,String value) {}
}
