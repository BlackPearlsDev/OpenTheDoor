package openthedoor.desktop;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import java.util.zip.GZIPOutputStream;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import javax.imageio.ImageIO;
import openthedoor.android.*;
import openthedoor.storage.*;
import openthedoor.storage.AutoMessages.Row;
import openthedoor.inspection.InvestigationPlanner;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Real JavaFX windows and owned loopback only. No installation, app launch or packet replay. */
public final class SimpleJourney {
    private static Workspace ui;
    private static Path root;
    private static final List<String> actions=new ArrayList<>();
    private static <T>T fx(Callable<T> code)throws Exception{
        var f=new FutureTask<>(code);Platform.runLater(f);return f.get(20,TimeUnit.SECONDS);
    }
    private static Node find(String id){return ui.stage.getScene().lookup("#"+id);}
    private static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);}
    private static void waitFor(String name,BooleanSupplier ready)throws Exception{
        for(int i=0;i<320;i++){if(fx(ready::getAsBoolean))return;Thread.sleep(65);}
        shot("timeout");throw new AssertionError("Timeout "+name);
    }
    private static void click(String id)throws Exception{
        waitFor(id,()->find(id) instanceof ButtonBase b && !b.isDisabled());
        fx(()->{
            var b=(ButtonBase)find(id);
            check(b.isFocusTraversable(),"Keyboard inaccessible "+id);
            b.fire();
            return null;
        });
        actions.add(id);
    }
    private static void shot(String name)throws Exception{
        Thread.sleep(220);
        var image=fx(()->{
            var scene=ui.stage.getScene();scene.getRoot().applyCss();scene.getRoot().layout();
            return SwingFXUtils.fromFXImage(scene.snapshot(null),null);
        });
        ImageIO.write(image,"png",root.resolve(name+".png").toFile());
    }
    private static void drop(Path file)throws Exception{
        fx(()->{check(JourneyInputs.drop(find("guide-drop"),file),"Drop not accepted");return null;});
        waitFor("file",()->ui.idle() && find("simple-start")!=null && !find("simple-start").isDisabled());
        check(fx(()->!ui.guide.active() && !ui.discovery.active() && !ui.network.active()),"Started on drop");
        actions.add("drop");
    }
    private static void stop()throws Exception{
        click("guide-stop");
        waitFor("stopped",()->!ui.guide.active() && ui.idle() && find("simple-start")!=null);
    }
    @SuppressWarnings("unchecked")
    private static TableView<Row> table(){return (TableView<Row>)find("simple-messages");}
    private static String detail(){return ((TextArea)find("simple-content")).getText();}
    private static boolean has(String format){
        return table()!=null && table().getItems().stream().anyMatch(r->r.format().contains(format));
    }
    private static void choose(String format)throws Exception{
        waitFor(format,()->has(format));
        fx(()->{
            var t=table();
            var r=t.getItems().stream().filter(a->a.format().contains(format)).findFirst().orElseThrow();
            t.requestFocus();t.getSelectionModel().select(r);
            check(!detail().isBlank(),"Missing details");
            return null;
        });
        actions.add("select-"+format);
    }
    private static final String DATA="{\"event\":\"inventory\",\"level\":17,\"items\":[\"potion\",\"compass\"],\"token\":\"private-fixture\"}";
    private static void send(int port,byte[] first,byte[] second)throws Exception{
        try(var client=new Socket(Proxy.NO_PROXY)){
            client.connect(new InetSocketAddress("127.0.0.1",port),2000);
            client.getOutputStream().write(first);
            if(second!=null){
                // Two socket writes may reach the listener in one read. Wait until the first
                // part is actually shown as an incomplete message before sending its tail.
                waitFor("first TCP read",()->table()!=null && table().getItems().stream()
                        .anyMatch(row->row.size()==first.length && row.note().equals("FRAGMENT")));
                System.out.println("PASS first TCP read observed before continuation");
                client.getOutputStream().write(second);
            }
            client.shutdownOutput();
        }
    }
    private static void desktop(boolean nox)throws Exception{
        int port;
        try(var free=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){port=free.getLocalPort();}
        var exe=JourneyInputs.windows(root,"tcp://127.0.0.1:"+port);
        awaitEmpty();
        awaitNoTraffic();
        awaitConsent(exe);
        click("guide-bytes");click("guide-start");
        waitFor("bound",()->ui.guide.port()==port && find("guide-stop")!=null);
        waitFor("status",()->ui.guide.monitor.status()!=null);
        awaitNoTraffic();
        if(!nox && fx(ui::french)){
            waitFor("quiet notice",()->find("simple-console") instanceof TextArea log &&
                    log.getText().contains("Aucun message reçu pour le moment"));
            awaitNoTraffic();
            System.out.println("PASS quiet listener, no invented rows");
        }
        shot("listening");
        if(nox){
            NoxSender.send(port);
            choose("JSON");check(fx(()->detail().contains("NOX_LAB")),"Nox marker");
            shot("nox-received");
            System.out.println("PASS real Nox shell to local TCP, selected JSON, appFilter=false");
        }else{
            send(port,DATA.substring(0,22).getBytes(UTF_8),DATA.substring(22).getBytes(UTF_8));
            choose("JSON");
            check(fx(()->detail().contains("potion") && detail().contains("\n") && !detail().contains("private-fixture")),"Pretty masked JSON");
            waitFor("table focus",()->table()!=null && ui.stage.getScene().getFocusOwner()==table());
            check(fx(()->((TextArea)find("simple-console")).getText().contains("JSON")),"Missing JSON notice after fragment");
            check(fx(()->find("simple-syntax").isVisible() && !find("simple-content").isVisible()),"Missing color view");
            shot("json");
            System.out.println("PASS actions until JSON "+actions);
            var zipped=new ByteArrayOutputStream();
            try(var gzip=new GZIPOutputStream(zipped)){gzip.write("{\"name\":\"Nova\",\"level\":42}".getBytes(UTF_8));}
            send(port,zipped.toByteArray(),null);
            send(port,new byte[]{0,-1,1,4,0,45,-6,-2},null);
            send(port,new byte[]{23,3,3,0,4,0,12,16,85},null); // synthetic TLS envelope
            send(port,"PING".getBytes(UTF_8),null);
            choose("GZIP");check(fx(()->detail().contains("Nova")),"GZIP");
            shot("gzip");
            choose("UNKNOWN");
            check(fx(()->!detail().contains("00 FF 01") && find("simple-data").isVisible()),"Raw bytes visible without click");
            shot("binary");
            click("simple-data");
            check(fx(()->detail().contains("00 FF 01")),"Missing explicit hex");
            shot("raw");
            choose("TLS");shot("encrypted");
            click("simple-findings");shot("findings");click("simple-findings");
            fx(()->{
                var filter=(ComboBox<?>)find("simple-filter");
                filter.getSelectionModel().select(5);
                check(!table().getItems().isEmpty() && table().getItems().stream().allMatch(r->r.category().equals("ENCRYPTED")),"encrypted filter");
                filter.getSelectionModel().selectFirst();
                return null;
            });
            fx(()->{
                var t=table();
                t.requestFocus();
                t.getSelectionModel().clearAndSelect(0);
                String previous=detail();
                for(var event:List.of(KeyEvent.KEY_PRESSED,KeyEvent.KEY_RELEASED))
                    t.fireEvent(new KeyEvent(event,"","",KeyCode.DOWN,false,false,false,false));
                check(t.getSelectionModel().getSelectedIndex()==1 && !detail().equals(previous),"Keyboard selection");
                ((SplitPane)find("workspaceSplit")).setDividerPositions(.68);
                return null;
            });
            waitFor("resized console",()->((TextArea)find("simple-console")).getHeight()>105);
            shot("keyboard");
            System.out.println("PASS keyboard selection and console resize");
            click("toggleConsole");check(fx(()->!find("simple-console").isVisible()),"console did not retract");
            click("toggleConsole");
            click("guide-mode");
            check(fx(()->ui.guide.active() && !ui.easy()),"Expert stops recording");
            send(port,"{\"event\":\"expert\"}".getBytes(UTF_8),null);
            click("guide-mode");
            waitFor("same recording",()->ui.guide.active() && table()!=null &&
                    table().getItems().stream().anyMatch(r->r.content().contains("expert")));
            System.out.println("PASS formats "+fx(()->table().getItems().stream().map(r->r.format()+"/"+r.note()).toList()));
            click("simple-raw");waitFor("raw",()->find("pi-table") instanceof TableView<?> tv && tv.getItems().size()>=7);
            click("guide-mode");
            waitFor("still recording",()->ui.guide.active() && table()!=null);
            click("simple-diagnostic");Thread.sleep(250);
            fx(()->{for(var w:List.copyOf(javafx.stage.Window.getWindows()))if(w!=ui.stage)w.hide();return null;});
        }
        stop();shot("stopped");
        final String session=fx(()->ui.guide.monitor.session);
        click("simple-start");
        waitFor("retry",()->ui.guide.port()==port && !ui.guide.monitor.session.equals(session));
        if(nox)NoxSender.send(port);
        else send(port,"{\"event\":\"retry\"}".getBytes(UTF_8),null);
        choose("JSON");check(fx(()->table().getItems().size()==1),"Mixed results");
        stop();
        if(!nox){
            drop(exe);
            click("simple-start");
            waitFor("same file, one action",()->ui.guide.port()==port && !ui.guide.monitor.session.equals(session));
            send(port,"{\"event\":\"sameFile\"}".getBytes(UTF_8),null);
            choose("JSON");check(fx(()->detail().contains("sameFile")),"Reimport");
            stop();
            System.out.println("PASS same approved file reimport, 1 click to start");
            Files.write(exe,new byte[]{0},StandardOpenOption.APPEND);
            drop(exe);click("simple-start");
            waitFor("digest changed",()->ui.idle() && find("guide-start")!=null);
            check(fx(()->!ui.guide.active() && !((RadioButton)find("guide-bytes")).isSelected()),"File change retained permission");
            click("guide-start");
            waitFor("metadata bound",()->ui.guide.port()==port);
            send(port,DATA.getBytes(UTF_8),null);
            waitFor("metadata",()->table()!=null && !table().getItems().isEmpty());
            check(fx(()->table().getItems().stream().allMatch(x->x.note().equals("NO_BYTES")&&x.content().isBlank())),"Metadata leak");
            fx(()->{table().getSelectionModel().selectFirst();return null;});
            shot("metadata");stop();
            System.out.println("PASS modified file requests approval and resets retention, no content in connection mode");
        }
        waitFor("history",()->((ComboBox<?>)find("simple-sessions")).getItems().size()>=(nox?2:4));
        fx(()->{((ComboBox<?>)find("simple-sessions")).show();return null;});
        Thread.sleep(150);
        fx(()->{
            var picker=(ComboBox<?>)find("simple-sessions");
            picker.hide();
            picker.getSelectionModel().select(picker.getItems().size()-1);return null;
        });
        waitFor("reopen",()->ui.idle() && session.equals(ui.guide.monitor.session) && has("JSON"));
        check(fx(()->!ui.network.active() && !ui.discovery.active()),"Reopened a listener");
        choose("JSON");shot("history");
        System.out.println("PASS restart 1 action, stored sessions "+new SimpleHistory(ui.store(),ui.project()).list().stream().map(SimpleHistory.Entry::count).toList());
    }
    private static void awaitNoTraffic()throws Exception{
        waitFor("table attached",()->table()!=null);
        check(fx(()->table().getItems().isEmpty()),"Traffic in empty state");
    }
    private static void awaitEmpty()throws Exception{
        waitFor("empty",()->find("guide-drop")!=null && table()!=null);
        shot("empty");
    }
    private static void awaitConsent(Path file)throws Exception{
        drop(file);shot("ready");click("simple-start");
        waitFor("permission",()->ui.idle() && find("guide-start")!=null);
        check(fx(()->!ui.guide.active() && !((RadioButton)find("guide-bytes")).isSelected()),"Consent missing");
        shot("consent");
    }
    private static void android(LabProvider provider,boolean device)throws Exception{
        var apk=Path.of("out/android-lab/nox/LabGame.apk").toAbsolutePath();
        drop(apk);
        click("simple-start");
        if(device){
            waitFor("device",()->ui.idle() && find("android-device")!=null);
            shot("nox-setup");check(!ui.discovery.active(),"Started without consent");
            System.out.println("PASS real device preflight, no capture or installation");return;
        }
        waitFor("provider setup",()->ui.idle() && find("android-release")!=null && find("android-setup")!=null);
        shot("simulation-no-provider");
        provider.absent=false;
        click("guide-android");
        waitFor("confirm",()->ui.idle() && find("guide-start")!=null);shot("simulation-approval");
        click("guide-bytes");click("guide-start");waitFor("ready",()->provider.started && find("guide-stop")!=null);
        Thread.sleep(1400);shot("simulation-waiting");provider.send();
        waitFor("messages",()->table()!=null && !table().getItems().isEmpty());
        fx(()->{table().getSelectionModel().selectFirst();return null;});
        check(fx(()->!detail().isBlank()),"Missing selection");
        shot("simulation-live");stop();
        click("simple-start");waitFor("one retry",()->provider.started && find("guide-stop")!=null);
        provider.send();waitFor("messages",()->table()!=null && !table().getItems().isEmpty());stop();
        provider.mismatch=true;click("simple-start");
        waitFor("new agreement",()->find("android-version-consent")!=null && find("guide-start").isDisabled());
        check(!provider.started,"Wrong approval scope");shot("simulation-mismatch");
        System.out.println("PASS simulated Android, alternate source, direct selection, one-click restart, change of version blocks");
    }
    @SuppressWarnings("unchecked")
    private static void identity(LabProvider provider)throws Exception{
        provider.absent=false;
        drop(Path.of("out/android-lab/nox/LabGame.apk").toAbsolutePath());
        click("simple-start");
        waitFor("identity consent",()->ui.idle() && find("guide-start")!=null);
        shot("approval");click("guide-bytes");click("guide-start");
        waitFor("ready",()->provider.started && find("guide-stop")!=null);
        provider.identities(false);
        waitFor("scoped results",()->table()!=null && table().getItems().size()==4 &&
                "GAME".equals(((ComboBox<?>)find("simple-application")).getValue()));
        fx(()->{
            var data=table().getItems();
            check(data.stream().allMatch(r->r.identity().uid()==10606 && r.identity().display().equals("OTD Lab Game")),"Wrong app");
            check(data.stream().filter(r->r.direction().equals("SENT")).count()==2 &&
                    data.stream().filter(r->r.direction().equals("RECEIVED")).count()==2,"Direction");
            check(data.stream().allMatch(r->!r.destination().contains("10.215.173.1")),"Local server");
            check(data.get(3).destination().equals("api.game.example:80"),"Missing host on response");
            table().getSelectionModel().select(2);
            return null;
        });
        waitFor("unknown warning",()->find("simple-unknown").isVisible());
        shot("messages");
        click("simple-diagnostic");
        waitFor("pipeline counts",()->javafx.stage.Window.getWindows().stream().anyMatch(w->
                w.getScene()!=null && w.getScene().lookup("#simple-pipeline-ready")!=null));
        var diagnostic=fx(()->javafx.stage.Window.getWindows().stream().filter(w->w.getScene()!=null &&
                w.getScene().lookup("#simple-pipeline-ready")!=null).findFirst().orElseThrow());
        var pipeline=fx(()->{
            var scene=diagnostic.getScene();
            scene.getRoot().applyCss();scene.getRoot().layout();
            return SwingFXUtils.fromFXImage(scene.snapshot(null),null);
        });
        ImageIO.write(pipeline,"png",root.resolve("pipeline.png").toFile());
        fx(()->{((ButtonBase)diagnostic.getScene().lookup(".button-bar .button")).fire();return null;});
        click("simple-info");
        waitFor("identity details",()->javafx.stage.Window.getWindows().stream().anyMatch(w->
                w.getScene()!=null && w.getScene().lookup("#simple-log-compare")!=null));
        var details=fx(()->javafx.stage.Window.getWindows().stream().filter(w->w.getScene()!=null &&
                w.getScene().lookup("#simple-log-compare")!=null).findFirst().orElseThrow());
        var snapshot=fx(()->{
            var scene=details.getScene();
            scene.getRoot().applyCss();scene.getRoot().layout();
            return SwingFXUtils.fromFXImage(scene.snapshot(null),null);
        });
        ImageIO.write(snapshot,"png",root.resolve("details.png").toFile());
        fx(()->{((ButtonBase)details.getScene().lookup(".button-bar .button")).fire();return null;});
        click("simple-unknown");
        check(fx(()->table().getItems().size()==1 && table().getItems().getFirst().identity().display().isBlank()),"Unknown");
        shot("unknown");click("simple-unknown");
        fx(()->{
            check(table().getItems().size()==5,"Out of scope app");
            ((ComboBox<String>)find("simple-format")).setValue("HTTP");
            ((TextField)find("simple-search")).setText("api.game");
            check(table().getItems().size()==2,"Search + format");
            table().getSelectionModel().select(1);return null;
        });
        shot("search");
        fx(()->{
            ((TextField)find("simple-search")).clear();
            ((ComboBox<String>)find("simple-format")).setValue("ALL");
            return null;
        });
        click("simple-pause");provider.identities(true);
        waitFor("continued while frozen",()->ui.guide.monitor.status().saved()>=531);
        check(fx(()->table().getItems().size()==5),"Moved during pause");
        shot("paused");click("simple-latest");
        waitFor("newer window",()->table().getItems().size()==512 && find("simple-older").isVisible());
        click("simple-older");
        waitFor("history of source",()->has("HTTP") && find("simple-newer").isVisible());
        choose("HTTP");shot("older");click("simple-newer");
        waitFor("newer page",()->table().getItems().size()==512);
        click("simple-latest");
        check(fx(()->ui.guide.monitor.status().saved()==531),"Unexpected count");
        provider.resetAttempt();
        waitFor("reset available",()->has("TCP"));
        fx(()->{((ComboBox<String>)find("simple-format")).setValue("TCP");return null;});
        choose("TCP");
        check(fx(()->detail().contains("RST") && detail().contains("SYN") && detail().contains(":3111")
                && table().getSelectionModel().getSelectedItem().size()==0),"Opening reset");
        shot("reset");
        stop();
        check(fx(()->ui.guide.monitor.status().saved()==534),"Missing opening frames");
        System.out.println("PASS SIMULATION visible TCP opening reset, zero application bytes");
        System.out.println("PASS SIMULATION game/UID, two directions, HTTP host, other UID excluded, unknown count, quick search and filters");
        System.out.println("PASS pause, 531 stored, 512 active, older/newer accessible");
    }
    public static void main(String[] args)throws Exception{
        if(args.length!=2 || !Set.of("windows","english","simulation","device","nox","identity").contains(args[0]))throw new IllegalArgumentException();
        root=Files.createDirectory(Path.of(args[1]).toAbsolutePath());
        boolean en=args[0].equals("english"),device=args[0].equals("device");
        Platform.startup(()->Platform.setImplicitExit(false));
        try(var provider=new LabProvider()){
            fx(()->{
                var prefs=new Preferences(root.resolve("desktop.properties"));prefs.change(!en,en);
                ui=new Workspace(new Stage(),prefs);
                if(!device){
                    ui.guide.monitor.devices=provider;
                    ui.guide.monitor.liveFactory=provider::create;
                    ui.guide.planner=(data,c)->InvestigationPlanner.plan(data,c,
                            new InvestigationPlanner.Inventory("ABSENT",List.of(),true,1));
                }
                ui.show();ui.stage.setWidth(Integer.getInteger("lab.width",en?1920:1280));
                ui.stage.setHeight(Integer.getInteger("lab.height",en?1080:720));
                return null;
            });
            waitFor("project",()->ui.project()!=null && ui.idle());
            if(args[0].equals("identity"))identity(provider);
            else if(device || args[0].equals("simulation"))android(provider,device);
            else desktop(args[0].equals("nox"));
        }finally{
            fx(()->{if(ui!=null){ui.close();ui.stage.hide();}return null;});Platform.exit();
        }
    }
}
