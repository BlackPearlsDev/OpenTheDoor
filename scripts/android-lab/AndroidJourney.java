package openthedoor.desktop;

import java.nio.file.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.stage.Stage;
import javax.imageio.ImageIO;
import openthedoor.android.*;
import openthedoor.storage.*;
import openthedoor.inspection.InvestigationPlanner;

/** Separate, opt-in windows for the real Nox prerequisite check and simulated UI states. */
public final class AndroidJourney {
    private static Workspace ui;
    private static Path root;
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
        fx(()->{((ButtonBase)find(id)).fire();return null;});
    }
    private static void shot(String name)throws Exception{
        var image=fx(()->{
            var scene=ui.stage.getScene();
            scene.getRoot().applyCss();scene.getRoot().layout();
            return SwingFXUtils.fromFXImage(scene.snapshot(null),null);
        });
        ImageIO.write(image,"png",root.resolve(name+".png").toFile());
    }
    private static void observe(LabProvider provider,boolean raw)throws Exception{
        click("guide-observe");
        waitFor("Start",()->ui.idle() && find("guide-start")!=null);
        check(fx(()->!((RadioButton)find("guide-bytes")).isSelected()),"Consent reset");
        if(raw)click("guide-bytes");
        shot(raw?"simulation-deep":"simulation-ready");
        click("guide-start");
        waitFor("Connected",()->provider.started && find("guide-state") instanceof Label l &&
                (l.getText().contains("lancer")||l.getText().contains("launch")));
        var job=ui.discovery.service().liveJob();
        check(job.progress().delivered()==0,"No traffic until play");
        if(!raw)shot("simulation-waiting");
        provider.send();
        waitFor("Live packets",()->find("guide-events") instanceof TableView<?> table && table.getItems().size()==10);
        check(job.progress().active(),"Stopped too early");
        if(raw)shot("simulation-live");
        var id=job.progress().id();
        var service=new InspectionService(ui.store(),ui.project());
        var source=new InspectionService.Source(true,id);
        check(service.entry(source,1).available()==raw,"Retention");
        check(ObservationStatus.contacts(ui.discovery.service(),id).size()>0,"Live destinations");
        if(!raw){
            click("guide-diagnostic");
            waitFor("Diagnostics",()->find("guide-status")!=null && ui.guide.active());
            shot("simulation-diagnostic");click("guide-status");
        }
        click("guide-stop");
        waitFor("Stop",()->ui.idle() && find("guide-again")!=null);
        check(job.await().state().equals("COMPLETE"),"Job failed");
        check(!provider.started && provider.stops==provider.removed,"Leaked provider");
        check(new DiscoveryStore(ui.store(),ui.project()).summary(id).keepBytes()==raw,"Retention mismatch");
        System.out.println("PASS simulation clicks="+(raw?3:2)+" deep="+raw+" saved="+job.progress().stored()+" stops="+provider.stops);
        if(raw){
            click("guide-inspect");
            waitFor("Inspector",()->ui.idle() && find("pi-table") instanceof TableView<?> v && !v.getItems().isEmpty());
            check(fx(()->!((CheckBox)find("pi-reveal")).isSelected()),"Hidden bytes");
            click("pi-reveal");
            waitFor("Payload",()->ui.idle() && find("pi-hex") instanceof ListView<?> v && !v.getItems().isEmpty());
            shot("simulation-inspector");
        }
    }
    private static void edgeCases(LabProvider provider)throws Exception{
        uiCheck("android-device");
        check(fx(()->find("guide-start")==null),"No default on two instances");
        fx(()->{
            var pick=(ComboBox<?>)find("android-device");
            pick.requestFocus();
            pick.getSelectionModel().select(1);
            return null;
        });
        uiCheck("android-install");
        check(fx(()->find("guide-start")==null),"Wrong instance");
        fx(()->{
            var pick=(ComboBox<?>)find("android-device");
            pick.getSelectionModel().select(0);
            return null;
        });
        uiCheck("android-version-consent");
        check(fx(()->find("guide-start").isDisabled()),"Version opt-in required");
        shot("simulation-version");
        click("android-version-consent");
        check(fx(()->!find("guide-start").isDisabled()),"Version opt-in accepted");
        provider.multiple=provider.mismatch=false;
        provider.offline=true;
        click("guide-android");
        uiCheck("guide-android");
        check(fx(()->find("guide-start")==null),"Unauthorized device");
        shot("simulation-unauthorized");
        provider.offline=false;
        provider.deny=true;
        click("guide-android");uiCheck("guide-start");
        fx(()->{ui.stage.setWidth(1366);ui.stage.setHeight(768);return null;});
        click("guide-start");
        waitFor("Consent",()->find("guide-state") instanceof Label l && l.getText().contains("Autoriser"));
        shot("simulation-consent");
        uiCheck("guide-again");
        var denied=ui.discovery.service().liveJob().progress();
        check(denied.issue().equals("ANDROID_CONSENT") && denied.stored()==0 && provider.stops==0,"Consent");
        shot("simulation-timeout");
        provider.deny=false;
        click("guide-again");uiCheck("guide-start");click("guide-start");
        waitFor("No traffic",()->find("guide-state") instanceof Label l && l.getText().contains("lancer"));
        click("guide-diagnostic");
        waitFor("No traffic diagnostic",()->find("guide-status")!=null);
        shot("simulation-quiet");click("guide-status");
        provider.disconnected=true;provider.started=false;provider.close();
        uiCheck("guide-again");
        var lost=ui.discovery.service().liveJob().progress();
        check(lost.issue().equals("ANDROID_DISCONNECTED") && lost.stored()==0,"Loss");
        shot("simulation-disconnected");
        click("guide-again");uiCheck("android-launch");
        shot("simulation-closed");
        provider.disconnected=false;
        click("guide-android");uiCheck("guide-start");click("guide-start");
        waitFor("Reconnect",()->provider.started && find("guide-state") instanceof Label l && l.getText().contains("lancer"));
        provider.send();
        waitFor("After reconnect",()->find("guide-events") instanceof TableView<?> table && table.getItems().size()==10);
        click("guide-stop");uiCheck("guide-again");
        check(ui.discovery.service().liveJob().progress().stored()==10,"Live restore");
        System.out.println("PASS simulation multiple / version / unauthorised / timeout / quiet / disconnect / closed / restart");
    }
    private static void uiCheck(String id)throws Exception{waitFor(id,()->ui.idle() && find(id)!=null);}
    public static void main(String[] args)throws Exception{
        if(args.length!=2 || !java.util.Set.of("--device","--simulation","--english","--refusal").contains(args[0]))
            throw new IllegalArgumentException("--device|--simulation|--english|--refusal NEW_DIRECTORY");
        boolean device=args[0].equals("--device"),en=args[0].equals("--english");
        root=Files.createDirectory(Path.of(args[1]).toAbsolutePath());
        Path input=Path.of("out/android-lab/nox/LabGame.apk").toAbsolutePath();
        Platform.startup(()->Platform.setImplicitExit(false));
        try(var provider=new LabProvider()){
            if(args[0].equals("--refusal")){
                provider.absent=false;
                provider.multiple=provider.mismatch=true;
            }
            fx(()->{
                var prefs=new Preferences(root.resolve("desktop.properties"));prefs.change(!en,en);
                ui=new Workspace(new Stage(),prefs);
                ui.guide.tutorialMode(true); // Exercise the optional historical workflow.
                if(!device){
                    ui.guide.monitor.devices=provider;
                    ui.guide.monitor.liveFactory=provider::create;
                    ui.guide.planner=(data,c)->InvestigationPlanner.plan(data,c,
                            new InvestigationPlanner.Inventory("ABSENT",java.util.List.of(),true,1));
                }
                ui.show();ui.stage.setWidth(Integer.getInteger("lab.width",en?1920:1280));
                ui.stage.setHeight(Integer.getInteger("lab.height",en?1080:720));
                return null;
            });
            waitFor("Ready",()->ui.project()!=null && ui.idle());
            fx(()->{ui.guide.accept(input);return null;});
            click("guide-analyze");
            waitFor("Analysis",()->ui.idle() && find("guide-observe")!=null);
            var app=fx(()->AndroidPlan.game(ui.guide.run.data()));
            System.out.println("Analysis "+app);
            check(app.packageName().equals("org.openthedoor.lab.game") && app.installable(),"APK identity");
            shot("analysis");
            click("guide-observe");
            waitFor("Preparation",()->ui.idle() && find("guide-reason")!=null);
            check(!ui.discovery.active(),"Started on its own");
            if(args[0].equals("--refusal"))edgeCases(provider);
            else if(device){
                shot("device");
                var choice=fx(()->(AndroidDevices.Device)((ComboBox<?>)find("android-device")).getValue());
                check(choice!=null && choice.online() && choice.label().equals("NoxPlayer"),"Expected one running Nox");
                System.out.println("PASS "+choice.label()+" SDK="+choice.sdk()+" application="+choice.game().presence()+
                        " provider="+choice.provider().presence());
                fx(()->{((TitledPane)find("android-alternatives")).setExpanded(true);return null;});
                click("android-probe");
                waitFor("Probe",()->ui.idle() && find("android-probe-result")!=null);
                shot("device-link");
                check(!ui.discovery.active(),"Probe must not start capture");
                System.out.println("PASS Android-local probe. No permission action or game capture.");
            }else{
                check(fx(()->find("android-setup")!=null),"Setup action");
                shot("simulation-setup");
                provider.absent=false;
                for(boolean deep:new boolean[]{false,true}){
                    fx(()->{ui.guide.selected("analysis");ui.guided();return null;});
                    observe(provider,deep);
                }
                check(ui.store().integrity(ui.project()),"SQLite");
                check(ui.discovery.service().data().history().size()==2,"Distinct observations");
            }
        }finally{
            fx(()->{if(ui!=null){ui.close();ui.stage.hide();}return null;});
            Platform.exit();
        }
    }
}
