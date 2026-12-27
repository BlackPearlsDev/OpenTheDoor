import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import openthedoor.scenario.*;
import static openthedoor.scenario.Scenario.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Isolated scenario interpreter. No listeners, project store or JavaFX launch. */
public final class ScenarioBench {
    static long used() {
        Runtime rt=Runtime.getRuntime();
        return rt.totalMemory()-rt.freeMemory();
    }
    static void require(boolean result) { if (!result) throw new AssertionError("integrity"); }

    record Totals(int responses,int errors,int incomplete,long heap) {}
    static Totals worker(ScenarioEngine engine,String mode,int count,long[] samples,int offset) {
        ScenarioEngine.Session session=engine.session(mode.equals("PROFILE") ? "ACTIVE" : "",Map.of());
        Input in=engine.server().tests().getFirst().events().getFirst();
        if (mode.equals("PROFILE")) in=engine.server().tests().get(2).events().get(3);
        if (mode.equals("PARTIAL")) in=engine.server().tests().getLast().events().getFirst();
        if (mode.equals("OVER_LIMIT"))
            in=new Input("main","MESSAGE",new byte[65537],"","",Map.of(),Map.of(),true,0);
        int responses=0,errors=0,incomplete=0;
        long heap=used();
        for (int i=0;i<count;i++) {
            long start=System.nanoTime();
            Output out=session.run(in,()->false);
            samples[offset+i]=System.nanoTime()-start;
            if ((i & 255)==0) heap=Math.max(heap,used());
            responses+=out.replies().size();
            if (out.status().equals("ERROR")) errors++;
            if (out.error().equals("INCOMPLETE")) incomplete++;
            switch (mode) {
                case "PROFILE" -> {
                    require(out.status().equals("OK") && out.message().equals("INC") && out.state().equals("ACTIVE"));
                    require(out.values().get("count").equals(Integer.toString(i+1)));
                    byte[] wire=out.replies().getFirst().body();
                    require(wire.length==7 && wire[0]==0 && wire[1]==5 && wire[2]==(byte)131 &&
                            java.nio.ByteBuffer.wrap(wire).getInt(3)==i+1);
                }
                case "ERROR" -> require(out.error().equals("DEMO_ERROR") && out.replies().isEmpty());
                case "PARTIAL" -> require(out.error().equals("INCOMPLETE") && out.replies().isEmpty());
                case "OVER_LIMIT" -> require(out.error().equals("LIMIT") && out.replies().isEmpty());
                default -> {
                    require(out.status().equals("OK") && out.replies().size()==1);
                    require(Arrays.equals(out.replies().getFirst().body(),"PONG\r\n".getBytes(UTF_8)));
                    if (mode.equals("DELAY")) require(out.delay()==25 && out.replies().getFirst().delay()==25);
                }
            }
        }
        return new Totals(responses,errors,incomplete,heap);
    }

    static Server delayed(Server s) {
        Flow f=s.flows().getFirst();
        List<Block> blocks=new ArrayList<>(f.nodes());
        blocks.add(new Block("pause","WAIT","",0,0,Map.of("ms","25")));
        List<Edge> edges=new ArrayList<>();
        for (Edge e:f.edges()) if (e.port().equals("YES")) {
            edges.add(new Edge(e.from(),"YES","pause"));
            edges.add(new Edge("pause","NEXT",e.to()));
        } else edges.add(e);
        return new Server(s.format(),s.id(),s.name(),s.description(),s.author(),s.version(),s.listeners(),s.profiles(),
                List.of(new Flow(f.id(),f.name(),f.listener(),f.priority(),blocks,edges)),
                s.variables(),s.states(),s.initial(),s.terminal(),s.tests(),s.limits());
    }

    static void run(String mode,int count,int clients,int instances) throws Exception {
        Server s=ScenarioKit.template(switch (mode) {
            case "PROFILE","PARTIAL" -> "DEMO";
            case "ERROR" -> "ERRORS";
            default -> "PING_PONG";
        });
        if (mode.equals("DELAY")) s=delayed(s);
        var engines=new ArrayList<ScenarioEngine>();
        for (int i=0;i<instances;i++) engines.add(ScenarioEngine.compile(s));
        require(count%clients==0);
        long[] samples=new long[count];
        int responses=0,errors=0,incomplete=0;
        long start=System.nanoTime(),heap=used();
        try (var pool=Executors.newFixedThreadPool(clients)) {
            var results=new ArrayList<Future<Totals>>();
            for (int i=0;i<clients;i++) {
                int offset=i*(count/clients);
                var engine=engines.get(i%instances);
                results.add(pool.submit(()->worker(engine,mode,count/clients,samples,offset)));
            }
            for (var result:results) {
                var t=result.get();
                responses+=t.responses();
                errors+=t.errors();
                incomplete+=t.incomplete();
                heap=Math.max(heap,t.heap());
            }
        }
        double sec=(System.nanoTime()-start)/1e9;
        Arrays.sort(samples);
        System.out.printf(Locale.ROOT,"%s %d %d %d %.3f %.0f %.2f %.2f %.2f %.1f %d %d %d PASS%n",
                mode,count,clients,instances,sec,count/sec,samples[count/2]/1e3,samples[count*95/100]/1e3,
                samples[count*99/100]/1e3,heap/1048576d,responses,errors,incomplete);
    }

    static void cancel() throws Exception {
        var engine=ScenarioEngine.compile(ScenarioKit.template("PING_PONG"));
        var session=engine.session();
        var input=engine.server().tests().getFirst().events().getFirst();
        var cancel=new AtomicBoolean();
        var busy=new CountDownLatch(1);
        try (var pool=Executors.newSingleThreadExecutor()) {
            var task=pool.submit(()->{
                for (int i=0;i<1000000;i++) {
                    if (i==1000) busy.countDown();
                    var out=session.run(input,cancel::get);
                    if (out.status().equals("ERROR")) {
                        require(out.error().equals("CANCELLED") && out.replies().isEmpty());
                        return i;
                    }
                    require(out.replies().size()==1);
                }
                throw new AssertionError("cancel missed");
            });
            require(busy.await(10,TimeUnit.SECONDS));
            long start=System.nanoTime();
            cancel.set(true);
            int done=task.get(10,TimeUnit.SECONDS);
            System.out.printf(Locale.ROOT,"cancel completed=%d observed_us=%.2f PASS%n",done,(System.nanoTime()-start)/1e3);
        }
    }

    public static void main(String[] args) throws Exception {
        System.out.println("mode n clients engines s events/s p50_us p95_us p99_us sampled_heap_MiB replies errors incomplete integrity");
        run("WARMUP",20000,1,1);
        for (int count:new int[]{1000,10000,100000,1000000}) run("PING",count,1,1);
        run("PING",100000,8,2);
        run("PROFILE",10000,4,2);
        run("DELAY",10000,1,1);
        run("ERROR",10000,1,1);
        run("PARTIAL",10000,1,1);
        run("OVER_LIMIT",1000,4,1);
        cancel();
    }
}
