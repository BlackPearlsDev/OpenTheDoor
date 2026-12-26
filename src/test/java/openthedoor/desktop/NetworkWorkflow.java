package openthedoor.desktop;

import java.net.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.stage.Window;
import openthedoor.network.*;
import static org.junit.jupiter.api.Assertions.*;

/** Exercises the real FX controls and project service with synthetic traffic on loopback. */
final class NetworkWorkflow {
    static void check(WorkspaceTest test) throws Exception {
        var suite=new NetworkWorkflow(test);
        suite.demo();
        suite.datagrams();
        suite.routes();
    }

    private final WorkspaceTest test;
    private final Workspace ui;
    private final NetworkService service;

    private NetworkWorkflow(WorkspaceTest test){
        this.test=test;
        ui=test.ui;
        service=ui.network.service();
    }

    private void demo() throws Exception {
        press("nav-overview");
        fx(()->{ui.stage.setWidth(1238);ui.stage.setHeight(882);return null;});
        if(!fx(ui::french))press("language");
        fx(()->{
            ((SplitPane)ui.stage.getScene().lookup(".split-pane")).setDividerPositions(.82);
            return null;
        });
        await(ui::idle);
        press("networkDemo");
        press("networkConfirm");
        await(()->rows("packetTable")>=2);
        assertTrue(service.active());
        assertTrue(service.listeners().stream().anyMatch(ListenerView::recording));
        fx(()->{
            ((ComboBox<?>)find("packetMode")).getSelectionModel().select(2);
            return null;
        });
        await(()->((TextInputControl)find("packetBody")).getText().contains("OpenTheDoor"));
        test.capture("network-demo-fr");
        press("packetLink");
        press("netLinkConfirm");
        var book=new openthedoor.storage.Inquiries(ui.store(),ui.project());
        long inquiry=book.list().getFirst().id();
        for(int i=0;i<100 && service.links(inquiry).isEmpty();i++)Thread.sleep(30);
        assertEquals(1,service.links(inquiry).size());
        tab(0);
        await(()->rows("netListeners")==1);
        press("netTest");
        press("testConnect");
        await(()->enabled("testSend"));
        enter("testData","sample");
        press("testSend");
        await(()->!((TextInputControl)find("testReply")).getText().isBlank());
        test.capture("network-client-fr");
        press("testDisconnect");
        await(()->enabled("testConnect"));
        tab(0);
        press("netHistory");
        await(()->rows("netHistoryTable")==1);
        dismiss("netHistoryDialog");
        press("netDoctor");
        dismiss("netChecksDialog");
        press("netCertificates");
        dismiss("certManager");
    }

    private void datagrams() throws Exception {
        press("netNew");
        enter("netName","UDP test");
        choose(Transport.UDP);
        enter("netPort","65536");
        press("netSave");
        await(()->find("netIssue") instanceof Label l && !l.getText().isBlank());
        enter("netPort","0");
        press("netSave");
        await(()->rows("netListeners")==2 && enabled("netStart"));
        press("netStart");
        await(()->service.listeners().stream().filter(v->v.state()==State.RUNNING).count()==2);
        var udp=service.listeners().stream().filter(v->v.config().transport()==Transport.UDP).findFirst().orElseThrow();
        assertFalse(udp.recording());
        test.capture("network-listeners-fr");
        tab(2);
        await(()->rows("netConsoleTable")>0);
        press("netPause");
        await(()->((ToggleButton)find("netPause")).isSelected());
        int before=fx(()->rows("netConsoleTable"));
        int n=240;
        try(var socket=new DatagramSocket(new InetSocketAddress("127.0.0.1",0))){
            socket.setSoTimeout(3500);
            var p=new DatagramPacket(new byte[]{1,2,3},3,InetAddress.getByName("127.0.0.1"),udp.port());
            var reply=new DatagramPacket(new byte[64],64);
            for(int i=0;i<n;i++){
                socket.send(p);
                socket.receive(reply);
                assertEquals(3,reply.getLength());
                if(i%20==0)assertTrue(fx(()->ui.stage.isShowing()));
            }
        }
        await(()->service.listener(udp.config().id()).stats().recorded()>=2*n);
        assertEquals(before,(int)fx(()->rows("netConsoleTable")));
        press("netPause");
        await(()->rows("netConsoleTable")>before);
        enter("netConsoleSearch","UDP");
        test.capture("network-console-fr");
        tab(1);
        enter("netPeerSearch","UDP");
        await(()->rows("netPeerTable")==1);
        fx(()->{((TableView<?>)find("netPeerTable")).getSelectionModel().selectFirst();return null;});
        test.capture("network-peers-fr");
        press("netPeerPackets");
        await(()->rows("packetTable")>0);
        tcpLoad();
        tab(0);
        press("netStopAll");
        await(ui::idle);
        assertFalse(service.active());
        assertEquals(0,service.listener(udp.config().id()).stats().incomplete());
    }

    /** Measure FX queue latency separately from the project logger benchmark. */
    private void tcpLoad() throws Exception {
        tab(2);
        await(()->rows("netConsoleTable")>0);
        var tcp=service.listeners().stream().filter(v->v.config().transport()==Transport.TCP).findFirst().orElseThrow();
        String id=tcp.config().id();
        final int count=4096, width=128;
        var samples=new long[count/64];
        byte[] block=new byte[width];
        long begin=System.nanoTime();
        try(var socket=new Socket("127.0.0.1",tcp.port())){
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(5000);
            for(int i=1;i<=count;i++){
                block[0]=(byte)i;
                socket.getOutputStream().write(block);
                assertArrayEquals(block,socket.getInputStream().readNBytes(width));
                if(i%64==0){
                    long start=System.nanoTime();
                    assertTrue(fx(()->ui.networkVisible() && ui.stage.isShowing()));
                    samples[i/64-1]=System.nanoTime()-start;
                    // Keep the load across several one-second UI refresh cycles.
                    Thread.sleep(45);
                }
            }
        }
        long elapsed=System.nanoTime()-begin;
        java.util.Arrays.sort(samples);
        await(()->service.listener(id).stats().pending()==0 && rows("netConsoleTable")>=1000);
        var latest=service.listener(id);
        assertEquals(tcp.bytesIn()+count*width,latest.bytesIn());
        assertEquals(tcp.bytesOut()+count*width,latest.bytesOut());
        assertEquals(0,latest.stats().incomplete()+latest.stats().rejected());
        var saved=service.history(id).stream().filter(row->row.id().equals(tcp.session())).findFirst().orElseThrow();
        assertEquals(latest.bytesIn()+latest.bytesOut(),saved.bytes());
        assertEquals(latest.received()+latest.sent(),saved.recorded());
        System.out.printf(java.util.Locale.ROOT,
                "FX TCP | %d x %d B echoed (45 ms pause per 64) in %.0f ms | %d samples p95 %.2f ms max %.2f ms | SQLite %d events %d bytes | missing %d rejected %d%n",
                count,width,elapsed/1e6,samples.length,samples[60]/1e6,samples[63]/1e6,
                saved.recorded(),saved.bytes(),saved.incomplete(),saved.rejected());
    }

    private void routes() throws Exception {
        press("netNew");
        enter("netName","Local route");
        choose(Transport.HTTP);
        press("netRuleNew");
        enter("netRulePath","/example");
        enter("netBody","{}");
        press("netRuleSave");
        await(()->find("mockEditor")==null);
        press("netSave");
        await(()->rows("netListeners")==3 && ui.idle());
        assertTrue(service.listeners().stream().anyMatch(l->l.config().mocks().size()==1));
        press("netDuplicate");
        await(()->rows("netListeners")==4 && ui.idle());
        press("netDelete");
        press("networkConfirm");
        await(()->rows("netListeners")==3 && ui.idle());
        press("netStartAll");
        await(()->service.listeners().stream().allMatch(v->v.state()==State.RUNNING));
        press("netStopAll");
        await(ui::idle);
        press("nav-endpoints");
        await(()->rows("endpointsTable")>0);
        fx(()->{((TableView<?>)find("endpointsTable")).getSelectionModel().selectFirst();return null;});
        press("endpointOpen");
        await(()->rows("endpointSources")>0);
        fx(()->{((TableView<?>)find("endpointSources")).getSelectionModel().selectFirst();return null;});
        press("netPrepare");
        await(()->find("netHost") instanceof TextField field && field.getText().equals("127.0.0.1"));
        dismiss("listenerEditor");
        press("netPropose");
        enter("netEvidenceTitle","Static and local");
        press("netEvidenceSave");
        await(()->find("inquiryLinks") instanceof ListView<?> links && links.getItems().size()==2);
        var book=new openthedoor.storage.Inquiries(ui.store(),ui.project());
        assertTrue(book.list().stream().anyMatch(q->q.title().equals("Static and local")&&q.status().equals("UNKNOWN")));
        assertFalse(service.active());
        press("nav-listener");
        press("language");
        fx(()->{ui.stage.setWidth(920);ui.stage.setHeight(640);return null;});
        await(()->rows("netListeners")==3);
        test.capture("network-listeners-compact");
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
    private void choose(Transport type) throws Exception {
        fx(()->{((ComboBox<?>)find("netTransport")).getSelectionModel().select(type.ordinal());return null;});
    }
    private void tab(int index) throws Exception {
        await(()->find("networkTabs")!=null);
        fx(()->{((TabPane)find("networkTabs")).getSelectionModel().select(index);return null;});
    }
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
        fail("Network control timed out at "+new Exception().getStackTrace()[1]);
    }
    private <T>T fx(Callable<T> code) throws Exception {
        var task=new FutureTask<>(code);
        Platform.runLater(task);
        return task.get(10,TimeUnit.SECONDS);
    }
}
