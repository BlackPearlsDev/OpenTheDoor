package openthedoor.desktop;

import java.net.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import java.nio.file.*;
import java.util.zip.*;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.stage.Window;
import openthedoor.storage.*;
import openthedoor.storage.InspectionService.*;
import static org.junit.jupiter.api.Assertions.*;

/** From a synthetic client to the first real bytes. Only this test's local client connects. */
final class ObservationWorkflow {
    private final Workspace ui;
    private final WorkspaceTest test;
    private ObservationWorkflow(WorkspaceTest test){this.test=test;ui=test.ui;}
    static void check(WorkspaceTest test)throws Exception{
        new ObservationWorkflow(test).run();
    }
    private void run()throws Exception{
        int port;
        try(var socket=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){port=socket.getLocalPort();}
        var apk=test.temp.resolve("rounds.apk");
        try(var zip=new ZipOutputStream(Files.newOutputStream(apk))){
            zip.putNextEntry(new ZipEntry("AndroidManifest.xml"));
            zip.write("<manifest package=\"example.sandbox\"><application/></manifest>".getBytes());
            zip.putNextEntry(new ZipEntry("assets/config.json"));
            zip.write(("{\"gateway\":\"tcp://127.0.0.1:"+port+"\"}").getBytes());
        }
        fx(()->{ui.stage.setWidth(1280);ui.stage.setHeight(800);ui.analyzer.start(apk);return null;});
        await(()->ui.idle()&&enabled("observePlan"));
        test.capture("observe-apk");
        press("observePlan");
        await(()->ui.idle()&&find("observeMethod")!=null);
        fx(()->{
            var method=(ComboBox<?>)find("observeMethod");
            assertEquals("ANDROID",method.getValue());
            assertEquals("TCP",((ComboBox<?>)find("observeType")).getValue(),((Label)find("observeSummary")).getText());
            assertEquals(""+port,((TextField)find("observePort")).getText());
            method.getSelectionModel().select(1);
            assertEquals("LOCAL",method.getValue());
            assertFalse(enabled("observeStart"));
            assertFalse(((CheckBox)find("observeRaw")).isSelected());
            return null;
        });
        press("observeRaw");
        press("observeConsent");
        press("observeStart");
        await(()->rows("pi-table")==0&&enabled("pi-stop")&&ui.network.active());
        try(var client=new Socket("127.0.0.1",port)){
            client.getOutputStream().write("SAMPLE!".getBytes());
            await(()->rows("pi-table")>=1);
        }
        press("pi-stop");
        await(()->ui.idle()&&enabled("pi-follow"));
        var entry=fx(()->(Entry)((TableView<?>)find("pi-table")).getItems().getFirst());
        assertFalse(entry.source().capture());
        assertEquals("TCP_FRAGMENT",entry.kind());
        assertEquals(7,entry.size());
        var service=new InspectionService(ui.store(),ui.project());
        try(var stream=service.follow(entry.source(),entry.flow(),()->false,n->{})){
            assertArrayEquals("SAMPLE!".getBytes(),stream.read(false,0,10));
            assertFalse(stream.summary(false).startKnown());
        }
        press("pi-reveal");
        await(()->ui.idle()&&find("pi-hex") instanceof ListView<?> v&&!v.getItems().isEmpty());
        test.capture("observe-first-packet");
        press("pi-profile");
        await(()->ui.idle()&&find("pi-stats") instanceof Label label&&label.getText().contains("100.0"));
        dismiss("pi-profileDialog");
        press("pi-search");
        enter("pi-query","AMPLE");
        press("pi-find");
        await(()->find("pi-matches") instanceof ListView<?> v&&v.getItems().size()==1);
        fx(()->{((ListView<?>)find("pi-matches")).getSelectionModel().selectFirst();return null;});
        press("pi-jump");
        await(()->find("pi-query")==null&&ui.idle()&&enabled("pi-copy"));
        press("pi-notes");
        await(()->find("pi-description")!=null&&ui.idle());
        enter("pi-description","Local reading");
        press("pi-saveNote");
        await(()->find("pi-notesList") instanceof ListView<?> v&&!v.getItems().isEmpty()&&ui.idle());
        dismiss("pi-notesDialog");
        var note=new InspectionBook(service).notes().getFirst();
        assertEquals(1,note.anchor().range().offset());assertEquals(5,note.anchor().range().length());
        press("pi-compare");
        await(()->ui.idle()&&enabled("pi-mark"));
        press("pi-mark");
        await(()->ui.idle()&&find("pi-mark")==null);
        press("pi-compare");
        await(()->ui.idle()&&enabled("pi-diffRun"));
        press("pi-diffRun");
        await(()->rows("pi-diff")==1);
        dismiss("pi-compareDialog");
        assertEquals(5,new InspectionBook(service).saved().getFirst().identical());
        press("pi-groups");
        await(()->ui.idle()&&find("pi-title")!=null);
        enter("pi-title","Test example");
        press("pi-create");
        await(()->ui.idle()&&((ComboBox<?>)find("pi-group")).getValue()!=null);
        press("pi-add");
        await(()->find("pi-members") instanceof ListView<?> v&&v.getItems().size()==1);
        dismiss("pi-groupsDialog");
        press("pi-reveal");
        await(ui::idle);
    }

    private Node find(String id){
        for(Window window:Window.getWindows()){
            if(!window.isShowing() || window.getScene()==null)continue;
            var scene=window.getScene();
            scene.getRoot().applyCss();
            Node node=scene.lookup("#"+id);
            if(node!=null)return node;
        }
        return null;
    }
    private int rows(String id){return find(id) instanceof TableView<?> table?table.getItems().size():-1;}
    private boolean enabled(String id){return find(id) instanceof ButtonBase b && !b.isDisabled();}
    private void enter(String id,String text) throws Exception {
        await(()->find(id)!=null);
        fx(()->{((TextInputControl)find(id)).setText(text);return null;});
    }
    private void dismiss(String id) throws Exception {
        await(()->find(id) instanceof DialogPane);
        fx(()->{
            var pane=(DialogPane)find(id);
            var cancel=pane.getButtonTypes().stream().filter(b->b.getButtonData().isCancelButton()).findFirst().orElseThrow();
            ((Button)pane.lookupButton(cancel)).fire();
            return null;
        });
        await(()->find(id)==null);
    }
    private void press(String id) throws Exception {
        await(()->enabled(id));
        Platform.runLater(()->((ButtonBase)find(id)).fire());
    }
    private void await(BooleanSupplier done) throws Exception {
        for(int i=0;i<180;i++){
            if(fx(done::getAsBoolean))return;
            Thread.sleep(50);
        }
        fail("Observation control timed out at "+new Exception().getStackTrace()[1]);
    }
    private <T>T fx(Callable<T> code) throws Exception {
        var task=new FutureTask<>(code);
        Platform.runLater(task);
        return task.get(10,TimeUnit.SECONDS);
    }
}
