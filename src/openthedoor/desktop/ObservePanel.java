package openthedoor.desktop;

import java.util.*;
import javafx.animation.*;
import javafx.util.Duration;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import openthedoor.discovery.Discovery.Options;
import openthedoor.discovery.nativecap.Npcap;
import openthedoor.inspection.ObservationPlan;
import openthedoor.inspection.ObservationPlan.Candidate;
import openthedoor.network.*;
import openthedoor.storage.*;
import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.NetworkControls.*;

/** Bridges a specific analysis run to an explicitly chosen, project-local source. */
final class ObservePanel {
    private final Workspace ui;
    private final ObservationPlan plan;
    private final Research.Run run;
    private final ResourceBundle texts;
    private final ComboBox<Candidate> targets=new ComboBox<>();
    private final ComboBox<String> method=new ComboBox<>(),type=new ComboBox<>();
    private final ComboBox<Npcap.Device> devices=new ComboBox<>();
    private final CheckBox consent=new CheckBox(),raw=new CheckBox();
    private final Label warning=note(""),advice=note(""),scope=note(""),error=note(""),provider=note("");
    private final TextField address=new TextField(),port=new TextField();
    private final Button start;
    private final VBox live=new VBox(6);
    private final HBox settings=new HBox(8);
    private final Set<String> supported=Set.of("TCP","UDP","HTTP","HTTPS","WS","WSS");
    private Dialog<ButtonType> window;
    private final Candidate manual=new Candidate("",0,"","UNKNOWN","UNKNOWN",false,false,false,false);

    private ObservePanel(Workspace ui,Research.Run run){
        this.ui=ui;this.run=run;this.plan=ObservationPlan.from(run.data());
        texts=ResourceBundle.getBundle("openthedoor.desktop.messagesObserve",ui.french()?Locale.FRENCH:Locale.ROOT,
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
        start=button(t("start"),this::launch,"primary");start.setId("observeStart");
    }
    private String t(String key){return texts.getString(key);}
    private String describe(Candidate c){
        if(c==manual)return t("manual");
        return c.target()+"    ·    "+(c.protocol().equals("UNKNOWN")?t("unknown"):c.protocol())+
                (c.secondary()?"    ·    "+t("aux"):"");
    }
    private String advice(Candidate c){
        String hint=c==manual?t("missing"):c.secondary()?t("auxHint"):!c.automatic()?t("verify"):
                plan.android()?"":c.local()?t("localHint"):t("captureHint");
        if(c.port()>0)hint+="   "+t(c.explicit()?"declared":"usual")+" "+c.port()+".";
        if(c.encrypted())hint+="   "+t("secure");
        return (plan.android()?t("androidHint")+"   ":"")+hint;
    }
    static Node recommendation(Workspace ui,Research.Run run){
        var panel=new ObservePanel(ui,run);
        var pick=panel.plan.choices().isEmpty()?panel.manual:panel.plan.choices().getFirst();
        var action=button(panel.t("open"),panel::open,"primary","compact");action.setId("observePlan");
        var first=label(panel.t(pick.method(panel.plan.android()))+"   ·   "+panel.describe(pick),"section");
        first.setId("observeSummary");first.setMinWidth(0);
        first.setMaxWidth(Double.MAX_VALUE);HBox.setHgrow(first,Priority.ALWAYS);
        var text=note(panel.advice(pick));text.setWrapText(true);text.setMinHeight(Region.USE_PREF_SIZE);
        var body=new VBox(5,row(12,first,action),text);
        body.getStyleClass().add("metrics");return body;
    }

    private void open(){
        if(window!=null){refresh();window.show();return;}
        targets.setId("observeTarget");targets.setConverter(display(this::describe));
        targets.getItems().addAll(plan.choices().stream().limit(500).toList());
        targets.getItems().add(manual);targets.setMaxWidth(Double.MAX_VALUE);
        method.setId("observeMethod");method.setConverter(display(s->t(s.equals("ANDROID")&&!plan.android()?"import":s)));
        method.getItems().setAll("PASSIVE","LOCAL","ANDROID");method.setMaxWidth(Double.MAX_VALUE);
        type.getItems().setAll("TCP","UDP","HTTP","HTTPS","WS","WSS");type.setMaxWidth(Double.MAX_VALUE);
        port.setPromptText("1 – 65535");port.setId("observePort");
        type.setId("observeType");address.setId("observeAddress");address.setPromptText(t("optional"));
        raw.setText(t("raw"));raw.setId("observeRaw");
        consent.setId("observeConsent");consent.setWrapText(true);
        devices.setId("observeDevice");devices.setMaxWidth(Double.MAX_VALUE);
        devices.setConverter(display(d->(d.loopback()?t("loopback"):d.name())+"   ·   "+d.type()));
        live.getChildren().setAll(provider,labeled(t("device"),devices),labeled(t("address"),address));
        settings.getChildren().setAll(labeled(t("protocol"),type),labeled(t("port"),port));
        var details=note(t("limits"));
        warning.getStyleClass().add("warning");
        error.getStyleClass().add("warning");
        var fallback=button(t("import"),this::choose,"compact");fallback.setId("observeImport");
        var test=button(t("demo"),()->{window.close();ui.inspector.demo();},"compact");
        var tools=button(t("advanced"),()->{window.close();ui.navigate("discovery");},"compact");
        var body=new VBox(8,labeled(t("target"),targets),advice,labeled(t("method"),method),settings,live,
                scope,warning,raw,consent,details,actions(tools,test));
        if(plan.limited()||plan.choices().size()>500)body.getChildren().addFirst(note(t("limited")));
        window=dialog(ui,t("open"),"observeDialog",body,640);
        var pane=window.getDialogPane();
        var scroll=(ScrollPane)pane.getContent();
        scroll.setPrefViewportHeight(Math.max(290,Math.min(520,ui.stage.getHeight()-250)));
        VBox.setVgrow(scroll,Priority.ALWAYS);
        pane.setContent(new VBox(6,scroll,error,actions(start,fallback)));
        visible(error,false);
        window.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        ((Button)window.getDialogPane().lookupButton(ButtonType.CLOSE)).setText(t("close"));
        window.setOnHidden(e->{raw.setSelected(false);consent.setSelected(false);});
        targets.setOnAction(e->select());
        method.setOnAction(e->{if(is("PASSIVE")&&devices.getValue()==null)suggestLoopback();refresh();});
        type.setOnAction(e->refresh());
        devices.setOnAction(e->refresh());
        port.textProperty().addListener((o,b,a)->refresh());
        address.textProperty().addListener((o,b,a)->refresh());
        raw.setOnAction(e->refresh());
        consent.selectedProperty().addListener((o,b,a)->enable());
        targets.getSelectionModel().selectFirst();select();
        provider.setText(t("checking"));
        window.show();
        ui.async(()->{
            var status=Npcap.status();
            return new Inventory(status,Npcap.devices().stream().filter(Npcap.Device::available).toList());
        },list->{
            devices.getItems().setAll(list.values());
            provider.setText("Npcap    "+ui.discovery.t(list.status()));
            if(is("PASSIVE")){suggestLoopback();refresh();}
        },()->{provider.setText(t("noDriver"));if(is("PASSIVE"))refresh();});
    }
    private record Inventory(String status,List<Npcap.Device> values){}
    private void select(){
        var c=targets.getValue();
        if(c==null)return;
        advice.setText(advice(c));
        port.setText(c.port()==0?"":String.valueOf(c.port()));
        type.setValue(supported.contains(c.protocol())?c.protocol():c.transport().isEmpty()?null:c.transport());
        address.setText(ObservationPlan.address(c));
        devices.getSelectionModel().clearSelection();
        suggestLoopback();
        String choice=c.method(plan.android());
        method.setValue(choice.equals("VERIFY")?"PASSIVE":choice);
        refresh();
    }
    private void suggestLoopback(){
        if(targets.getValue()!=null&&targets.getValue().local()&&!plan.android())
            devices.getItems().stream().filter(Npcap.Device::loopback).findFirst().ifPresent(devices::setValue);
    }
    private static void visible(Node node,boolean value){node.setVisible(value);node.setManaged(value);}
    private int port(){
        String s=port.getText().strip();
        if(!s.matches("[1-9][0-9]{0,4}")||Integer.parseInt(s)>65535)throw new IllegalArgumentException("PORT");
        return Integer.parseInt(s);
    }
    private String rule(){
        if(type.getValue()==null)throw new IllegalArgumentException("TYPE");
        return ObservationPlan.scope(type.getValue().equals("UDP")?"UDP":"TCP",port(),address.getText());
    }
    private boolean is(String value){return value.equals(method.getValue());}
    private void enable(){
        boolean disabled=!is("ANDROID") && (!consent.isSelected()||type.getValue()==null||is("PASSIVE")&&devices.getValue()==null);
        start.setDisable(disabled);
    }
    private void refresh(){
        var name=type.getValue();
        boolean file=is("ANDROID"),server=is("LOCAL"),secure="HTTPS".equals(name)||"WSS".equals(name);
        warning.setText(t(file?(plan.android()?"appWarning":"fileLimit"):server&&secure?"certificate":raw.isSelected()?"scopeTip":"scopeWarning"));
        visible(live,!file&&!server);
        visible(settings,!file);visible(raw,!file&&!(server&&secure));visible(consent,!file);
        consent.setSelected(false);
        consent.setText(t(server?"approveLocal":"approveLive"));
        start.setText(t(file?(plan.android()?"prepareAndroid":"select"):server?(secure?"configure":"listen"):"start"));
        error.setText("");visible(error,false);
        if(file)scope.setText(t(plan.android()?"prepareHelp":"fromFile"));
        else if(server)scope.setText(t("serverScope")+(secure?"  "+t("certificate"):""));
        else{
            try{scope.setText(t(address.getText().isBlank()?"wide":"small")+"   "+rule());}
            catch(IllegalArgumentException ex){scope.setText(t("invalid"));}
        }
        enable();
    }
    private void choose(){
        window.close();ui.navigate("discovery");
        var old=ui.discovery.service().fileJob();
        new DiscoveryDialogs(ui.discovery).choose();
        var job=ui.discovery.service().fileJob();
        if(job!=old&&job!=null)watch(job);
    }
    private void watch(CaptureJob job){
        var timer=new Timeline();
        var project=ui.project();
        timer.getKeyFrames().add(new KeyFrame(Duration.millis(250),e->{
            if(!ui.discoveryVisible() || project!=ui.project()){timer.stop();return;}
            var p=job.progress();
            if(p.stored()>0){
                timer.stop();ui.inspector.capture(p.id(),0,1);
            }else if(!p.active()){
                timer.stop();ui.log(t("empty")+" "+ui.discovery.t(p.issue()));
            }
        }));
        timer.setCycleCount(Animation.INDEFINITE);
        timer.play();
        ui.log(t("waiting"));
    }

    private void launch(){
        if(is("ANDROID")){
            if(plan.android()){window.close();ui.guide.androidFromExpert(run);}
            else choose();
            return;
        }
        if(!consent.isSelected()||type.getValue()==null)return;
        boolean keep=raw.isSelected();
        try{
            int number=port();
            if(is("PASSIVE")){
                String expression=rule();
                var dev=devices.getValue();
                if(dev==null||!dev.available())return;
                var service=ui.discovery.service();
                var job=service.live(dev.id(),expression,new Options(keep,false,65535,60,64L<<20,16L<<20));
                window.close();
                ui.discovery.start(()->job);watch(job);
                return;
            }
            var transport=Transport.valueOf(type.getValue());
            var config=new ListenerConfig(UUID.randomUUID().toString(),"Local "+transport+" "+number,"",
                    transport,"127.0.0.1",number,60,16,1048576,false,"/ws",List.of(),404,"","","AUTO");
            window.close();
            if(transport.secure()){ui.network.prepareLocal(config);return;}
            var service=ui.network.service();
            ui.async(()->{
                service.save(config);service.start(config.id(),keep,new char[0]);
                return service.listener(config.id());
            },listener->{
                if(listener.state()==State.RUNNING){
                    ui.log(t("localReady")+" 127.0.0.1 · "+listener.port());
                    ui.inspector.listener(listener.session(),0,0);
                }else{ui.log(t("failed")+" "+listener.error());ui.network.listeners();}
            });
        }catch(IllegalArgumentException ex){error.setText(t("invalid"));visible(error,true);}
        catch(IllegalStateException ex){error.setText(ui.discovery.t("busy"));visible(error,true);}
    }
}
