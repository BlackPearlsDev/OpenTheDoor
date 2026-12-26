package openthedoor.desktop;

import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.stage.Window;
import openthedoor.storage.Project;
import org.junit.jupiter.api.Assertions;

import javax.imageio.ImageIO;
import java.nio.file.Path;
import java.util.concurrent.*;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

final class ProjectsWorkflow {
    private final Workspace ui;
    private ProjectsWorkflow(Workspace ui) { this.ui=ui; }

    static void check(Workspace ui) throws Exception { new ProjectsWorkflow(ui).run(); }

    static void fragments(Workspace ui) throws Exception {
        new ProjectsWorkflow(ui).modal("summaryGuide", scene ->
                ((Button) scene.lookup("#guide-FRAGMENT")).fire());
    }

    static void guide(Workspace ui) throws Exception {
        new ProjectsWorkflow(ui).modal("summaryGuide", scene -> {
            var button = (Button) scene.lookup("#guideFile0");
            assertNotNull(button);
            button.fire();
        });
    }

    static void settings(Workspace ui) throws Exception {
        new ProjectsWorkflow(ui).modal("expert", scene -> {
            var depth = (TextField) scene.lookup("#depth");
            depth.setText("9");
            var apply = (Button) scene.lookup("#applySettings");
            apply.fire();
            assertTrue(scene.getWindow().isShowing());
            ((Button) scene.lookup("#defaultSettings")).fire();
            assertEquals("2", depth.getText());
            ((TextArea) scene.lookup("#signatures")).setText("example.test=API");
            apply.fire();
        });
    }

    static void stringPrivacy(Workspace ui) throws Exception {
        new ProjectsWorkflow(ui).modal("exportStrings", scene -> {
            assertFalse(((CheckBox) scene.lookup("#includeValues")).isSelected());
            scene.getWindow().hide();
        });
    }

    private void run() throws Exception {
        var original=ui.project();
        var home=ui.store().root();
        fx(() -> ui.navigate("projects"));
        ready();
        snapshot("projects-fr");
        fx(() -> ((TabPane)scene().lookup(".tab-pane")).getSelectionModel().select(2));
        snapshot("storage-fr");
        fx(() -> ((TabPane)scene().lookup(".tab-pane")).getSelectionModel().select(0));
        modal("newProject", d -> {
            ((TextField)d.lookup("#projectName")).setText("Alpha");
            ((TextArea)d.lookup("#projectNotes")).setText("Mémo");
            ((Button)d.lookup("#saveProject")).fire();
        });
        ready();
        assertEquals("Alpha",ui.project().name());
        String id=ui.project().id();
        modal("editProject", d -> {
            ((TextField)d.lookup("#projectName")).setText("Bêta");
            ((Button)d.lookup("#saveProject")).fire();
        });
        ready();
        assertEquals("Bêta",ui.project().name());
        assertEquals(id,ui.project().id());
        modal("deleteProject",d -> d.getWindow().hide());
        ready();
        assertEquals(2,ui.store().list().size());
        modal("archiveProject",d -> ((Button)d.lookup("#confirmProject")).fire());
        ready();
        assertEquals(original.id(),ui.project().id());
        assertTrue(ui.store().open(id).archived());
        fx(() -> {
            var picker=(ComboBox<?>)scene().lookup("#projectList");
            int index=0;
            while (!((Project)picker.getItems().get(index)).id().equals(id)) index++;
            picker.getSelectionModel().select(index);
            ((Button)scene().lookup("#openProject")).fire();
        });
        ready();
        assertFalse(ui.project().archived());
        assertEquals(id,ui.project().id());
        var other=home.resolveSibling("Autre espace");
        fx(() -> ui.chooseWorkspace(other));
        ready();
        assertEquals(other,ui.store().root());
        assertNotEquals(id,ui.project().id());
        fx(() -> ui.chooseWorkspace(home));
        ready();
        assertEquals(id,ui.project().id());
        assertEquals("Mémo",ui.project().notes());
        assertEquals(1,ui.store().summary(original).runs());
        modal("deleteProject",d -> ((Button)d.lookup("#confirmProject")).fire());
        ready();
        assertEquals(1,ui.store().list().size());
        assertEquals(original.id(),ui.project().id());
        assertEquals(2,new openthedoor.storage.Sessions(original).totals().sessions());
        modal("duplicate", d -> {
            ((TextField)d.lookup(".text-field")).setText("Copie");
            var pane = (DialogPane)d.getRoot();
            var ok = pane.getButtonTypes().stream().filter(b -> b.getButtonData()==ButtonBar.ButtonData.OK_DONE)
                    .findFirst().orElseThrow();
            ((Button)pane.lookupButton(ok)).fire();
        });
        ready();
        assertEquals("Copie",ui.project().name());
        assertEquals(original.port(),ui.project().port());
        assertEquals(0,new openthedoor.storage.Sessions(ui.project()).totals().sessions());
        modal("codex", d -> d.getWindow().hide());
        ready();
        modal("deleteProject",d -> ((Button)d.lookup("#confirmProject")).fire());
        ready();
        assertEquals(original.id(),ui.project().id());
    }

    private Scene scene() { return ui.stage.getScene(); }
    private void snapshot(String name) throws Exception {
        fx(() -> {
            try {
                ImageIO.write(SwingFXUtils.fromFXImage(scene().snapshot(null),null),"png",
                        Path.of("target","ui-checks",name+".png").toFile());
            } catch (Exception ex) { Assertions.fail(ex); }
        });
    }

    private void modal(String button,Consumer<Scene> work) throws Exception {
        var result=new CompletableFuture<Void>();
        fx(() -> {
            scene().getRoot().applyCss();
            Platform.runLater(() -> {
                Window dialog=null;
                try {
                    dialog=Window.getWindows().stream().filter(w -> w.isShowing() && w!=ui.stage
                            && w.getScene().getRoot() instanceof DialogPane).findFirst().orElseThrow();
                    work.accept(dialog.getScene());
                    result.complete(null);
                } catch (Throwable ex) {
                    result.completeExceptionally(ex);
                    if (dialog!=null) dialog.hide();
                }
            });
            ((Button)scene().lookup("#"+button)).fire();
        });
        result.get(5,TimeUnit.SECONDS);
    }

    private void ready() throws Exception {
        for(int i=0;i<200;i++) {
            var done=new FutureTask<>(ui::idle);
            Platform.runLater(done);
            if(done.get(5,TimeUnit.SECONDS)) return;
            Thread.sleep(25);
        }
        fail("UI did not settle");
    }

    private void fx(Runnable work) throws Exception {
        var done=new FutureTask<Void>(work,null);
        Platform.runLater(done);
        done.get(10,TimeUnit.SECONDS);
    }
}
