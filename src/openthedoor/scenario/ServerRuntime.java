package openthedoor.scenario;

import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.concurrent.CompletableFuture;
import openthedoor.storage.ServerStore;
import openthedoor.network.NetworkService;
import static openthedoor.scenario.Scenario.*;

/** A pinned run. Only explicitly opted-in persistent values cross its lifetime. */
public final class ServerRuntime implements AutoCloseable {
    private final ServerStore db;
    private final ScenarioEngine engine;
    private final LiveServer live;
    private final boolean persist;
    private final long at=System.currentTimeMillis();
    private boolean closed;

    public ServerRuntime(ServerStore db,Server definition,NetworkService network,boolean raw,boolean persistence,
                         String certificate,char[] password)throws Exception{
        this(db,definition,network,raw,persistence,certificate,password,new CompletableFuture<>());
    }
    public ServerRuntime(ServerStore db,Server definition,NetworkService network,boolean raw,boolean persistence,
                         String certificate,char[] password,CompletableFuture<Void> cancel)throws Exception{
        this.db=db;
        this.persist=persistence;
        try{
            if(!saved(db,definition))throw new IllegalArgumentException("SAVE_FIRST");
            engine=ScenarioEngine.compile(definition);
            if(persistence){
                var values=new LinkedHashMap<String,String>();
                for(var entry:db.items(definition.id()))
                    if(entry.collection().equals("_runtime"))values.put(entry.key(),entry.value());
                engine.restore(values);
            }
            live=LiveServer.start(network,engine,raw,certificate,password,cancel);
        }finally{if(password!=null)Arrays.fill(password,'\0');}
    }
    public static boolean saved(ServerStore db,Server definition){
        return db.saved(definition);
    }
    public static Run test(ServerStore db,Server definition,BooleanSupplier cancel){
        long at=System.currentTimeMillis();
        var results=ScenarioTests.run(definition,cancel);
        var run=new Run(0,definition.id(),definition.version(),at,"TEST",ScenarioTests.status(results),"",results);
        return saved(db,definition)?db.record(run):run;
    }
    public LiveServer live(){return live;}
    public Server server(){return engine.server();}
    @Override public synchronized void close(){
        if(closed)return;
        live.close();
        var stats=live.stats();
        String status=stats.incomplete()>0||stats.rejected()>0?"PARTIAL":stats.errors()>0?"ERROR":"STOPPED";
        var trace=new StringBuilder(stats.toString());
        for(var e:live.history()){
            String line="\n"+e.at()+"  "+e.listener()+" #"+e.connection()+"  "+e.event()+"  "+e.flow()+"  "+e.message()+
                "  "+e.state()+"  "+e.status()+"  "+e.error()+"  "+(e.nanos()/1000)+" µs";
            if(trace.length()+line.length()>64000){trace.append("\n…");break;}
            trace.append(line);
        }
        db.record(new Run(0,server().id(),server().version(),at,"LIVE",status,trace.toString(),List.of()),
            Map.of("received",stats.received(),"sent",stats.sent(),"unknown",stats.unknown(),"errors",stats.errors(),
                "rejected",stats.rejected(),"incomplete",stats.incomplete(),"nanos",stats.nanos()),persist?engine.persistent():null);
        closed=true;
    }
}
