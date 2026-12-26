package openthedoor.desktop;

import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import java.nio.file.*;
import javafx.application.Platform;
import javafx.stage.*;
import javafx.scene.Node;
import javafx.scene.control.*;
import javax.imageio.ImageIO;
import javafx.embed.swing.SwingFXUtils;
import openthedoor.storage.*;
import openthedoor.discovery.nativecap.Npcap;

/** Explicit native acceptance. Only an owned, continuously bound loopback UDP port is allowed. */
public final class ObserveLoopback {
    private static Workspace ui;
    private static <T>T fx(Callable<T> code)throws Exception{
        var task=new FutureTask<>(code);Platform.runLater(task);
        return task.get(20,TimeUnit.SECONDS);
    }
    private static Node find(String id){
        for(Window window:Window.getWindows()){
            if(!window.isShowing()||window.getScene()==null)continue;
            var scene=window.getScene();scene.getRoot().applyCss();
            var node=scene.lookup("#"+id);if(node!=null)return node;
        }
        return null;
    }
    private static void waitFor(BooleanSupplier condition)throws Exception{
        for(int i=0;i<300;i++){
            if(fx(condition::getAsBoolean))return;
            Thread.sleep(50);
        }
        throw new AssertionError("Timeout at "+new Exception().getStackTrace()[1]);
    }
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    private static void press(String id)throws Exception{
        waitFor(()->find(id) instanceof ButtonBase b&&!b.isDisabled());
        fx(()->{((ButtonBase)find(id)).fire();return null;});
    }
    public static void main(String[] args)throws Exception{
        if(args.length!=2||!"--loopback".equals(args[0]))throw new IllegalArgumentException("Expected --loopback <new dir>");
        Path root=Files.createDirectory(Path.of(args[1]).toAbsolutePath());
        InetAddress local=InetAddress.getByName("127.0.0.1");
        try(var receiver=new DatagramSocket(0,local);var sender=new DatagramSocket(0,local)){
            int port=receiver.getLocalPort();
            Path file=Files.writeString(root.resolve("client.json"),"{\"endpoint\":\"udp://127.0.0.1:"+port+"\"}");
            Platform.startup(()->Platform.setImplicitExit(false));
            try{
                fx(()->{var prefs=new Preferences(root.resolve("desktop.properties"));prefs.change(true,false);
                    ui=new Workspace(new Stage(),prefs);ui.show();return null;});
                waitFor(()->ui.project()!=null&&ui.idle());
                fx(()->{ui.analyzer.start(file);return null;});
                waitFor(()->ui.idle()&&find("observePlan")!=null);
                press("observePlan");
                waitFor(()->ui.idle()&&find("observeDevice")!=null);
                fx(()->{
                    var type=(ComboBox<?>)find("observeType");
                    check("UDP".equals(type.getValue()));
                    check("127.0.0.1".equals(((TextField)find("observeAddress")).getText()));
                    check((""+port).equals(((TextField)find("observePort")).getText()));
                    ((ComboBox<?>)find("observeMethod")).getSelectionModel().selectFirst();
                    var device=(Npcap.Device)((ComboBox<?>)find("observeDevice")).getValue();
                    check(device!=null&&device.loopback()&&device.available());
                    check(!((CheckBox)find("observeRaw")).isSelected());
                    return null;
                });
                press("observeRaw");press("observeConsent");
                fx(()->{
                    var scene=find("observeStart").getScene();
                    ImageIO.write(SwingFXUtils.fromFXImage(scene.snapshot(null),null),"png",root.resolve("scope.png").toFile());
                    return null;
                });
                press("observeStart");
                var job=fx(()->ui.discovery.service().liveJob());
                var data=new DiscoveryStore(ui.store(),ui.project());
                for(int i=0;i<160&&job.progress().active();i++){
                    try{
                        var status=data.summary(job.progress().id());
                        if(status.interfaces()==1){
                            check(status.filter().equals("udp and host 127.0.0.1 and port "+port));
                            break;
                        }
                    }catch(RuntimeException pending){}
                    Thread.sleep(50);
                }
                check(job.progress().active()&&data.summary(job.progress().id()).interfaces()==1);
                byte[] marker="OTD matching owned loopback datagram".getBytes();
                receiver.setSoTimeout(2000);
                sender.send(new DatagramPacket(marker,marker.length,local,port));
                var got=new DatagramPacket(new byte[256],256);receiver.receive(got);check(got.getLength()==marker.length);
                waitFor(()->find("pi-table") instanceof TableView<?> table&&!table.getItems().isEmpty());
                press("pi-stop");waitFor(ui::idle);
                var result=job.await();
                var svc=new InspectionService(ui.store(),ui.project());
                var source=new InspectionService.Source(true,result.id());
                check(result.stored()==1&&result.incomplete()+result.rejected()==0);
                var entry=svc.entry(source,1);var bytes=svc.frameBytes(entry).content();
                check("UDP".equals(entry.transport())&&Arrays.equals(bytes,bytes.length-marker.length,bytes.length,marker,0,marker.length));
                press("pi-reveal");waitFor(()->ui.idle()&&find("pi-hex") instanceof ListView<?> v&&!v.getItems().isEmpty());
                fx(()->{ImageIO.write(SwingFXUtils.fromFXImage(ui.stage.getScene().snapshot(null),null),"png",root.resolve("first.png").toFile());return null;});
                System.out.printf("PASS guided UDP loopback stored=%d frame=%d payload=%d identical=true%n",result.stored(),bytes.length,marker.length);
            }finally{
                fx(()->{if(ui!=null){ui.close();ui.stage.hide();}return null;});Platform.exit();
            }
        }
    }
}
