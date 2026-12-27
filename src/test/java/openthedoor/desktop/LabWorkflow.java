package openthedoor.desktop;

import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.stage.Window;
import openthedoor.lab.Protocol.*;
import openthedoor.lab.ProfileJson;
import static org.junit.jupiter.api.Assertions.*;

/** Synthetic lab workflow on the real desktop, with no external service or native capture. */
final class LabWorkflow {
    private final WorkspaceTest test;
    private final Workspace ui;
    private LabWorkflow(WorkspaceTest test){this.test=test;ui=test.ui;}
    static void check(WorkspaceTest test)throws Exception{
        var suite=new LabWorkflow(test);
        suite.inspector();
        suite.demo();
        suite.design();
        suite.compression();
        suite.generate();
        suite.validateCorpus();
        suite.save();
    }

    private void inspector()throws Exception{
        press("nav-inspector");
        await(ui::idle);
        press("pi-demo");
        await(()->ui.idle()&&rows("pi-table")>=17);
        press("pi-reveal");
        await(()->ui.idle()&&find("pi-reader").isVisible()&&find("pi-hex") instanceof ListView<?> v&&!v.getItems().isEmpty());
        press("pi-understand");
        await(()->ui.idle()&&find("lab-origin") instanceof Label l&&l.getText().contains("@"));
        tab(1);
        await(()->rows("lab-values")==1);
        fx(()->{
            ((InspectorHex)find("pi-reader")).select(0,2);
            return null;
        });
        press("lab-range");
        await(()->find("lab-addFieldDialog")!=null);
        fx(()->{
            assertEquals("2",input("lab-size").getText());
            assertEquals("0",input("lab-offset").getText());
            input("lab-fieldName").setText("header");return null;
        });
        press("lab-apply");
        await(()->ui.idle()&&find("lab-addFieldDialog")==null&&rows("lab-values")==1);
        assertEquals("header",fx(()->value(0).path()));
        assertEquals(2,fx(()->value(0).length()));
        press("lab-undo");
        await(()->ui.idle()&&value(0).path().equals("data"));
        press("lab-save");
        await(()->ui.idle()&&!label("lab-title").endsWith("*"));
    }
    private void demo()throws Exception{
        if(!fx(ui::french))press("language");
        fx(()->{ui.stage.setWidth(1280);ui.stage.setHeight(800);return null;});
        await(ui::idle);
        tab(0);
        test.capture("lab-guide-fr");
        press("lab-demo");
        await(()->ui.idle()&&rows("lab-values")==4);
        assertEquals("Nova",fx(()->value(3).value()));
        assertEquals(4,fx(()->value(3).offset()));
        assertEquals("17",fx(()->value(1).value()));
        assertTrue(fx(()->label("lab-title").contains("v2")));
        select("lab-values",3);
        assertEquals(4,fx(()->((InspectorHex)find("pi-reader")).start()));
        assertEquals(4,fx(()->((InspectorHex)find("pi-reader")).count()));
        test.capture("lab-designer-fr");
        tab(2);
        await(()->rows("lab-frameCorpus")==9);
        press("lab-all");press("lab-suggest");
        await(()->ui.idle()&&rows("lab-ranking")>0);
        test.capture("lab-framing-fr");
        tab(1);
    }
    private void design()throws Exception{
        select("lab-fields",1);
        press("lab-edit");
        await(()->find("lab-editDialog")!=null);
        fx(()->{input("lab-fieldName").setText("rank");return null;});
        press("lab-apply");
        await(()->ui.idle()&&find("lab-editDialog")==null&&rows("lab-values")==4&&value(1).path().equals("rank"));
        press("lab-undo");
        await(()->ui.idle()&&rows("lab-values")==4&&value(1).path().equals("level"));
        press("lab-redo");
        await(()->ui.idle()&&rows("lab-values")==4&&value(1).path().equals("rank"));
        tab(6);
        assertEquals("rank",fx(()->ProfileJson.parse(input("lab-json").getText()).messages().getFirst().fields().get(1).name()));
        fx(()->{input("lab-json").setText("{broken");return null;});
        press("lab-parse");
        await(()->ui.idle()&&label("lab-status").contains("JSON"));
        press("lab-revert");
        press("lab-undo");
        await(ui::idle);
        tab(1);
        await(()->rows("lab-values")==4&&value(1).path().equals("level"));
    }
    private void compression()throws Exception{
        choose("lab-samples",8);
        press("lab-load");await(ui::idle);
        tab(2);
        press("lab-configure");
        await(()->find("lab-configureDialog")!=null);
        choose("lab-rule",0);
        press("lab-apply");
        await(()->ui.idle()&&find("lab-configureDialog")==null);
        tab(3);
        press("lab-push");
        await(()->ui.idle()&&rows("lab-stages")==1);
        fx(()->{
            var choices=(ComboBox<?>)find("lab-step");
            choices.getSelectionModel().select(choices.getItems().indexOf("JSON"));
            return null;
        });
        press("lab-push");
        await(()->ui.idle()&&rows("lab-stages")==2);
        assertEquals("SUCCESS",fx(()->((Stage)((TableView<?>)find("lab-stages")).getItems().getLast()).status()));
        select("lab-stages",1);
        test.capture("lab-pipeline-fr");
        press("lab-after");
        await(()->find("lab-stageDialog")!=null);
        fx(()->{
            var pane=(DialogPane)find("lab-stageDialog");
            var hex=(InspectorHex)pane.lookup("#pi-reader");
            assertEquals("{\"level\":17}",new String(hex.selected(),java.nio.charset.StandardCharsets.UTF_8));
            ((Button)pane.lookupButton(pane.getButtonTypes().getFirst())).fire();
            return null;
        });
        for(int i=0;i<3;i++){press("lab-undo");await(ui::idle);}
        choose("lab-samples",0);
        press("lab-load");await(ui::idle);
        tab(1);
        await(()->rows("lab-values")==4&&value(3).value().equals("Nova"));
    }
    private void choose(String id,int index)throws Exception{
        fx(()->{((ComboBox<?>)find(id)).getSelectionModel().select(index);return null;});
    }
    private void generate()throws Exception{
        tab(4);
        press("lab-generate");
        await(()->ui.idle()&&!input("lab-output").getText().isEmpty());
        assertEquals("00 08 01 11 00 04 4e 6f 76 61",fx(()->input("lab-output").getText()));
        test.capture("lab-encode-fr");
        press("lab-keep");
        await(()->ui.idle()&&rows("lab-values")==4&&value(3).value().equals("Nova"));
    }
    private void validateCorpus()throws Exception{
        tab(5);
        await(()->ui.idle()&&enabled("labRun"));
        press("labRun");
        await(()->ui.idle()&&label("labReport").contains("9"));
        press("labCompare");
        await(()->ui.idle()&&label("labReport").contains("v2 ↔ v1"));
        test.capture("lab-comparison-fr");
    }
    private void save()throws Exception{
        tab(1);
        press("lab-save");
        await(()->ui.idle()&&label("lab-title").contains("v3"));
        press("language");press("theme");
        await(()->ui.idle()&&label("lab-title").contains("v3"));
        fx(()->{ui.stage.setWidth(920);ui.stage.setHeight(640);return null;});
        await(()->ui.stage.getScene().getWidth()<930&&ui.idle());
        test.capture("lab-small-en");
        press("language");press("theme");
        await(ui::idle);
    }

    private Node find(String id){
        for(Window window:Window.getWindows().reversed()){
            if(!window.isShowing()||window.getScene()==null)continue;
            var scene=window.getScene();
            scene.getRoot().applyCss();
            Node node=scene.lookup("#"+id);
            if(node!=null)return node;
        }
        return null;
    }
    private String label(String id){return ((Label)find(id)).getText();}
    private TextInputControl input(String id){return (TextInputControl)find(id);}
    private Value value(int n){return (Value)((TableView<?>)find("lab-values")).getItems().get(n);}
    private int rows(String id){return find(id) instanceof TableView<?> table?table.getItems().size():-1;}
    private void select(String id,int index)throws Exception{
        fx(()->{((TableView<?>)find(id)).getSelectionModel().select(index);return null;});
    }
    private void tab(int n)throws Exception{
        await(()->ui.idle()&&find("lab-tabs")!=null);
        fx(()->{((TabPane)find("lab-tabs")).getSelectionModel().select(n);return null;});
        await(ui::idle);
    }
    private boolean enabled(String id){return find(id) instanceof ButtonBase b&&!b.isDisabled();}
    private void press(String id)throws Exception{
        await(()->enabled(id));
        fx(()->{((ButtonBase)find(id)).fire();return null;});
    }
    private void await(BooleanSupplier done)throws Exception{
        for(int i=0;i<200;i++){
            if(fx(done::getAsBoolean))return;
            Thread.sleep(50);
        }
        fail("Lab timeout at "+new Exception().getStackTrace()[1]+" "+fx(()->find("lab-status")==null?"":label("lab-status")));
    }
    private <T>T fx(Callable<T> code)throws Exception{
        var task=new FutureTask<>(code);Platform.runLater(task);
        return task.get(12,TimeUnit.SECONDS);
    }
}
