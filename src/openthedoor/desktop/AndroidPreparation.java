package openthedoor.desktop;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.List;
import java.util.ResourceBundle;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import openthedoor.android.AndroidDevices;
import openthedoor.android.AndroidDevices.*;
import openthedoor.android.AndroidLive;
import openthedoor.android.AndroidPlan;
import openthedoor.android.AndroidPlan.Game;
import openthedoor.android.AndroidPlan.Step;
import static openthedoor.desktop.GuideUi.*;

/** Step four only. A device check never authorizes installation, capture or recording. */
final class AndroidPreparation {
    private final GuideMonitor monitor;
    private final GuidedPane guide;
    private final Workspace ui;
    private int generation;
    private String pending="", notice="", failure="";
    private Game game;
    private Inventory inventory;
    private Device selected;

    AndroidPreparation(GuideMonitor monitor) {
        this.monitor=monitor;
        guide=monitor.guide;
        ui=monitor.ui;
    }

    private String t(String key) {
        return ResourceBundle.getBundle("openthedoor.desktop.messagesAndroid",
                ui.french()?Locale.FRENCH:Locale.ROOT,
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES)).getString(key);
    }

    void reset() {
        generation++;
        pending=notice=failure="";
        game=null;
        inventory=null;
        selected=null;
    }

    @FunctionalInterface
    private interface Request { void run(AndroidDevices devices) throws IOException; }
    private record Check(Game game, Inventory inventory) {}

    void prepare() {
        if(pending.isEmpty())check("search","","checkError",devices->{});
    }

    /** Serialize actions with the workspace, discard callbacks after a new client or project. */
    private void check(String progress,String result,String error,Request action) {
        if(!pending.isEmpty() || guide.active() || !guide.hasRun())return;
        int ticket=++generation;
        var run=guide.run;
        var devices=monitor.devices;
        String preferred=selected!=null?selected.pseudonym():monitor.preferredDeviceKey;
        pending=progress;
        notice=failure="";
        ui.async(()->{
            action.run(devices);
            var app=AndroidPlan.game(run.data());
            return new Check(app,devices.inventory(app.packageName()));
        },checked->{
            if(ticket!=generation || run!=guide.run)return;
            pending="";
            game=checked.game();
            inventory=checked.inventory();
            var choices=inventory.devices();
            selected=choices.stream().filter(d->d.pseudonym().equals(preferred)).findFirst().orElse(null);
            notice=selected==null && result.equals("linked")?"":result;
            if(selected==null && choices.size()==1 && (preferred==null || preferred.isEmpty()))
                selected=choices.getFirst();
            if(guide.single() && selected!=null && selected.online())
                ui.message("[OK]  "+guide.simple.t("device").formatted(GuidedPane.clean(selected.label())));
            if(guide.single() && selected!=null && AndroidPlan.step(game,inventory,selected)==Step.READY
                    && !game.different(selected.game())){
                var device=selected;
                if(guide.simple.tryAgain("ANDROID",List.of(device,game.packageName()),raw->monitor.startAndroid(device,raw)))return;
            }
            if(guide.single() && (selected==null || game.different(selected.game()) ||
                    AndroidPlan.step(game,inventory,selected)!=Step.READY))guide.simple.forgetApproval();
            guide.simple.cancelIntent();
            guide.refresh();
        },()->{
            if(ticket!=generation || run!=guide.run)return;
            pending="";
            failure=error;
            guide.simple.cancelIntent();
            inventory=null;
            guide.refresh();
        });
        guide.refresh();
    }

    private Label reason(String key) {
        var label=intro(t(key));
        label.setId("guide-reason");
        return label;
    }

    private Button retry() { return primary("guide-android",guide.t("detect"),this::prepare); }

    Node view(Node alternatives) {
        var box=new VBox(10,heading(guide.t("method.ANDROID")+"   ·   "+guide.name()));
        if(!pending.isEmpty()) {
            box.getChildren().addAll(intro(t(pending)),new ProgressBar());
            return box;
        }
        var extra=new VBox(9,caption(t("npcap")),alternatives);
        if(inventory==null) {
            box.getChildren().addAll(reason(failure.isEmpty()?"checkError":failure),actions(retry()));
        } else {
            if(!game.packageName().isBlank()) {
                String version=version(game.version(),game.code());
                box.getChildren().add(fact(t("package"),game.packageName()+"   ·   "+version));
            }
            if(!game.abi().isBlank())extra.getChildren().add(fact(t("architecture"),GuidedPane.clean(game.abi())));
            if(!game.sha256().isBlank())extra.getChildren().add(fact("SHA-256",game.sha256()));
            var body=new VBox(guide.single()?5:10);
            if(!inventory.devices().isEmpty()) {
                var tools=new VBox(8);
                extra.getChildren().addFirst(tools);
                box.getChildren().add(picker(body,tools));
                diagnostics(tools);
            }
            populate(body);
            box.getChildren().add(body);
        }
        if(guide.single()){
            box.setSpacing(5);
            box.getChildren().removeFirst();

        }
        var fold=details(t("options"),extra);
        fold.setId("android-alternatives");
        box.getChildren().add(fold);
        return box;
    }

    private String version(String version,int code) {
        String name=GuidedPane.clean(version);
        if(code>=0)name=name.isBlank()?"#"+code:name+"  (#"+code+")";
        return name.isBlank()?t("unknownVersion"):t("version")+" "+name;
    }

    private String label(Device device) {
        return GuidedPane.clean(device.label())+
                (device.android().isBlank()?"":"   ·   Android "+GuidedPane.clean(device.android()))+
                "   ·   "+device.serial();
    }

    /** Keep focus in the picker while arrow keys change the selected device. */
    private Node picker(VBox body,VBox tools) {
        var picker=new ComboBox<Device>();
        picker.setId("android-device");
        picker.setAccessibleText(t("device"));
        picker.setPromptText(t("choose"));
        picker.setConverter(NetworkControls.display(this::label));
        picker.setMinWidth(0);
        picker.setMaxWidth(620);
        picker.getItems().setAll(inventory.devices());
        picker.setValue(selected);
        picker.setOnAction(event->{
            selected=picker.getValue();
            if(guide.single())guide.simple.forgetApproval();
            notice=failure="";
            diagnostics(tools);
            body.getChildren().clear();
            populate(body);
        });
        var caption=caption(t("device"));
        caption.setLabelFor(picker);
        caption.setPrefWidth(200);
        HBox.setHgrow(picker,Priority.ALWAYS);
        var row=new HBox(18,caption,picker);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private void diagnostics(VBox box) {
        box.getChildren().clear();
        var target=selected;
        if(target!=null && target.online())
            box.getChildren().add(actions(secondary("android-probe",t("probe"),()->
                    check("probing","linked","linkError",devices->AndroidLive.testConnection(target))),
                    caption(t("probeHelp"))));
    }

    private void populate(VBox body) {
        var device=selected;
        if(notice.equals("linked")) {
            var result=caption(t("linked"));
            result.setId("android-probe-result");
            body.getChildren().add(result);
        }
        if(device==null && !inventory.devices().isEmpty() && !game.packageName().isBlank()) {
            body.getChildren().addAll(reason("select"),actions(link("guide-android",guide.t("detect"),this::prepare)));
            return;
        }
        var step=AndroidPlan.step(game,inventory,device);
        if(device!=null && device.online() && step!=Step.UNKNOWN_GAME) {
            var app=device.game();
            String status=switch(app.presence()) {
                case INSTALLED -> t(game.different(app)?"mismatch":"installed")+"   ·   "+version(app.version(),app.code());
                case ABSENT -> t("notInstalled");
                case UNKNOWN -> t("notChecked");
            };
            body.getChildren().add(fact(t("state"),status));
        }
        Path apk=guide.inputPath();
        boolean canInstall=device!=null && device.sdk()>=24 && apk!=null && game.installable()
                && apk.getFileName()!=null && apk.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".apk");
        boolean opened=notice.equals("storeOpened") && (step==Step.SETUP || step==Step.UPDATE);
        boolean launched=notice.equals("launched") && device==null;
        String hint=switch(step) {
            case UNKNOWN_GAME -> "unknown";
            case START_NOX -> "startNox";
            case CHECK -> device!=null?"unknownProvider":inventory.noxRunning() || inventory.avdRunning()?"disconnected":
                    inventory.avdInstalled()?"avd":"noDevices";
            case OFFLINE -> switch(device.state()) {
                case "unauthorized" -> "unauthorized";
                case "profile" -> "profile";
                default -> "offline";
            };
            case UNKNOWN_APP -> "unknownApp";
            case ABSENT -> canInstall?"absent":"manual";
            case SHARED -> "shared";
            case UNSUPPORTED -> "unsupported";
            case SETUP -> "setup";
            case UPDATE -> "update";
            case READY -> "ready";
        };
        body.getChildren().add(reason(opened || launched?notice:hint));
        Button action=switch(step) {
            case UNKNOWN_GAME -> primary("android-change",guide.t("change"),guide::browse);
            case START_NOX -> launched?retry():primary("android-launch",t("launch"),
                    ()->check("launching","launched","launchError",AndroidDevices::launchNox));
            case ABSENT -> canInstall?primary("android-install",t("install"),()->install(device,apk)):retry();
            case SETUP, UPDATE -> opened?retry():primary("android-setup",t("configure"),()->store(device));
            case READY -> start(body,device);
            default -> retry();
        };
        var buttons=actions(action);
        if(opened)buttons.getChildren().add(link("android-setup",t("store"),()->store(device)));
        else if(!action.getId().equals("guide-android"))
            buttons.getChildren().add(link("guide-android",guide.t("detect"),this::prepare));
        if(step==Step.SETUP || step==Step.UPDATE)
            buttons.getChildren().add(link("android-release",guide.simple.t("alternative"),()->{
                int ticket=generation;
                if(NetworkControls.confirm(ui,guide.simple.t("alternative"),guide.simple.t("releaseConsent").formatted(label(device)),false)
                    && ticket==generation && device==selected)
                    check("opening","storeOpened","storeError",d->d.openRelease(device.serial()));
            }));
        body.getChildren().add(buttons);
    }

    private Button start(VBox body,Device device) {
        var recording=monitor.recording();
        var button=primary("guide-start",t("start"),()->{
            if(guide.single())guide.simple.grant("ANDROID",List.of(device,game.packageName()),
                    label(device)+" · "+game.packageName(),recording.raw());
            monitor.startAndroid(device,recording.raw());
        });
        if(game.different(device.game())) {
            var accept=new CheckBox(t("different"));
            accept.setId("android-version-consent");
            accept.setWrapText(true);
            button.disableProperty().bind(accept.selectedProperty().not());
            body.getChildren().add(accept);
        }
        body.getChildren().addAll(caption(t("precaution")),recording.view(),
                caption(t("limits")+"   ·   "+guide.t("consent")));
        return button;
    }

    private void store(Device device) {
        int ticket=generation;
        if(NetworkControls.confirm(ui,t("store"),t("openConsent").formatted(label(device)),false)
                && ticket==generation && device==selected)
            check("opening","storeOpened","storeError",devices->devices.openStore(device.serial()));
    }

    private void install(Device device,Path apk) {
        int ticket=generation;
        var source=game;
        var content=new VBox(10,text(t("installConsent")),fact(t("device"),label(device)),
                fact(t("file"),apk.toString()),fact(t("package"),source.packageName()),fact("SHA-256",source.sha256()));
        var dialog=NetworkControls.dialog(ui,t("install"),"android-confirm",content,660);
        var confirm=new ButtonType(t("confirm"),ButtonBar.ButtonData.OTHER);
        var cancel=new ButtonType(ui.t("cancel"),ButtonBar.ButtonData.CANCEL_CLOSE);
        var pane=dialog.getDialogPane();
        pane.getButtonTypes().setAll(cancel,confirm);
        var button=(Button)pane.lookupButton(confirm);
        button.setDefaultButton(false);
        button.setId("networkConfirm");
        ((Button)pane.lookupButton(cancel)).setDefaultButton(true);
        if(dialog.showAndWait().orElse(cancel)==confirm && ticket==generation && device==selected)
            check("installing","","installError",devices->
                    devices.install(device.serial(),source.packageName(),apk,source.sha256(),true));
    }
}
