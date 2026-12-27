package openthedoor.desktop;

import java.net.*;
import java.nio.file.Path;
import java.util.*;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import openthedoor.android.AndroidDevices;
import openthedoor.android.AndroidLive;
import openthedoor.android.AndroidPlan;
import openthedoor.discovery.Discovery.Options;
import openthedoor.discovery.nativecap.Npcap;
import openthedoor.inspection.InvestigationPlanner;
import openthedoor.inspection.InvestigationPlanner.*;
import openthedoor.inspection.ObservationPlan;
import openthedoor.lab.LabService;
import openthedoor.network.*;
import openthedoor.storage.*;
import openthedoor.storage.ObservationStatus.Event;
import static openthedoor.desktop.GuideUi.*;

/** Owns only the source selected in this guide. Advanced tools share its actual services. */
final class GuideMonitor {
    final GuidedPane guide;
    final Workspace ui;
    private Plan choice;
    ObservationStatus status(){return status;}
    CaptureJob captureJob(){return job;}
    String error(){return error;}
    boolean working(){return working;}
    String androidLabel(){return observation==null?"":observation.subject();}
    String androidState(String fallback){
        return observation==null || status==null?fallback:observation.message(status,fallback);
    }
    InspectionService.Source source(){
        return hasSource()?new InspectionService.Source(!capture.isEmpty(),capture.isEmpty()?session:capture):null;
    }
    private int generation, serial;
    private String listener="", error="";
    String method="", session="", capture="";
    private CaptureJob job;
    private int bound;
    private boolean planning, working, reading, registered, running;
    boolean test;
    private ObservationStatus status;
    private Dashboard current;

    AndroidDevices devices=new AndroidDevices();
    String preferredDeviceKey="";
    private final AndroidPreparation android;
    private AndroidObservation observation;
    private List<ObservationPlan.Candidate> hints=List.of();
    interface Factory { AndroidLive create(AndroidDevices devices,AndroidDevices.Device device,AndroidPlan.Game game); }
    Factory liveFactory=AndroidLive::new;

    GuideMonitor(GuidedPane guide){
        this.guide=guide;
        ui=guide.ui;
        android=new AndroidPreparation(this);
    }
    private String t(String key){return guide.t(key);}
    boolean bookmarkable(){return job==null || job.registered();}
    boolean hasSource(){return !session.isEmpty() || !capture.isEmpty();}
    boolean active(){return working || running;}
    int port(){return running?bound:0;}
    boolean canInspect(){return status!=null && !status.recent().isEmpty();}
    void reset() {
        generation++;
        serial++;
        android.reset();
        observation=null;preferredDeviceKey="";hints=List.of();
        choice=null;job=null;current=null;status=null;
        test=planning=working=reading=registered=running=false;
        method=session=capture=listener=error="";
        bound=0;
    }
    void restore(GuidedInvestigation.State s) {
        method=s.method();capture=s.capture();session=s.session();
        test=method.equals("TEST");
        registered=hasSource();
        if(registered)poll();
        if(method.equals("ANDROID") && !capture.isBlank()){
            int ticket=serial;
            var data=ui.discovery.service().data();
            var id=capture;
            ui.async(()->data.summary(id),s1->{
                if(ticket==serial && s1.progress().source().equals("ANDROID")){
                    observation=new AndroidObservation(guide,s1);
                    guide.refresh();
                }
            });
        }
    }
    void prepareTest(){generation++;test=true;planning=false;error="";choice=null;}
    private ListenerConfig practice() {
        return new ListenerConfig(UUID.randomUUID().toString(),"OpenTheDoor · TCP TEST","",Transport.TCP,"127.0.0.1",
                0,60,16,1048576,false,"/ws",List.of(),404,"","","AUTO");
    }
    void prepare(){
        int ticket=++generation;
        test=false;choice=null;error="";
        planning=true;
        var planner=guide.planner;
        var data=guide.run.data();
        var service=ui.discovery.service();
        record Prepared(Plan plan,String deviceKey){}
        ui.async(()->{
            var plan=planner.apply(data,service);
            String preferred="";
            if(plan.method()==Method.ANDROID){
                var game=AndroidPlan.game(data);
                preferred=service.data().history().stream()
                        .filter(s->s.progress().source().equals("ANDROID") && s.filter().equals(game.packageName())
                                && (s.progress().stored()>0 || s.interfaces()>0))
                        .map(s->s.name()).findFirst().orElse("");
            }
            return new Prepared(plan,preferred);
        },result->{
            if(ticket!=generation)return;
            planning=false;choice=result.plan();
            preferredDeviceKey=result.deviceKey();
            if(choice.method()==Method.ANDROID)android.prepare();
            else if(!guide.single() || !simplePlanReady()){guide.simple.cancelIntent();guide.refresh();}
        },()->{if(ticket==generation){planning=false;error="planError";guide.refresh();}});
    }

    private boolean simplePlanReady(){
        if(guide.demo || test)return guide.simple.tryAgain("DEMO","",this::repeatLocal);
        var p=choice;
        if(p.method()==Method.LOCAL && !p.listener().transport().secure())
            return guide.simple.tryAgain("LOCAL",List.of(p.target(),p.route()),this::repeatLocal);
        if(p.method()==Method.PASSIVE){
            for(var nic:p.inventory().devices())
                for(boolean processes:List.of(false,true))
                    if(guide.simple.tryAgain("PASSIVE",List.of(nic.id(),p.filter(),processes),
                            raw->passive(p,nic,raw,processes)))return true;
        }
        guide.simple.cancelIntent();
        return false;
    }
    private void repeatLocal(boolean raw){
        boolean demo=guide.demo && !test;
        local(demo?ListenerConfig.novaDemo():test?practice():choice.listener(),raw,demo?"DEMO":test?"TEST":"LOCAL");
    }
    private void passive(Plan p,Npcap.Device nic,boolean raw,boolean processes){
        capture(()->p.start(ui.discovery.service(),nic,true,raw,processes,guide.inputPath()),"PASSIVE");
    }
    private Button start(Runnable task){return primary("guide-start",t("start"),task);}
    record Recording(Node view,RadioButton deep) {
        boolean raw(){return deep.isSelected();}
    }
    Recording recording(){return recording("guide-");}
    private Recording recording(String prefix){
        var basic=new RadioButton(t("metadata"));
        var deep=new RadioButton(t("record"));
        var group=new ToggleGroup();
        basic.setToggleGroup(group);deep.setToggleGroup(group);basic.setSelected(true);
        basic.setId(prefix+"metadata");deep.setId(prefix+"bytes");
        basic.setWrapText(true);deep.setWrapText(true);
        basic.setAccessibleHelp(t("metadataHelp"));deep.setAccessibleHelp(t("recordHelp"));
        var help=caption(t("metadataHelp"));
        deep.selectedProperty().addListener((o,old,on)->help.setText(t(on?"recordHelp":"metadataHelp")));
        var row=actions(basic,deep);
        var tip=caption(t("forProtocol"));
        tip.visibleProperty().bind(deep.selectedProperty().not());
        tip.managedProperty().bind(tip.visibleProperty());
        row.getChildren().add(tip);
        if(guide.single() && prefix.equals("guide-")){
            deep.setSelected(guide.simple.deep);
            deep.selectedProperty().addListener((o,old,on)->guide.simple.deep=on);
            tip.setText(guide.simple.t("recommended"));
        }
        return new Recording(new VBox(5,row,help),deep);
    }
    private Label reason(String key){
        var info=intro(t(key));info.setId("guide-reason");return info;
    }
    Node plan(){
        if(working)return new VBox(12,intro(t("loading")),new ProgressBar());
        if(active())return new VBox(10,heading(t("live")),primary("guide-rejoin",t("live"),guide::dashboard));
        if(planning)return new VBox(12,intro(t("planning")),new ProgressBar());
        if(!test && choice==null && error.isEmpty() && guide.hasRun()){
            prepare();
            return intro(t("planning"));
        }
        var box=new VBox(guide.single()?6:12);
        if(!error.isEmpty())box.getChildren().add(warning(t(error)));
        if(test || guide.demo && choice!=null){
            boolean demo=!test && guide.demo;
            var raw=recording();
            box.getChildren().addAll(heading(t(demo?"demoPlan":"testPlan")),reason(demo?"demoReason":"testReason"),
                    fact(t("scope"),"127.0.0.1   ·   TCP   ·   "+t("random")),raw.view(),caption(t("consent")),
                    actions(start(()->{
                        if(guide.single())guide.simple.grant(demo?"DEMO":"TEST","",t(demo?"demoPlan":"testPlan")+" · 127.0.0.1 · TCP",raw.raw());
                        repeatLocal(raw.raw());
                    }),
                            link("guide-back",t("back"),guide::home)));
            return box;
        }
        if(choice==null){
            box.getChildren().addAll(intro(t("notReady")),primary("guide-import",t("import"),this::choose));
            return box;
        }
        var p=choice;
        var target=p.target();
        var inventory=p.inventory();
        if(guide.single() && (p.method()==Method.LOCAL || p.method()==Method.PASSIVE)){
            box.getChildren().add(reason("reason."+p.reason()));
        }else box.getChildren().addAll(heading(t("method."+p.method())),reason("reason."+p.reason()),
                fact(t("client"),guide.name()));
        if(target!=null && !guide.single())box.getChildren().add(fact(t("hint"),guide.candidate(target)));
        switch(p.method()){
            case LOCAL -> {
                var config=p.listener();
                if(config.transport().secure()){
                    box.getChildren().addAll(text(t("tls")),primary("guide-certificate",t("configure"),()->{
                        ui.navigate("listener");ui.network.prepareLocal(config);
                    }));
                }else{
                    var raw=recording();
                    box.getChildren().addAll(fact(t("scope"),config.host()+":"+config.port()+"   ·   "+config.transport()),
                            raw.view(),caption(t("consent")),
                            actions(start(()->{
                                if(guide.single())guide.simple.grant("LOCAL",List.of(p.target(),p.route()),
                                        config.transport()+" · "+config.host()+":"+config.port(),raw.raw());
                                local(config,raw.raw(),"LOCAL");
                            }),alternate()));
                }
            }
            case PASSIVE -> {
                var device=new ComboBox<Npcap.Device>();
                device.setId("guide-device");
                device.setAccessibleText(t("device"));
                device.setConverter(NetworkControls.display(d->d.description().isBlank()?d.name():d.description()));
                device.getItems().setAll(inventory.devices());
                device.setMaxWidth(620);
                device.setValue(inventory.devices().stream().filter(d->!d.virtual()&&!d.addresses().isEmpty())
                        .findFirst().orElse(inventory.devices().getFirst()));
                var raw=recording();
                var processes=new CheckBox(t("localProcesses"));
                processes.setId("guide-processes");processes.setWrapText(true);
                box.getChildren().addAll(fact(t("scope"),p.filter()+"   ·   "+t("limits")),
                        NetworkControls.labeled(t("device"),device),
                        text(t(ObservationPlan.address(target).isEmpty()?"portOnly":"shared")),processes,raw.view(),
                        caption(t("consent")),actions(start(()->{
                                    var nic=device.getValue();
                                    if(guide.single())guide.simple.grant("PASSIVE",List.of(nic.id(),p.filter(),processes.isSelected()),
                                            device.getConverter().toString(nic)+" · "+p.filter()+
                                                    (processes.isSelected()?" · "+t("ownerNames"):""),raw.raw());
                                    passive(p,nic,raw.raw(),processes.isSelected());
                                }),alternate()));
            }
            case ANDROID, IMPORT, MANUAL -> {
                if(p.method()==Method.MANUAL)box.getChildren().add(text(t("manual")));
                var zone=card(caption(t("fileHelp")),primary("guide-import",t("import"),this::choose));
                zone.setId("guide-capture-drop");
                guide.drop(zone,this::file);
                if(p.method()==Method.ANDROID)return android.view(androidAlternatives(p,zone));
                box.getChildren().add(zone);
            }
        }
        var why=new VBox(9,fact(t("confidence"),guide.translated("level."+p.confidence())),
                fact(t("prior"),Long.toString(p.matches())),caption(t(p.limited()?"limited":"verify")),
                actions(link("guide-all",t("all"),()->ui.goEasy("endpoints")),
                        link("guide-manual",t("advanced"),()->ui.expert("discovery"))));
        if(target!=null && target.encrypted())why.getChildren().add(text(t("encrypted")));
        box.getChildren().add(details(t("why"),why));
        return box;
    }
    private Node androidAlternatives(Plan plan, Node zone) {
        var box=new VBox(12);
        var target=AndroidPlan.windowsTarget(plan);
        if(target!=null){
            var pick=new ComboBox<Npcap.Device>();
            pick.setId("android-windows-device");
            pick.setAccessibleText(t("device"));
            pick.setConverter(NetworkControls.display(d->d.description().isBlank()?d.name():d.description()));
            pick.getItems().setAll(plan.inventory().devices());
            pick.setPromptText(t("device"));pick.setMaxWidth(620);
            var mode=recording("android-windows-");
            var filter=ObservationPlan.scope(target.transport(),target.port(),ObservationPlan.address(target));
            var windows=secondary("android-windows",t("windowsStart"),()->capture(()->ui.discovery.service().live(
                    pick.getValue().id(),filter,new Options(mode.raw(),false,65535,60,64L<<20,16L<<20)),"PASSIVE"));
            windows.disableProperty().bind(pick.valueProperty().isNull());
            box.getChildren().add(details(t("windows"),new VBox(9,text(t("windowsHint")),
                    fact(t("scope"),filter+"   ·   "+t("limits")),pick,mode.view(),caption(t("consent")),windows)));
        }
        box.getChildren().addAll(zone,actions(link("guide-all",t("all"),()->ui.goEasy("endpoints")),
                link("guide-manual",t("advanced"),()->ui.expert("discovery"))));
        return box;
    }

    void startAndroid(AndroidDevices.Device device,boolean raw){
        if(!guide.hasRun() || active() || choice==null || choice.method()!=Method.ANDROID)return;
        var game=AndroidPlan.game(guide.run.data());
        var live=liveFactory.create(devices,device,game);
        var policy=new Options(raw,false,65535,600,64L<<20,16L<<20);
        capture(()->ui.discovery.service().android(device.pseudonym(),game.packageName(),policy,live),
                "ANDROID",new AndroidObservation(guide,device,game,live,raw));
    }

    private Button alternate(){return link("guide-import",t("import"),this::choose);}
    void choose(){
        if(active()){guide.dashboard();return;}
        var dialog=new FileChooser();
        dialog.setTitle(t("import"));
        dialog.getExtensionFilters().add(new FileChooser.ExtensionFilter("PCAP / PCAPNG","*.pcap","*.pcapng","*.cap"));
        var file=dialog.showOpenDialog(ui.stage);
        if(file!=null)file(file.toPath());
    }
    void file(Path file) {
        guide.simple.forgetApproval();
        capture(()->ui.discovery.service().file(file,false),"IMPORT");
    }
    private void capture(java.util.function.Supplier<CaptureJob> start,String kind){
        capture(start,kind,null);
    }
    private void capture(java.util.function.Supplier<CaptureJob> start,String kind,AndroidObservation androidView){
        if(active() || ui.analyzer.busy()){ui.log(ui.t("finishWork"));return;}
        try{
            var next=start.get();
            reset();
            observation=androidView;
            if(guide.hasRun())hints=ObservationPlan.from(guide.run.data()).choices();
            ui.discovery.track(next);
            job=next;capture=job.progress().id();method=kind;running=true;
            guide.showLive();
            poll();
        }catch(IllegalStateException|IllegalArgumentException failure){
            error="captureError";guide.diagnose();ui.log(t(error));
        }
    }

    private record Started(ListenerView view,boolean sent){}
    private void local(ListenerConfig config,boolean record,String kind){
        if(active() || ui.analyzer.busy())return;
        working=true;error="";
        var network=ui.network.service();
        guide.refresh();
        ui.async(()->{
            var selected=InvestigationPlanner.reusable(network,config);
            if(selected==config)network.save(selected);
            network.start(selected.id(),record,null);
            var view=network.listener(selected.id());
            boolean sent=false;
            if(kind.equals("DEMO") && view.state()==State.RUNNING) {
                try(var socket=new Socket(Proxy.NO_PROXY)){
                    socket.connect(new InetSocketAddress(config.host(),view.port()),1500);
                    socket.getOutputStream().write(LabService.fixtures().getFirst().fixture());
                    socket.shutdownOutput();
                    sent=true;
                }catch(java.io.IOException failed){/* Show the actual listener and the failed example separately. */}
            }
            return new Started(view,sent);
        },result->{
            var v=result.view();
            reset();
            test=kind.equals("TEST");
            listener=v.config().id();session=v.session();method=kind;bound=v.port();
            running=v.state()==State.RUNNING;
            if(!running)error=v.error().equals("PORT_IN_USE")?"conflict":"startError";
            else if(kind.equals("DEMO") && !result.sent())error="demoError";
            registered=true;
            guide.sourceOpened(method);
            guide.showLive();
            poll();
        },()->{working=false;error="startError";guide.refresh();});
    }

    void tick(){
        if(!reading && !working && (running || job!=null && !registered))poll();
    }
    private void poll(){
        if(reading || !hasSource() && listener.isEmpty())return;
        reading=true;
        int ticket=serial;
        var source=job;
        var network=ui.network.service();
        var discovery=ui.discovery.service();
        String key=listener, id=session, cid=capture;
        ui.async(()->{
            if(source!=null)return ObservationStatus.capture(discovery,source);
            if(!cid.isEmpty())return ObservationStatus.stored(discovery,cid);
            if(!key.isEmpty() && network.listener(key).session().equals(id))return ObservationStatus.local(network,key);
            return ObservationStatus.session(network,id);
        },next->{
            if(ticket!=serial)return;
            reading=false;
            boolean ended=running && !next.active();
            boolean first=status==null, hadEvents=canInspect();
            if(running) {
                if(!hadEvents && !next.recent().isEmpty())ui.log(t("firstEvent"));
                if(next.destinations()>(first?0:status.destinations()))ui.log(t("newDestination"));
                if(encrypted(next) && !encrypted(status))ui.log(t("encrypted"));
                if(ended)ui.log(t(next.issue().isEmpty()?"ended":"incomplete"));
            }
            status=next;
            running=next.active();
            if(source!=null && !registered && (source.registered() || !running)){
                registered=true;
                if(source.registered())guide.sourceOpened(method);
            }
            if(ended && registered && bookmarkable())guide.save(method,status.diagnosis()==ObservationStatus.Diagnosis.FAILED?"ERROR":"END");
            if(observation!=null && first && hints.isEmpty() && guide.hasRun())hints=ObservationPlan.from(guide.run.data()).choices();
            if(observation!=null && next.saved()>0 && (first || ended || !hadEvents || next.saved()!=observation.checked))
                observation.correlate(discovery,next,hints);
            if(guide.single())guide.simple.received(next);
            if(first || ended || !guide.single() && hadEvents!=canInspect())guide.refresh();
            else if(current!=null && current.table.getScene()!=null)current.update();
        },()->{
            if(ticket!=serial)return;
            reading=false;error="statusError";
            if(source!=null)running=source.progress().active();
            else if(!key.isEmpty())running=network.listeners().stream().anyMatch(v->id.equals(v.session()) && v.state()==State.RUNNING);
            guide.refresh();
        });
    }

    void stop(){
        if(working || !running)return;
        var network=ui.network.service();
        String id=session,key=listener;
        var source=job;
        working=true;
        guide.refresh();
        ui.async(()->{
            if(source!=null){source.stop();source.await();}
            else if(network.listener(key).session().equals(id))network.stop(key);
            return true;
        },done->{working=false;poll();guide.refresh();},()->{working=false;error="stopError";guide.refresh();});
    }

    void inspectSource(long flow,long seq){
        if(!hasSource())return;
        if(!session.isEmpty())ui.inspector.listener(session,flow,seq);
        else ui.inspector.capture(capture,flow,seq);
    }

    void inspect(Event row){
        if(!canInspect()){if(hasSource())guide.dashboard();else ui.goEasy("inspector");return;}
        var event=row==null?status.recent().getFirst():row;
        guide.openedEvent();
        if(!session.isEmpty())ui.inspector.listener(session,event.flow(),event.seq());
        else ui.inspector.capture(capture,event.flow(),event.seq());
    }

    String observed(){
        if(!canInspect())return t("nothing");
        var e=status.recent().getFirst();
        return e.transport()+"   →   "+e.destination()+"   ·   "+DiscoveryPane.size(e.bytes());
    }
    String relation(){
        if(!guide.hasRun() || !canInspect() || guide.demo || method.equals("TEST"))return t("unverified");
        if(observation!=null && !observation.match.isBlank())return observation.match+"   ·   "+t("corresponds");
        if(hints.isEmpty() && observation==null)hints=ObservationPlan.from(guide.run.data()).choices();
        for(var c:hints){
            if(!c.explicit() || c.secondary())continue;
            String address=ObservationPlan.address(c);
            if(address.isEmpty())continue;
            String expected=(address.contains(":")?"["+address+"]":address)+":"+c.port();
            if(status.recent().stream().anyMatch(e->expected.equals(e.destination())
                    && (c.transport().equals(e.transport()) || c.protocol().equals(e.transport()))))
                return guide.candidate(c)+"   →   "+expected+"   ·   "+t("corresponds");
        }
        return t("unverified");
    }

    private boolean encrypted(ObservationStatus value){
        return value!=null && value.recent().stream().anyMatch(e->
                Set.of("TLS","HTTPS","WSS").contains(e.protocol()) || Set.of("HTTPS","WSS").contains(e.transport()));
    }
    private String scope(){
        if(bound>0)return "127.0.0.1:"+bound;
        return canInspect()?observed():t("unknown");
    }
    private Button stopButton(){
        var b=danger("guide-stop",t(working?"stopping":"stop"),this::stop);b.setDisable(working);return b;
    }
    Node diagnostic(){
        boolean local=!session.isEmpty() || !listener.isEmpty();
        boolean failed=status!=null && status.diagnosis()==ObservationStatus.Diagnosis.FAILED;
        var box=new VBox(12,heading(t("diagnostic")),intro(t(failed?"checkFailed":canInspect()?"received":running && observation==null?"waiting":"nothing")));
        if(!error.isEmpty())box.getChildren().add(warning(t(error)));
        if(observation!=null){
            box.getChildren().addAll(observation.diagnose(this,status,encrypted(status)),fact(t("link"),relation()),
                    actions(primary("guide-status",t("showSession"),guide::dashboard),
                        active()?stopButton():secondary("guide-recheck",t("detect"),guide::plan),
                        link("guide-review",t("review"),guide::review)));
            return box;
        }
        String access=status==null?t("unknown"):t("RUNNING".equals(status.state())?"on":active()?"loading":failed?"failed":"off");
        box.getChildren().addAll(fact(t("confirmed"),access+"   ·   "+scope()),
                fact(t("possible"),t(canInspect()?"hypothesis":local?"noLocal":"noRemote")),
                fact(t("missing"),t(local?"verifyLocal":"verifyNetwork")),
                fact(t("untested"),t("unverified")),fact(t("link"),relation()),
                caption(t(encrypted(status)?"observedTls":"encrypted")));
        box.getChildren().add(actions(primary("guide-status",t(hasSource()?"showSession":"back"),hasSource()?guide::dashboard:guide::home),
                active()?stopButton():alternate(),link("guide-checks",t("advanced"),()->ui.expert("doctor"))));
        return box;
    }
    Node dashboard(){
        current=new Dashboard();
        return current.view();
    }

    private final class Dashboard {
        final TableView<Event> table=new TableView<>();
        final Label state=intro(""),metrics=text(""),activity=caption(""),saved=caption("");
        final Label correlation=caption("");
        final Button inspect=primary("guide-inspect",t("inspect"),guide::inspect);
        final Button next=secondary("guide-more",t("deeper"),guide::more);
        Node view(){
            state.setId("guide-state");
            state.getStyleClass().add("guide-status");
            table.setId("guide-events");
            table.setAccessibleText(t("events"));
            table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
            table.setPrefHeight(162);
            table.setMinHeight(122);
            NetworkControls.column(table,t("time"),135,e->e.time()==null?"—":clock(e.time()));
            NetworkControls.column(table,t("destination"),300,Event::destination);
            NetworkControls.column(table,t("transport"),165,e->e.transport()+
                    (e.protocol().isBlank() || e.protocol().equals("UNKNOWN")?"":"  ·  "+NetworkText.kind(ui,e.protocol())));
            NetworkControls.column(table,t("bytes"),112,Event::bytes);
            for(var c:table.getColumns())c.setSortable(false);
            table.setRowFactory(v->{
                var row=new TableRow<Event>();
                row.setOnMouseClicked(e->{
                    if(!row.isEmpty() && e.getButton()==javafx.scene.input.MouseButton.PRIMARY)inspect(row.getItem());
                });
                return row;
            });
            table.setOnKeyPressed(e->{if(e.getCode()==javafx.scene.input.KeyCode.ENTER && table.getSelectionModel().getSelectedItem()!=null)
                inspect(table.getSelectionModel().getSelectedItem());});
            inspect.setOnAction(e->inspect(table.getSelectionModel().getSelectedItem()));
            String subject=method.equals("TEST")?t("independent"):
                    method.equals("IMPORT") && (guide.demo || !guide.hasRun())?ui.project().name():guide.name();
            var label=heading(subject+"   ·   "+guide.translated("kind."+method));
            var buttons=actions(inspect,active()?stopButton():secondary("guide-again",t("again"),()->{
                if(test)guide.localTest();else if(guide.hasRun())guide.plan();else choose();
            }),secondary("guide-diagnostic",t("diagnostic"),guide::diagnose),
                    link("guide-review",t("review"),guide::review));
            var box=new VBox(10,label,state,metrics,buttons,table,activity,saved,next);
            if(observation!=null){
                box.getChildren().add(1,caption(observation.subject()));
                box.getChildren().add(correlation);
            }
            if(!error.isEmpty())box.getChildren().add(1,warning(t(error)));
            update();
            return box;
        }
        private String clock(long millis) {
            return java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
                    .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"));
        }
        void update(){
            boolean events=canInspect();
            inspect.setDisable(!events);
            next.setVisible(events);next.setManaged(events);
            var s=status;
            table.setPlaceholder(caption(t(running?"nothing":"noSaved")));
            if(s==null){state.setText(t(working?"stopping":error.isEmpty()?"loading":"failed"));return;}
            var key=s.diagnosis();
            boolean failed=key==ObservationStatus.Diagnosis.FAILED;
            boolean file=method.equals("IMPORT");
            var message=t(failed?"failure":working?"stopping":!running?(events?"done":"empty"):
                    file?"importing":!"RUNNING".equals(s.state())?"loading":events?"receiving":method.equals("DEMO")?"waitingDemo":"waiting");
            if(observation!=null){
                if(!working)message=observation.message(s,message);
                correlation.setText(events?t("link")+"   "+relation():t("androidScope"));
            }
            state.setText((bound>0?scope()+"   ·   ":"")+message);
            long seconds=s.elapsed()/1000;
            metrics.setText("%02d:%02d:%02d".formatted(seconds/3600,seconds/60%60,seconds%60)+"     "+
                    t("metrics").formatted(s.flows(),t(session.isEmpty()?"packets":"messages"),s.packets(),s.bytes(),s.destinations()));
            if(!table.getItems().equals(s.recent())){
                var old=table.getSelectionModel().getSelectedItem();
                table.getItems().setAll(s.recent());
                if(old!=null && s.recent().contains(old))table.getSelectionModel().select(old);
                else table.getSelectionModel().selectFirst();
            }
            String problem=failed || !s.issue().isEmpty() || Set.of("PARTIAL","LIMIT","CANCELLED").contains(s.state())
                    ?t("incomplete")+"   "+(file || method.equals("PASSIVE") || method.equals("ANDROID")?ui.discovery.t(s.issue()):NetworkText.error(ui,s.issue()))+"   ·   ":"";
            activity.setText(events?t("last")+"   "+(s.last()==null?"—":clock(s.last()))+"   ·   "+observed()
                    :t(running && !file?"checkHint":"noSaved"));
            if(events && encrypted(s))activity.setText(activity.getText()+"   ·   "+t("observedTls"));
            saved.setText(problem+t("saved").formatted(s.saved(),s.pending())+
                    (s.dropped()==null?"":"   ·   "+t("loss")+" "+s.dropped()));
        }
    }
}
