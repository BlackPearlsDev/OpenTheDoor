package openthedoor.desktop;

import java.io.InterruptedIOException;
import java.nio.channels.ClosedByInterruptException;
import java.nio.file.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import java.util.zip.*;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.TextArea;
import javafx.stage.Stage;
import openthedoor.scan.Analysis;
import openthedoor.storage.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic files and projects only. No listener or native capture. */
class ScannerRestartTest {
    @TempDir Path temp;

    private static Path input(Path dir,boolean archive) throws Exception {
        Path path=dir.resolve(archive?"large.apk":"large.bin");
        byte[] chunk=new byte[1<<20];
        if(archive){
            try(var zip=new ZipOutputStream(Files.newOutputStream(path))){
                // Uncompressed blocks let the root progress cross known offsets during member reads.
                zip.setLevel(0);
                zip.putNextEntry(new ZipEntry("assets/sample.bin"));
                for(int i=0;i<8;i++)zip.write(chunk);
            }
        }else try(var out=Files.newOutputStream(path)){
            for(int i=0;i<32;i++)out.write(chunk);
        }
        return path;
    }

    /** Cancel within a known phase, independent of CPU speed, then reuse the same Research. */
    @Test void restartAfterFingerprintAndPayloadCancellation() throws Exception {
        try(var store=new ProjectStore(temp.resolve("workspace"));var executor=Executors.newSingleThreadExecutor()){
            var project=store.create("Scanner","");
            var service=new Research(store,project);
            int runs=0;
            for(boolean archive:new boolean[]{true,false}){
                Path input=input(temp,archive);
                long bytes=Files.size(input);
                for(int i=0;i<4;i++){
                    boolean duringRead=(i%2)==1;
                    var cancelled=executor.submit(()->{
                        var hashDone=new AtomicBoolean();
                        var signal=new AtomicBoolean();
                        try{
                            service.analyze(input,Analysis.Options.DEFAULT,n->{
                                if(!signal.get() && duringRead==hashDone.get() && n>=1<<20){
                                    signal.set(true);
                                    Thread.currentThread().interrupt();
                                }
                                if(n==bytes)hashDone.set(true);
                            });
                            fail("Cancelled input committed");
                        }catch(InterruptedIOException|ClosedByInterruptException|CancellationException expected){
                            assertTrue(signal.get());
                            assertEquals(duringRead,hashDone.get());
                        }
                        return true;
                    });
                    assertTrue(cancelled.get(30,TimeUnit.SECONDS));
                    assertEquals(runs,service.runs().size());
                    var next=executor.submit(()->service.analyze(null,Analysis.Options.DEFAULT,n->{})).get(30,TimeUnit.SECONDS);
                    assertEquals(runs>0,next.cached());
                    assertEquals(++runs,service.runs().size());
                    assertTrue(store.integrity(project));
                }
                Files.delete(input);
            }
        }
    }

    /** Verify safety independently of whether cancellation happened during actual SQLite work. */
    @Test void sidecarsMustBeRegularAndDatabaseMustExist() throws Exception {
        try(var store=new ProjectStore(temp.resolve("workspace"))){
            var project=store.create("Guard","");
            var db=project.database();
            for(String suffix:new String[]{"-shm","-wal","-journal"}){
                Path directory=Files.createDirectory(db.resolveSibling(db.getFileName()+suffix));
                try{
                    var denial=assertThrows(java.sql.SQLException.class,()->{
                        try(var connection=store.connect(project)){fail("Unsafe SQLite sidecar accepted");}
                    });
                    assertEquals("Invalid project file",denial.getCause().getMessage());
                }finally{Files.delete(directory);}
                assertTrue(store.integrity(project));
            }
            Files.delete(db);
            assertThrows(java.sql.SQLException.class,()->{
                try(var connection=store.connect(project)){fail("Missing database accepted");}
            });
            assertTrue(Files.notExists(db));
        }
    }

    /** Exercise the scanner cache lookup in parallel with reads made by Investigation. */
    @Test void sampleAndInvestigationShareProject() throws Exception {
        try(var store=new ProjectStore(temp.resolve("workspace"));var executor=Executors.newSingleThreadExecutor()){
            var project=store.create("Investigation","");
            var service=new Research(store,project);
            var first=service.analyze(null,Analysis.Options.DEFAULT,v->{});
            var book=new Inquiries(store,project);
            long id=book.pin(first.id(),0,"Probe");
            int count=Integer.getInteger("otd.scannerRaceRounds",8);
            for(int i=1;i<=count;i++){
                var child=executor.submit(()->service.analyze(null,Analysis.Options.DEFAULT,v->{}));
                assertEquals(1,book.list().size());
                assertEquals(1,book.links(id).size());
                assertFalse(service.runs().isEmpty());
                assertFalse(service.evidence(first.id()).isEmpty());
                assertTrue(child.get(30,TimeUnit.SECONDS).cached());
                assertEquals(i+1,service.runs().size());
            }
            assertTrue(store.integrity(project));
        }
    }

    /** Run in a separate JVM because WorkspaceTest starts and exits its own FX runtime. */
    @Test
    @EnabledIfSystemProperty(named="otd.ui",matches="true")
    void desktopRestartsSwitchAndShutdown() throws Exception {
        var javaExe=Path.of(System.getProperty("java.home"),"bin","java");
        Path log=temp.resolve("scanner.log");
        var builder=new ProcessBuilder(javaExe.toString(),"-Dstdout.encoding=UTF-8","-Dstderr.encoding=UTF-8","-cp",System.getProperty("java.class.path"),
                ScannerRestartTest.class.getName(),temp.toString(),System.getProperty("otd.restartRounds","4"));
        builder.environment().put("OPENTHEDOOR_HOME",temp.toString());
        var child=builder.redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try{
            assertTrue(child.waitFor(120,TimeUnit.SECONDS),()->"Child did not exit "+log);
            String output=new String(Files.readAllBytes(log),java.nio.charset.StandardCharsets.UTF_8);
            assertEquals(0,child.exitValue(),output);
            assertTrue(output.contains("PASS restarts="),output);
        }finally{
            if(child.isAlive())child.destroyForcibly().waitFor();
        }
    }

    private static <T> T fx(Callable<T> code) throws Exception {
        var task=new FutureTask<>(code);
        Platform.runLater(task);
        return task.get(15,TimeUnit.SECONDS);
    }

    private static void waitFor(BooleanSupplier done) throws Exception {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(15);
        do{
            if(fx(done::getAsBoolean))return;
            Thread.sleep(15);
        }while(System.nanoTime()<end);
        fail("No completion on FX thread");
    }

    private static String log(Workspace ui){
        return ((TextArea)ui.stage.getScene().lookup("#console")).getText();
    }

    private static void cancel(Workspace ui,Path input) {
        ui.analyzer.start(input);
        ui.stage.getScene().getRoot().applyCss();
        var button=(Button)ui.stage.getScene().lookup("#cancelScan");
        assertNotNull(button);
        assertFalse(button.isDisabled());
        button.fire();
        assertTrue(ui.analyzer.busy());
        assertFalse(ui.canSwitch());
    }

    public static void main(String[] args) throws Exception {
        var dir=Path.of(args[0]);
        int rounds=Integer.parseInt(args[1]);
        var file=input(dir,false);
        var archive=input(dir,true);
        Platform.startup(()->Platform.setImplicitExit(false));
        var error=new AtomicReference<Throwable>();
        var ui=fx(()->{
            Thread.currentThread().setUncaughtExceptionHandler((thread,t)->error.compareAndSet(null,t));
            var app=new Workspace(new Stage(),new Preferences(dir.resolve("preferences.properties")));
            app.show();
            return app;
        });
        try{
            waitFor(()->ui.project()!=null && ui.idle());
            var store=ui.store();
            var first=ui.project();
            var other=store.create("Second","");
            var service=new Research(store,first);
            var original=service.analyze(null,Analysis.Options.DEFAULT,n->{});
            new Inquiries(store,first).pin(original.id(),0,"Draft");
            for(int i=0;i<rounds;i++){
                boolean queued=(i%2)==1;
                var source=queued?archive:file;
                var editor=fx(()->{
                    ((TextArea)ui.stage.getScene().lookup("#console")).clear();
                    cancel(ui,source);
                    ui.select(()->other);
                    if(queued)ui.analyzer.start(null);
                    ui.navigate("investigation");
                    ui.stage.getScene().getRoot().applyCss();
                    return ui.stage.getScene().lookup("#inquiryTitle");
                });
                assertNotNull(editor);
                waitFor(ui::idle);
                assertEquals(first.id(),ui.project().id());
                if(!queued){
                    assertEquals(i+1,service.runs().size(),fx(()->log(ui)));
                    editor=fx(()->{
                        ui.analyzer.start(null);
                        ui.navigate("investigation");
                        ui.stage.getScene().getRoot().applyCss();
                        return ui.stage.getScene().lookup("#inquiryTitle");
                    });
                    waitFor(ui::idle);
                }
                assertNotNull(editor);
                assertSame(editor,fx(()->ui.stage.getScene().lookup("#inquiryTitle")));
                assertEquals(i+2,service.runs().size(),fx(()->log(ui)));
                assertTrue(service.runs().getFirst().cached());
                assertTrue(fx(()->log(ui).contains(ui.t("cancelled"))
                        && log(ui).contains(ui.t("analysisSaved")) && !log(ui).contains(ui.t("operationError"))),
                        fx(()->log(ui)));
                assertTrue(store.integrity(first));
            }
            fx(()->{ui.select(()->other);return null;});
            waitFor(()->ui.idle()&&ui.project().id().equals(other.id()));
            assertFalse(fx(ui.analyzer::hasResults));
            fx(()->{ui.analyzer.start(null);return null;});
            waitFor(ui::idle);
            assertEquals(1,new Research(store,other).runs().size());
            assertEquals(rounds+1,service.runs().size());
            fx(()->{
                cancel(ui,archive);
                ui.analyzer.start(null);
                ui.close();
                ui.stage.hide();
                return null;
            });
            // Wait for the workspace shutdown executor to release the project lock.
            long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(15);
            while(true){
                ProjectStore reopened;
                try{reopened=new ProjectStore(dir.resolve("workspace"));}
                catch(java.io.UncheckedIOException locked){
                    if(System.nanoTime()>=end)throw locked;
                    Thread.sleep(20);
                    continue;
                }
                try(reopened){
                    assertEquals(1,new Research(reopened,reopened.open(other.id())).runs().size());
                    assertTrue(reopened.integrity(reopened.open(first.id())));
                }
                break;
            }
            Files.delete(archive);
            Files.delete(file);
            assertNull(error.get());
            System.out.printf("PASS restarts=%d sameTick=%d switch=1 close=1%n",rounds,rounds/2);
        }finally{
            fx(()->{ui.close();ui.stage.hide();return null;});
            Platform.exit();
        }
    }
}
