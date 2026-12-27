package openthedoor.desktop;

import java.net.*;
import java.nio.file.Path;
import java.util.*;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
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
    private int generation, serial;
    private String listener="", error="";
    String method="", session="", capture="";
    private CaptureJob job;
    private int bound;
    private boolean planning, working, reading, registered, running;
    boolean test;
    private ObservationStatus status;
    private Dashboard current;

    GuideMonitor(GuidedPane guide){this.guide=guide;ui=guide.ui;}
    private String t(String key){return guide.t(key);}
    boolean bookmarkable(){return job==null || job.registered();}
    boolean hasSource(){return !session.isEmpty() || !capture.isEmpty();}
    boolean active(){return working || running;}
    int port(){return running?bound:0;}
    boolean canInspect(){return status!=null && !status.recent().isEmpty();}
    void reset() {
        generation++;
        serial++;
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
        ui.async(()->planner.apply(data,service),result->{
            if(ticket!=generation)return;
            planning=false;choice=result;guide.refresh();
        },()->{if(ticket==generation){planning=false;error="planError";guide.refresh();}});
    }

    private Button start(Runnable task){return primary("guide-start",t("start"),task);}
    private CheckBox record(){
        var raw=new CheckBox(t("record"));
        raw.setId("guide-bytes");
        raw.setWrapText(true);
        raw.setTooltip(new Tooltip(t("recordHelp")));
        return raw;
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
        var box=new VBox(12);
        if(!error.isEmpty())box.getChildren().add(warning(t(error)));
        if(test || guide.demo && choice!=null){
            boolean demo=!test && guide.demo;
            var raw=record();
            box.getChildren().addAll(heading(t(demo?"demoPlan":"testPlan")),reason(demo?"demoReason":"testReason"),
                    fact(t("scope"),"127.0.0.1   ·   TCP   ·   "+t("random")),raw,caption(t("consent")),
                    actions(start(()->local(demo?ListenerConfig.novaDemo():practice(),raw.isSelected(),demo?"DEMO":"TEST")),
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
        box.getChildren().addAll(heading(t("method."+p.method())),reason("reason."+p.reason()),
                fact(t("client"),guide.name()));
        if(target!=null)box.getChildren().add(fact(t("hint"),guide.candidate(target)));
        switch(p.method()){
            case LOCAL -> {
                var config=p.listener();
                if(config.transport().secure()){
                    box.getChildren().addAll(text(t("tls")),primary("guide-certificate",t("configure"),()->{
                        ui.navigate("listener");ui.network.prepareLocal(config);
                    }));
                }else{
                    var raw=record();
                    box.getChildren().addAll(fact(t("scope"),config.host()+":"+config.port()+"   ·   "+config.transport()),
                            raw,caption(t("consent")),
                            actions(start(()->local(config,raw.isSelected(),"LOCAL")),alternate()));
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
                var raw=record();
                box.getChildren().addAll(fact(t("scope"),p.filter()+"   ·   "+t("limits")),
                        NetworkControls.labeled(t("device"),device),
                        text(t(ObservationPlan.address(target).isEmpty()?"portOnly":"shared")),raw,
                        caption(t("consent")),actions(start(()->capture(()->p.start(ui.discovery.service(),device.getValue(),
                                true,raw.isSelected()),"PASSIVE")),alternate()));
            }
            case ANDROID, IMPORT, MANUAL -> {
                if(p.method()==Method.ANDROID) {
                    var count=caption(t(inventory.adb()?"tools":"noTools"));
                    var detect=link("guide-android",t("detect"),()->ui.async(InvestigationPlanner::androidDevices,
                            result->count.setText(result==null?t("notDetected"):t("detected").formatted(result.authorized(),result.emulators()))));
                    box.getChildren().addAll(text(t("androidSteps")),actions(count,detect));
                }else if(p.method()==Method.MANUAL)box.getChildren().add(text(t("manual")));
                var zone=card(caption(t("fileHelp")),primary("guide-import",t("import"),this::choose));
                zone.setId("guide-capture-drop");
                guide.drop(zone,this::file);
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
        capture(()->ui.discovery.service().file(file,false),"IMPORT");
    }
    private void capture(java.util.function.Supplier<CaptureJob> start,String kind){
        if(active() || ui.analyzer.busy()){ui.log(ui.t("finishWork"));return;}
        try{
            var next=start.get();
            reset();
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
            if(first || ended || hadEvents!=canInspect())guide.refresh();
            else if(current!=null && current.table.getScene()!=null)current.update();
        },()->{
            if(ticket!=serial)return;
            reading=false;error="statusError";
            if(source!=null)running=source.progress().active();
            else if(!key.isEmpty())running=network.listeners().stream().anyMatch(v->id.equals(v.session()) && v.state()==State.RUNNING);
            guide.refresh();
        });
    }

    private void stop(){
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
        for(var c:ObservationPlan.from(guide.run.data()).choices()){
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
        var box=new VBox(12,heading(t("diagnostic")),intro(t(failed?"checkFailed":canInspect()?"received":running?"waiting":"nothing")));
        if(!error.isEmpty())box.getChildren().add(warning(t(error)));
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
                    ?t("incomplete")+"   "+(file || method.equals("PASSIVE")?ui.discovery.t(s.issue()):NetworkText.error(ui,s.issue()))+"   ·   ":"";
            activity.setText(events?t("last")+"   "+(s.last()==null?"—":clock(s.last()))+"   ·   "+observed()
                    :t(running && !file?"checkHint":"noSaved"));
            if(events && encrypted(s))activity.setText(activity.getText()+"   ·   "+t("observedTls"));
            saved.setText(problem+t("saved").formatted(s.saved(),s.pending())+
                    (s.dropped()==null?"":"   ·   "+t("loss")+" "+s.dropped()));
        }
    }
}
