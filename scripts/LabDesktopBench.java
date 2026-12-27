package openthedoor.desktop;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.stage.Stage;
import openthedoor.lab.*;

/** Probe the JavaFX queue while the visible designer's workspace executor decodes synthetic batches. */
public final class LabDesktopBench {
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
            press("nav-lab");press("lab-demo");
            waitFor(()->ui.stage.getScene().lookup("#lab-values") instanceof TableView<?> table&&table.getItems().size()==4);
            var fixture=HexFormat.of().parseHex("0008011100044e6f7661".repeat(1000));
            var original=fixture.clone();
            var service=new LabService(ui.store(),ui.project());
            var profile=service.db.profiles(false).getFirst();
            int batches=250;
            var ticks=new ArrayList<Long>();
            var ended=new CompletableFuture<Long>();
            var started=new CompletableFuture<Long>();
            var completed=new AtomicInteger();
            var heap=new AtomicLong();
            fx(()->{
                ui.async(()->{
                    started.complete(System.nanoTime());
                    for(int i=0;i<batches;i++){
                        var result=LabService.decode(profile,"","A",fixture,"COMPLETE",()->false);
                        if(!"SUCCESS".equals(result.status())||result.remaining()!=0||result.messages().size()!=1000)
                            throw new IllegalStateException("Frame count");
                        for(int j=0;j<1000;j++){
                            var read=result.messages().get(j);
                            var value=read.decoded().fields().get(3);
                            if(read.bodyOffset()!=j*10+2||read.decoded().remaining()!=0||value.offset()!=4||
                               !value.value().equals("Nova"))throw new IllegalStateException("Mismatch");
                        }
                        completed.incrementAndGet();
                    }
                    return System.nanoTime();
                },ended::complete,()->ended.completeExceptionally(new IllegalStateException("Decode")));
                return null;
            });
            long start=started.get(20,TimeUnit.SECONDS);
            while(!ended.isDone()){
                long queued=System.nanoTime();
                long response=fx(System::nanoTime);
                ticks.add(response-queued);
                Runtime vm=Runtime.getRuntime();
                heap.accumulateAndGet(vm.totalMemory()-vm.freeMemory(),Math::max);
                if(response-start>120_000_000_000L)throw new AssertionError("Decode timeout");
                Thread.sleep(5);
            }
            double seconds=(ended.get()-start)/1e9;
            require(completed.get()==batches&&Arrays.equals(fixture,original)&&!ticks.isEmpty());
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
