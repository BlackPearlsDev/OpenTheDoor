package openthedoor.desktop;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.stage.Stage;
import openthedoor.scenario.*;

/** Probe the JavaFX queue while the visible server editor remains open during scenario execution. */
public final class ServerDesktopBench {
    private static Workspace ui;
    private static <T>T fx(Callable<T> code)throws Exception{
        var task=new FutureTask<>(code);Platform.runLater(task);
        return task.get(20,TimeUnit.SECONDS);
    }
    private static void waitFor(BooleanSupplier condition)throws Exception{
        for(int i=0;i<300;i++){
            if(fx(condition::getAsBoolean))return;
            Thread.sleep(50);
        }
        throw new AssertionError("Desktop timeout");
    }
    private static void require(boolean value){if(!value)throw new AssertionError();}
    private static void press(String id)throws Exception{
        fx(()->{
            var scene=ui.stage.getScene();
            scene.getRoot().applyCss();
            var control=(Button)scene.lookup("#"+id);
            require(control!=null&&!control.isDisabled());
            control.fire();return null;
        });
        waitFor(ui::idle);
    }
    public static void main(String[] args)throws Exception{
        if(args.length!=1)throw new IllegalArgumentException("Expected a new directory");
        Path root=Files.createDirectory(Path.of(args[0]).toAbsolutePath());
        Platform.startup(()->Platform.setImplicitExit(false));
        try{
            fx(()->{var prefs=new Preferences(root.resolve("desktop.properties"));prefs.layout("expert",true);
                ui=new Workspace(new Stage(),prefs);ui.show();return null;});
            waitFor(()->ui.project()!=null&&ui.idle());
            press("nav-servers");press("sv-demo");
            waitFor(()->ui.stage.getScene().lookup("#sv-canvas")!=null);
            var definition=fx(()->ui.servers.server());
            var fixture=definition.tests().stream().filter(f->f.name().equals("PING")).findFirst().orElseThrow().events().getFirst();
            var original=fixture.body();
            var session=ScenarioEngine.compile(definition).session("READY",Map.of());
            byte[] expected=HexFormat.of().parseHex("000182");
            int batches=100;
            var ticks=new ArrayList<Long>();
            var ended=new CompletableFuture<Long>();
            var started=new CompletableFuture<Long>();
            var completed=new AtomicInteger();
            var heap=new AtomicLong();
            fx(()->{
                ui.async(()->{
                    started.complete(System.nanoTime());
                    for(int i=0;i<batches;i++){
                        for(int j=0;j<1000;j++){
                            var result=session.run(fixture,()->false);
                            if(!result.status().equals("OK")||!result.state().equals("ACTIVE")||result.replies().size()!=1
                                ||!Arrays.equals(expected,result.replies().getFirst().body()))throw new IllegalStateException("Mismatch");
                        }
                        completed.incrementAndGet();
                    }
                    return System.nanoTime();
                },ended::complete,()->ended.completeExceptionally(new IllegalStateException("Scenario")));
                return null;
            });
            long start=started.get(20,TimeUnit.SECONDS);
            while(!ended.isDone()){
                long queued=System.nanoTime();
                long response=fx(System::nanoTime);
                ticks.add(response-queued);
                Runtime vm=Runtime.getRuntime();
                heap.accumulateAndGet(vm.totalMemory()-vm.freeMemory(),Math::max);
                if(response-start>120_000_000_000L)throw new AssertionError("Scenario timeout");
                Thread.sleep(5);
            }
            double seconds=(ended.get()-start)/1e9;
            require(completed.get()==batches&&Arrays.equals(fixture.body(),original)&&!ticks.isEmpty());
            Collections.sort(ticks);
            long count=1000L*batches;
            System.out.printf(Locale.ROOT,"PASS messages=%d seconds=%.3f rate=%.1f/s probes=%d p95_ms=%.3f max_ms=%.3f peak_heap=%d errors=0 remaining=0 original_identical=true%n",
                    count,seconds,count/seconds,ticks.size(),ticks.get((int)Math.ceil(ticks.size()*.95)-1)/1e6,
                    ticks.getLast()/1e6,heap.get());
        }finally{
            fx(()->{if(ui!=null){ui.close();ui.stage.hide();}return null;});
            Platform.exit();
        }
    }
}
