package openthedoor.desktop;

import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.*;
import javafx.stage.Window;
import static org.junit.jupiter.api.Assertions.*;

/** Synthetic server editing and explicit loopback launch in a temporary project. */
final class ServerWorkflow {
    private final WorkspaceTest test;
    private final Workspace ui;
    private ServerWorkflow(WorkspaceTest test){this.test=test;ui=test.ui;}
    static void check(WorkspaceTest test)throws Exception{
        var suite=new ServerWorkflow(test);
        suite.wizard();
        suite.editor();
        suite.demo();
        suite.execution();
        suite.profile();
    }
    private void wizard()throws Exception{
        if(!fx(ui::french))press("language");
        fx(()->{ui.stage.setWidth(1280);ui.stage.setHeight(800);return null;});
        press("nav-servers");
        await(()->ui.idle()&&enabled("sv-make"));
        test.capture("servers-guide-fr");
        fx(()->{input("sv-name").setText("Aurore");return null;});
        press("sv-make");
        await(()->ui.idle()&&ui.servers.server().name().equals("Aurore"));
        tab(1);
    }
    private void editor()throws Exception{
        fx(()->{input("sv-find").setText("PONG");return null;});
        press("sv-findNext");press("sv-editBlock");
        await(()->find("sv-editBlockDialog")!=null);
        fx(()->{input("sv-value").setText("OK");return null;});
        press("sv-preview");
        await(()->label("sv-hexPreview").contains("4F 4B"));
        press("sv-apply");
        await(()->ui.servers.flow().nodes().stream().anyMatch(b->b.params().containsValue("OK")));
        press("sv-undo");
        assertTrue(fx(()->ui.servers.flow().nodes().stream().anyMatch(b->b.params().containsValue("PONG"))));
        press("sv-redo");press("sv-undo");
        int before=fx(()->ui.servers.flow().nodes().size());
        fx(()->{
            var node=find("sv-canvas");
            node.requestFocus();
            node.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED,"","",KeyCode.D,false,true,false,false));
            return null;
        });
        await(()->ui.servers.flow().nodes().size()==before+1);
        press("sv-validate");
        await(()->find("sv-validate").getStyleClass().contains("sv-bad"));
        press("sv-go");press("sv-undo");press("sv-out");press("sv-in");
        press("sv-findNext");press("sv-link");
        await(()->find("sv-linkDialog")!=null);
        fx(()->{((ComboBox<?>)find("sv-destination")).getSelectionModel().select(1);return null;});
        press("sv-apply");
        await(()->ui.servers.flow().edges().size()==3);
        press("sv-undo");
        test.capture("servers-graph-fr");
        press("sv-flowNew");press("sv-apply");
        await(()->ui.servers.server().flows().size()==2&&ui.servers.flow().nodes().isEmpty());
        add("START");add("STOP");
        fx(()->{input("sv-find").setText("n1");return null;});
        press("sv-findNext");press("sv-link");
        await(()->find("sv-linkDialog")!=null);
        fx(()->{((ComboBox<?>)find("sv-destination")).getSelectionModel().select(2);return null;});
        press("sv-apply");press("sv-validate");
        await(()->ui.servers.flow().edges().size()==1&&find("sv-validate").getStyleClass().contains("sv-good"));
        press("sv-save");await(()->ui.idle()&&label("sv-title").contains("v1"));
        tab(2);press("sv-editListener");
        await(()->ui.idle()&&find("sv-editListenerDialog")!=null);
        fx(()->{input("sv-timeout").setText("18");return null;});
        press("sv-apply");
        await(()->ui.servers.server().listeners().getFirst().timeout()==18);
        tab(3);press("sv-newVar");press("sv-apply");
        await(()->ui.servers.server().variables().size()==1);
        press("sv-save");await(()->ui.idle()&&label("sv-title").contains("v2"));
    }
    private void demo()throws Exception{
        tab(0);press("sv-demo");
        await(()->ui.idle()&&ui.servers.server().name().equals("Orbite"));
        press("sv-save");await(()->ui.idle()&&label("sv-title").contains("v1"));
        tab(3);test.capture("servers-states-fr");
        tab(1);
        press("language");press("theme");
        fx(()->{ui.stage.setWidth(920);ui.stage.setHeight(640);return null;});
        await(()->ui.stage.getScene().getWidth()<930&&ui.idle());
        test.capture("servers-small-en");
        press("language");press("theme");
        fx(()->{ui.stage.setWidth(1280);ui.stage.setHeight(800);return null;});
    }
    private void execution()throws Exception{
        tab(4);press("sv-step");
        await(()->label("sv-debug-state").contains("RUNNING"));
        press("sv-play");
        await(()->label("sv-debug-state").contains("OK")&&label("sv-debug-state").contains("READY"));
        test.capture("servers-simulator-fr");
        tab(5);press("sv-run-suite");
        await(()->label("sv-suite-result").contains("PASS"));
        test.capture("servers-tests-fr");
        tab(6);
        await(()->enabled("sv-start"));
        Platform.runLater(()->((ButtonBase)find("sv-start")).fire());
        press("networkConfirm");
        await(()->label("sv-live-status").contains("RUNNING"));
        int port=fx(()->{
            var app=ui.servers.tools.active.get(ui.servers.server().id());
            return ui.network.service().listener(app.live().listeners().get("main")).port();
        });
        try(var client=new java.net.Socket("127.0.0.1",port)){
            client.setSoTimeout(5000);
            client.getOutputStream().write(new byte[]{0,1,1,0,1,2});
            assertArrayEquals(new byte[]{0,1,(byte)129,0,1,(byte)130},client.getInputStream().readNBytes(6));
            await(()->find("sv-peers") instanceof TableView<?> table&&!table.getItems().isEmpty());
            test.capture("servers-live-fr");
        }
        press("sv-stop");await(()->label("sv-live-status").contains("STOPPED"));
        tab(7);test.capture("servers-files-fr");
        fx(()->{ui.stage.setWidth(920);ui.stage.setHeight(640);return null;});
        await(ui::idle);
    }
    private void add(String kind)throws Exception{
        fx(()->{
            var menu=(MenuButton)find("sv-addBlock");
            menu.getItems().stream().map(m->(Menu)m).flatMap(m->m.getItems().stream())
                    .filter(item->item.getId().equals("sv-add-"+kind)).findFirst().orElseThrow().fire();
            return null;
        });
        press("sv-apply");
        await(()->find("sv-editBlockDialog")==null);
    }
    private void profile()throws Exception{
        press("nav-lab");
        await(()->ui.idle()&&find("lab-tabs")!=null);
        fx(()->{((TabPane)find("lab-tabs")).getSelectionModel().select(0);return null;});
        press("lab-demo");
        await(()->ui.idle()&&find("lab-values") instanceof TableView<?> v&&v.getItems().size()==4);
        fx(()->{((TabPane)find("lab-tabs")).getSelectionModel().select(0);return null;});
        press("lab-testServer");
        await(()->ui.idle()&&find("sv-canvas")!=null);
        assertTrue(fx(()->{
            var s=ui.servers.server();
            var listener=s.listeners().getFirst();
            var p=s.profiles().getFirst();
            return listener.profile().equals(p.id())&&listener.revision()==p.version()
                    &&listener.framing().equals(p.framing())
                    &&s.flows().stream().flatMap(f->f.nodes().stream()).noneMatch(b->b.kind().equals("SEND"));
        }));
        press("sv-save");
        await(()->ui.idle()&&label("sv-title").contains("v1"));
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
    private void tab(int n)throws Exception{
        await(()->ui.idle()&&find("sv-tabs")!=null);
        fx(()->{((TabPane)find("sv-tabs")).getSelectionModel().select(n);return null;});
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
        fail("Server timeout at "+new Exception().getStackTrace()[1]+" "+fx(()->find("sv-status")==null?"":label("sv-status")));
    }
    private <T>T fx(Callable<T> code)throws Exception{
        var task=new FutureTask<>(code);Platform.runLater(task);
        return task.get(12,TimeUnit.SECONDS);
    }
}
