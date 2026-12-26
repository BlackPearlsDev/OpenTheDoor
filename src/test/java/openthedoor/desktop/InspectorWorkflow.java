package openthedoor.desktop;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Node;
import javafx.scene.control.*;
import javax.imageio.ImageIO;
import openthedoor.storage.InspectionService.*;
import static org.junit.jupiter.api.Assertions.*;

/** Exercises the packaged controls with a local synthetic recording and temporary preferences. */
final class InspectorWorkflow {
    private final WorkspaceTest test;
    private final Workspace ui;
    private InspectorWorkflow(WorkspaceTest test){this.test=test;ui=test.ui;}

    static void check(WorkspaceTest test)throws Exception{
        var suite=new InspectorWorkflow(test);
        suite.demo();
        suite.layouts();
        suite.follow();
        suite.persist();
    }

    private void demo()throws Exception{
        press("nav-inspector");
        await(ui::idle);
        press("pi-demo");
        await(()->ui.idle()&&table("pi-table").getItems().size()>=17);
        run(()->{
            assertFalse(checked("pi-reveal"));
            assertFalse(find("pi-reader").isVisible());
            assertEquals(0,lines());
            assertEquals(1,((Entry)table("pi-table").getItems().getFirst()).flow());
            assertTrue(table("pi-table").isTableMenuButtonVisible());
            assertNotNull(find("pi-overview"));
        });
        test.capture("inspector-hidden");
        press("pi-reveal");
        await(()->ui.idle()&&find("pi-reader").isVisible()&&lines()>0);
        run(()->{
            tabs().getSelectionModel().select(1);
            ui.stage.getScene().getRoot().applyCss();
            var fields=(TreeView<?>)find("pi-tree");
            assertTrue(fields.getExpandedItemCount()>1);
            fields.getSelectionModel().select(1);
            assertFalse(find("pi-copy").isDisabled());
            tabs().getSelectionModel().select(2);
            ui.stage.getScene().getRoot().applyCss();
            assertFalse(((TextArea)find("pi-numbers")).getText().isBlank());
            tabs().getSelectionModel().select(1);
        });
    }

    private void layouts()throws Exception{
        var output=new ArrayList<String>();
        output.add("stage,scene,viewport,table,visibleColumns,hex,console");
        if(!fx(ui::french))press("language");
        if(fx(()->ui.stage.getScene().getRoot().getStyleClass().contains("light")))press("theme");
        await(ui::idle);
        if(!fx(()->checked("pi-reveal")))press("pi-reveal");
        await(()->ui.idle()&&lines()>0);
        run(()->tabs().getSelectionModel().select(1));
        if(fx(()->find("console").isVisible()))press("toggleConsole");
        for(int[] size:new int[][]{{1280,720},{1366,768},{1920,1080},{2560,1440}}){
            int w=size[0],h=size[1];
            run(()->{ui.stage.setWidth(w);ui.stage.setHeight(h);});
            await(()->Math.abs(ui.stage.getWidth()-w)<3&&Math.abs(ui.stage.getHeight()-h)<3);
            // Wait for CSS, layout and the native resize notification before measuring.
            await(()->Math.abs(ui.stage.getScene().getWidth()-w)<50);
            String measurement=fx(()->{
                var scene=ui.stage.getScene();
                var root=scene.getRoot();
                root.applyCss();
                root.layout();
                var table=table("pi-table");
                var scroll=(ScrollPane)find("pi-scroll");
                var area=scroll.getViewportBounds();
                var hex=(ListView<?>)find("pi-hex");
                var sum=table.getColumns().stream().filter(c->c.isVisible()).mapToDouble(c->c.getWidth()).sum();
                String line=String.format("%dx%d,%dx%d,%dx%d,%dx%d,%d,%dx%d,%b",w,h,
                        (int)scene.getWidth(),(int)scene.getHeight(),(int)area.getWidth(),(int)area.getHeight(),
                        (int)table.getWidth(),(int)table.getHeight(),(int)sum,
                        (int)hex.getWidth(),(int)hex.getHeight(),find("console").isVisible());
                System.out.println("Inspector layout "+line);
                assertTrue(table.getWidth()>=sum+16,line);
                assertTrue(table.getHeight()>84&&hex.getHeight()>36,line);
                assertTrue(scroll.getContent().getLayoutBounds().getWidth()<=area.getWidth()+2,line);
                assertFalse(find("console").isVisible());
                return line;
            });
            output.add(measurement);
            test.capture("inspector-"+w+"x"+h);
        }
        Files.write(Path.of("target","ui-checks","inspector-layout.csv"),output);
        run(()->{ui.stage.setWidth(1280);ui.stage.setHeight(720);});
        press("toggleConsole");
        await(()->find("console").isVisible());
    }

    private void follow()throws Exception{
        press("pi-follow");
        await(()->ui.idle()&&find("pi-timeline")!=null&&!table("pi-timeline").getItems().isEmpty()&&lines()>0);
        run(()->{
            var overview=((Label)find("pi-overview")).getText();
            assertTrue(overview.contains("250")&&overview.contains("54"),overview);
            assertTrue(((Label)find("pi-integrity")).getText().contains("38"));
            assertTrue(((TreeView<?>)find("pi-tree")).getExpandedItemCount()>5);
            tabs().getSelectionModel().selectFirst();
        });
        press("pi-window");
        assertFalse(fx(()->find("pi-copy").isDisabled()));
        test.capture("inspector-stream");
        press("pi-backward");
        await(()->ui.idle()&&lines()>0);
        run(()->{
            assertTrue(((Label)find("pi-selection")).getText().contains("54"));
            table("pi-timeline").getSelectionModel().select(0);
        });
        await(ui::idle);
        press("pi-original");
        await(()->ui.idle()&&table("pi-table").isVisible()&&lines()>0);
        press("pi-only");
        await(()->ui.idle()&&table("pi-table").getItems().size()>=17);
        run(()->table("pi-table").getSelectionModel().select(12));
        await(ui::idle);
        press("pi-follow");
        await(()->ui.idle()&&lines()>0);
        run(()->{
            tabs().getSelectionModel().select(3);
            ui.stage.getScene().getRoot().applyCss();
            ((ComboBox<?>)find("pi-framing")).getSelectionModel().select(2);
        });
        press("pi-frame");
        await(()->ui.idle()&&((TextArea)find("pi-output")).getText().contains("HYPOTHESIS"));
        press("pi-backward");
        await(()->ui.idle()&&lines()>0);
        run(()->tabs().getSelectionModel().select(3));
        press("pi-inflate");
        await(()->ui.idle()&&((TextArea)find("pi-output")).getText().contains("GZIP"));
        assertTrue(fx(()->((TextArea)find("pi-output")).getText().contains("VALID")));
        test.capture("inspector-gzip");
        press("pi-entries");
        await(ui::idle);
        run(()->table("pi-table").getSelectionModel().select(16));
        await(ui::idle);
        press("pi-follow");
        await(()->ui.idle()&&find("pi-timeline")!=null&&!table("pi-timeline").getItems().isEmpty());
        assertTrue(fx(()->((Label)find("pi-integrity")).getText().contains("5")));
        assertTrue(fx(()->find("pi-coverage").getAccessibleText().contains("66.67")));
        test.capture("inspector-gaps");
        press("pi-entries");
        await(ui::idle);
    }

    private void persist()throws Exception{
        run(()->{
            var column=table("pi-table").getColumns().get(0);
            column.setPrefWidth(85);
            table("pi-table").getColumns().get(7).setVisible(false);
        });
        await(()->table("pi-table").getColumns().getFirst().getWidth()==85);
        press("nav-overview");
        press("nav-inspector");
        await(ui::idle);
        run(()->{
            var columns=table("pi-table").getColumns();
            assertEquals(85,columns.getFirst().getPrefWidth());
            assertEquals("U16_BE",((ComboBox<?>)find("pi-framing")).getValue());
            assertFalse(columns.get(7).isVisible());
            assertFalse(checked("pi-reveal"));
            assertEquals(0,lines());
        });
    }

    private int lines(){return ((ListView<?>)find("pi-hex")).getItems().size();}
    private TabPane tabs(){return (TabPane)find("pi-details");}
    private boolean checked(String id){return ((CheckBox)find(id)).isSelected();}
    private TableView<?> table(String id){return (TableView<?>)find(id);}
    private Node find(String id){return ui.stage.getScene().lookup("#"+id);}
    private void press(String id)throws Exception{
        await(()->find(id) instanceof ButtonBase b&&!b.isDisabled());
        run(()->((ButtonBase)find(id)).fire());
    }
    private void await(BooleanSupplier test)throws Exception{
        for(int i=0;i<200;i++){
            if(fx(()->{
                var root=ui.stage.getScene().getRoot();
                root.applyCss();root.layout();
                return test.getAsBoolean();
            }))return;
            Thread.sleep(50);
        }
        fail(fx(()->((TextArea)find("console")).getText()));
    }
    private void run(Runnable task)throws Exception{fx(()->{task.run();return null;});}
    private <T> T fx(Callable<T> code)throws Exception{
        var task=new FutureTask<>(code);Platform.runLater(task);
        return task.get(12,TimeUnit.SECONDS);
    }
}
