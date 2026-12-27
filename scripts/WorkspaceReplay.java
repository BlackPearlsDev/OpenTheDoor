package openthedoor.desktop;

import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.control.*;
import javafx.stage.Stage;
import openthedoor.storage.Sessions;

import javax.imageio.ImageIO;
import java.nio.file.*;
import java.util.Locale;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

/** Desktop acceptance on the generated million-row benchmark. Requires the Windows JavaFX desktop. */
public final class WorkspaceReplay {
    private static Workspace ui;
    private static <T> T fx(Callable<T> code) throws Exception {
        var task=new FutureTask<>(code);
        Platform.runLater(task);
        return task.get(15,TimeUnit.SECONDS);
    }
    private static void waitFor(BooleanSupplier condition) throws Exception {
        for(int i=0;i<500;i++) {
            if(fx(() -> {
                ui.stage.getScene().getRoot().applyCss();
                return condition.getAsBoolean();
            })) return;
            Thread.sleep(10);
        }
        throw new AssertionError("Desktop did not show the expected capture");
    }
    private static TableView<?> table(String id) { return (TableView<?>)ui.stage.getScene().lookup("#"+id); }
    private static void press(String id) throws Exception {
        fx(() -> {
            Button button=(Button)ui.stage.getScene().lookup("#"+id);
            if(button.isDisabled()) throw new AssertionError(id);
            button.fire();
            return null;
        });
    }
    public static void main(String[] args) throws Exception {
        var dir=Path.of(args[0]).toAbsolutePath().normalize();
        if (!Files.isRegularFile(dir.resolve("results.csv")) || !Files.isRegularFile(dir.resolve("CaptureBench.class"))
                || !Files.isDirectory(dir.resolve("1000000/projects"))) throw new IllegalArgumentException("Expected a complete benchmark");
        var prefs=new Preferences(Files.createTempDirectory(dir,"ui-").resolve("desktop.properties"));
        prefs.layout("expert",true);
        prefs.change(true,false);
        prefs.remember(dir.resolve("1000000"),"");
        long start=System.nanoTime();
        Platform.startup(() -> Platform.setImplicitExit(false));
        try {
            fx(() -> {
                ui=new Workspace(new Stage(),prefs);
                ui.show();
                return null;
            });
            waitFor(() -> ui.project()!=null && ui.idle());
            long opened=System.nanoTime();
            press("nav-sessions");
            waitFor(() -> table("sessionsTable").getItems().size()==1);
            fx(() -> {
                var table=table("sessionsTable");
                if(((Sessions.Summary)table.getItems().getFirst()).recorded()!=1_000_000) throw new AssertionError();
                table.getSelectionModel().selectFirst();
                return null;
            });
            press("sessionOpen");
            waitFor(() -> table("sessionEvents").getItems().size()==50);
            long last=System.nanoTime();
            press("sessionEvents-lastPage");
            waitFor(() -> table("sessionEvents").getItems().size()==50 &&
                    ((Sessions.Event)table("sessionEvents").getItems().getLast()).seq()==1_000_000);
            long done=System.nanoTime();
            fx(() -> {
                ImageIO.write(SwingFXUtils.fromFXImage(ui.stage.getScene().snapshot(null),null),
                        "png",dir.resolve("million.png").toFile());
                return null;
            });
            System.out.printf(Locale.ROOT,"PASS | workspace %.1f ms | last page available %.1f ms | seq 1000000 | page size 50%n",
                    (opened-start)/1e6,(done-last)/1e6);
        } finally {
            fx(() -> {
                if(ui!=null) {
                    ui.close();
                    ui.stage.close();
                }
                return null;
            });
            Platform.exit();
        }
    }
}
