package openthedoor.desktop;

import java.util.*;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import openthedoor.network.*;
import openthedoor.storage.Inquiries;
import openthedoor.storage.ProjectStore.Endpoint;
import openthedoor.storage.Sessions;
import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.NetworkControls.*;
import static openthedoor.desktop.ExplorerControls.date;

/** A single project-scoped service. View changes never restart or stop a listener. */
final class NetworkPane {
    private static final List<String> TABS=List.of("netServices","netPeers","netConsole","netPackets","netClient","netClassic");
    private final Workspace ui;
    private NetworkService service;
    private ClientPane client;
    private PacketPane packets;
    private boolean ready,loading,changing;
    private String selected,session,peerListener;
    private long connection;
    private int tab;
    private TabPane sections;
    private Runnable pulse;
    private Label home,counts,volume,storage;
    private boolean warned;

    NetworkPane(Workspace ui){this.ui=ui;}
    private String t(String key){return ui.t(key);}
    NetworkService service(){return service;}

    boolean active(){return changing || service!=null && service.active();}

    void activate(){
        if(active())throw new IllegalStateException("Listeners running");
        var prior=service;
        var oldClient=client;
        var oldPackets=packets;
        var next=new NetworkService(ui.store(),ui.project());
        service=next;
        client=new ClientPane(ui,next);
        packets=new PacketPane(ui,next);
        ready=false;
        loading=true;
        tab=0;
        connection=0;
        selected=session=peerListener=null;
        pulse=null;
        warned=false;
        ui.async(()->{
            shutdown(prior,oldClient,oldPackets);
            next.load();
            return next;
        },loaded->{
            if(service!=loaded)return;
            loading=false;
            ready=true;
            if(ui.networkVisible())ui.render();
            refresh();
        },()->{
            loading=false;
            if(ui.networkVisible())ui.render();
        });
    }

    private static void shutdown(NetworkService service,ClientPane client,PacketPane packets) {
        if(service==null)return;
        try { client.close(); }
        finally { try { packets.close(); } finally { service.close(); } }
    }
    void close(){shutdown(service,client,packets);}

    SaveProgress.Counts counts(Set<String> ids) {
        if (service == null) return SaveProgress.Counts.EMPTY;
        var total = SaveProgress.Counts.EMPTY;
        for (var view : service.listeners()) {
            if (ids != null && !ids.contains(view.config().id())) continue;
            total = total.plus(SaveProgress.Counts.of(view.stats()));
            if (view.state() == State.FAILED && !view.session().isEmpty())
                total = total.plus(new SaveProgress.Counts(0,0,true));
        }
        return total;
    }

    private void navigate(int page) {
        tab=page;
        ui.navigate("listener");
    }
    void listeners(){navigate(0);}
    void test(String id){selected=id;navigate(4);}
    void inspect(String id,long peer){session=id;connection=peer;navigate(3);}

    private void openPeers(String id){peerListener=id;navigate(1);}

    Node dashboard(){
        home=note("");
        var demo=action(ui,"netDemo","networkDemo",this::demo,"primary");
        demo.setTooltip(new Tooltip(t("netDemoHint")));
        var open=action(ui,"netManage","networkHome",this::listeners);
        return new VBox(8,home,actions(demo,open));
    }

    private void demo(){
        if(!ready || changing){ ui.log(t("workingLocal"));return; }
        if(!confirm(ui,t("netDemo"),t("netDemoHint"),false))return;
        work(service::demo,id->{
            selected=id;
            var listener=service.listener(id);
            if(listener==null || listener.state()!=State.RUNNING){listeners();return;}
            ui.log(t("netDemoOk"));
            inspect(listener.session(),0);
        });
    }

    Node view(){
        if(!ready)return loading ? note(t("workingLocal")):
                new VBox(10,note(t("netLoadError")),action(ui,"explorerRefresh","netRetry",this::activate));
        sections=new TabPane();
        sections.getStyleClass().add("research");
        sections.setId("networkTabs");
        sections.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        for(String name:TABS)sections.getTabs().add(new Tab(t(name)));
        sections.getSelectionModel().select(tab);
        sections.getSelectionModel().selectedIndexProperty().addListener((o,before,now)->{
            if(now.intValue()<0)return;
            if(before.intValue()>=0)sections.getTabs().get(before.intValue()).setContent(null);
            tab=now.intValue();
            if(tab==3){session=null;connection=0;}
            if(tab==1)peerListener=null;
            rebuildTab();
        });
        VBox.setVgrow(sections,Priority.ALWAYS);
        counts=note("");
        counts.setId("netCounts");
        volume=note("");
        volume.setId("netVolume");
        storage=note("");
        storage.setId("netStorage");
        var summary=new VBox(4,counts,volume,storage);
        summary.getStyleClass().add("metrics");
        var screen=new VBox(8,summary,sections);
        screen.setId("netScreen");
        rebuildTab();
        return screen;
    }

    private void rebuildTab(){
        pulse=null;
        Node content=switch(tab){
            case 1 -> {
                var peers=new MonitorTables(ui,service);
                var view=peers.connections(peerListener);
                pulse=peers::refresh;
                yield view;
            }
            case 2 -> {
                var table=new MonitorTables(ui,service);
                var view=table.console();
                pulse=table::refresh;
                yield view;
            }
            case 3 -> packets.view(session,connection);
            case 4 -> client.view(selected);
            case 5 -> new VBox(7,note(t("netModernOnly")),ui.listener.view());
            default -> new Listeners().view();
        };
        sections.getTabs().get(tab).setContent(content);
        sections.setMinHeight(switch(tab){case 3, 5 -> 520;case 0 -> 450;default -> 425;});
        refresh();
    }

    private String listenerName(ListenerView v){return v.config().name();}
    void refresh(){
        if(!ready)return;
        var views=service.listeners();
        int running=0,connections=0,peers=0;
        long in=0,out=0,received=0,sent=0,written=0,pending=0,missing=0,rejected=0;
        double rateIn=0,rateOut=0;
        boolean problem=false,busy=false;
        for(var v:views){
            var stats=v.stats();
            if(v.state()==State.RUNNING){
                running++;
                if(v.config().transport()==Transport.UDP)peers+=stats.activeConnections();
                else connections+=stats.activeConnections();
                rateIn+=v.rateIn();
                rateOut+=v.rateOut();
            }
            in+=v.bytesIn();out+=v.bytesOut();received+=v.received();sent+=v.sent();
            written+=stats.recorded();pending+=stats.pending();missing+=stats.incomplete();rejected+=stats.rejected();
            problem|=stats.storageFailure() || v.error().equals("STORAGE");
            busy|=stats.saturated();
        }
        String base=t("netRunning")+"  "+running+"/"+views.size()+"    ·    "+t("captureConnections")+"  "
                +connections+"    ·    "+t("netCorrespondents")+"  "+peers;
        String bytes="↓ "+received+"  /  "+in+" "+t("netUnit")+"  ("+Math.round(rateIn)+" "+t("netUnit")+"/s)"
                +"       ↑ "+sent+"  /  "+out+" "+t("netUnit")+"  ("+Math.round(rateOut)+" "+t("netUnit")+"/s)";
        boolean loss=problem||busy||missing+rejected>0;
        if(!warned && loss)ui.log(t("captureWarning"));
        warned=loss;
        if(home!=null)home.setText(base+"\n"+bytes);
        if(running>0 || loss)ui.status(running>0,loss?t("captureWarning"):t("netState.RUNNING")+" "+running);
        if(!ui.networkVisible() || sections==null)return;
        counts.setText(base);
        volume.setText(t("events")+"    "+bytes);
        storage.setText(t(problem?"captureError":busy?"captureWarning":"sessionWritten")+"  "+written
                +"    ·    "+t("capturePending")+"  "+pending+"    ·    "+t("captureMissing")+"  "+missing
                +"    ·    "+t("captureRejected")+"  "+rejected);
        storage.getStyleClass().removeAll("warning","success");
        if(loss)storage.getStyleClass().add("warning");
        if(pulse!=null)pulse.run();
    }

    private <T> void work(Callable<T> action,Consumer<T> onDone){
        if(changing || !ready)return;
        changing=true;
        refresh();
        ui.async(action,result->{
            changing=false;
            onDone.accept(result);
            refresh();
        },()->{
            changing=false;
            ui.log(t("netFailure"));
            refresh();
        });
    }

    void stopSession(String id){
        if(service!=null)stopListeners(service.listeners().stream().filter(v->id.equals(v.session())).toList());
    }

    private void stopListeners(List<ListenerView> list){
        if (changing || !ready) return;
        var ids = new LinkedHashSet<String>();
        for (var v : list) if (v.state() == State.RUNNING) ids.add(v.config().id());
        if (ids.isEmpty()) return;
        changing = true;
        ui.saving.watch(this, () -> counts(ids));
        refresh();
        ui.async(() -> {
            ids.forEach(service::stop);
            return counts(ids);
        }, result -> {
            changing = false;
            ui.saving.done(this, result.failed());
            if (!result.failed()) ui.log(t("netStopped")+" "+ids.size());
            refresh();
        }, () -> {
            changing = false;
            ui.saving.done(this, true);
            refresh();
        });
    }

    void prepareLocal(ListenerConfig config){
        if(ready && !changing)edit(config,false);
        else ui.log(t("workingLocal"));
    }

    void prepare(Endpoint endpoint){
        if(!ready || changing){ui.log(t("workingLocal"));return;}
        Transport type;
        try { type=Transport.valueOf(endpoint.transport()); }
        catch(IllegalArgumentException ex){type=Transport.TCP;}
        ui.log(t("netLocalOnly"));
        edit(ListenerConfig.local(type,0),false);
    }

    private void edit(ListenerConfig config,boolean existing){
        new ListenerEditor(ui,config).open(existing,next->work(()->{
            service.save(next);
            return next.id();
        },id->{selected=id;ui.log(t("captureSaved"));listeners();}));
    }

    private String state(ListenerView row){return t("netState."+row.state().name());}

    private final class Listeners {
        private final TableView<ListenerView> table=table(ui,"netListeners","netEmpty");
        private final Label status=note("");
        private final CheckBox record=new CheckBox(t("captureRaw"));
        private final Button start=action(ui,"netStart","netStart",()->start(false),"primary");
        private final Button stop=action(ui,"netStop","netStop",this::stop,"danger");
        private final Button restart=action(ui,"netRestart","netRestart",()->start(true));
        private final Button duplicate=action(ui,"netDuplicate","netDuplicate",this::duplicate);
        private final Button edit=action(ui,"netEdit","netEdit",()->edit(current().config(),true));
        private final Button remove=action(ui,"netRemove","netDelete",this::remove,"danger");
        private final Button test=action(ui,"netClient","netTest",()->test(selected));
        private final Button diagnose=action(ui,"doctor","netDoctor",()->diagnose(current()));
        private final Button history=action(ui,"netHistory","netHistory",()->history(current()));
        private final Button peers=action(ui,"netPeers","netShowPeers",()->openPeers(selected));
        private final Button add=action(ui,"netNew","netNew",()->edit(ListenerConfig.local(Transport.TCP,0),false),"primary");
        private final Button all=action(ui,"netStartAll","netStartAll",this::startAll);
        private final Button stopAll=action(ui,"netStopAll","netStopAll",()->stop(service.listeners()));
        private boolean updating;

        private ListenerView current(){return table.getSelectionModel().getSelectedItem();}

        private List<ListenerView> selection(){
            return List.copyOf(table.getSelectionModel().getSelectedItems());
        }

        Node view(){
            table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
            column(table,t("netName"),145,NetworkPane.this::listenerName);
            column(table,t("transport"),98,v->v.config().transport());
            column(table,t("netBind"),128,v->v.config().host());
            column(table,t("netPort"),68,v->v.port()>0?v.port():v.config().port());
            column(table,t("sessionState"),112,NetworkPane.this::state);
            column(table,t("netPeerCount"),108,v->v.stats().activeConnections());
            column(table,"↓   /   ↑",106,v->v.received()+" / "+v.sent());
            table.getSelectionModel().selectedItemProperty().addListener((o,old,value)->{
                if(!updating){
                    if(value!=null)selected=value.config().id();
                    updateButtons();
                }
            });
            record.setId("netRecord");
            record.setTooltip(new Tooltip(t("captureRawWarning")));
            record.setOnAction(e->updateButtons());
            status.setId("netSelection");
            var cert=action(ui,"netCertificates","netCertificates",()->new CertificatePane(ui).open(
                    current()==null?"":current().config().certificate(),null));
            var bar=actions(add,duplicate,edit,remove,cert,history);
            var run=actions(start,stop,restart,all,stopAll,record);
            var inspect=actions(test,peers,diagnose);
            var result=new VBox(8,bar,table,run,inspect,status);
            result.setMinHeight(Region.USE_COMPUTED_SIZE);
            table.setPrefHeight(162);
            pulse=this::refreshRows;
            return result;
        }

        private void refreshRows(){
            var rows=service.listeners();
            // The row snapshot changes at most once per UI pulse. Keep multi-selection across changes.
            if(!new HashSet<>(rows).equals(new HashSet<>(table.getItems()))){
                var keep=new LinkedHashSet<String>();
                for(var row:selection())keep.add(row.config().id());
                if(keep.isEmpty() && selected!=null)keep.add(selected);
                updating=true;
                try {
                    table.getItems().setAll(rows);
                    table.sort();
                    table.getSelectionModel().clearSelection();
                    for(var row:table.getItems())if(keep.contains(row.config().id()))table.getSelectionModel().select(row);
                    if(current()==null)table.getSelectionModel().selectFirst();
                    selected=current()==null?null:current().config().id();
                } finally {updating=false;}
            }
            updateButtons();
        }

        private void updateButtons(){
            var list=selection();
            boolean single=current()!=null && list.size()==1;
            boolean editable=single && canStart(current());
            boolean running=single && current().state()==State.RUNNING;
            add.setDisable(changing);
            duplicate.setDisable(changing || !single);
            edit.setDisable(changing || !editable);
            remove.setDisable(changing || !editable);
            all.setDisable(changing || table.getItems().stream().noneMatch(this::canStart));
            stopAll.setDisable(changing || !service.active());
            start.setDisable(changing || list.stream().noneMatch(this::canStart));
            stop.setDisable(changing || list.stream().noneMatch(v->v.state()==State.RUNNING));
            restart.setDisable(changing || list.isEmpty() || list.stream().anyMatch(v->v.state()!=State.RUNNING));
            record.setDisable(changing);
            test.setDisable(changing || !running);
            diagnose.setDisable(changing || !single);
            history.setDisable(changing || !single);
            peers.setDisable(changing || !single);
            String summary=t(list.size()>1?"netSeveral":"netHelp");
            boolean problem=false;
            if(single) {
                var v=current();
                String extra=v.config().description().replaceAll("\\s+"," ");
                if(extra.length()>100)extra=extra.substring(0,100)+"…";
                summary=listenerName(v)+"    ·    "+state(v)+"   ·   "+t(v.recording()?"captureRaw":"netMetadata");
                if(!extra.isBlank())summary+="    ·    "+extra;
                if(v.error()!=null && !v.error().isBlank()){
                    summary=NetworkText.error(ui,v.error());
                    problem=true;
                }
            }
            if(record.isSelected())summary=t("captureRawWarning")+"\n"+summary;
            status.setText(summary);
            status.getStyleClass().remove("warning");
            if(problem || record.isSelected())status.getStyleClass().add("warning");
        }

        private boolean canStart(ListenerView v){
            return v.state()==State.STOPPED || v.state()==State.FAILED;
        }
        private void startAll(){run(table.getItems().stream().filter(this::canStart).toList(),false);}
        private void start(boolean restart){run(selection().stream().filter(v->restart||canStart(v)).toList(),restart);}

        private void run(List<ListenerView> candidates,boolean restart){
            if(candidates.isEmpty()||changing)return;
            boolean raw=record.isSelected();
            if(raw && !confirm(ui,t("captureRaw"),t("captureRawWarning"),false))return;
            Map<String,char[]> keys=new LinkedHashMap<>();
            boolean scheduled=false;
            try {
                for(var view:candidates){
                    var c=view.config();
                    if(!Set.of("127.0.0.1","::1").contains(c.host())
                            && !confirm(ui,c.name()+" · "+c.host(),t("netExposure"),true))return;
                    char[] secret=c.transport().secure()?new CertificatePane(ui).unlock(c.name()):new char[0];
                    if(secret==null)return;
                    keys.put(c.id(),secret);
                }
                record.setSelected(false);
                scheduled=true;
                work(()->{
                    var failures=new ArrayList<String>();
                    try {
                        for(var entry:keys.entrySet()) {
                            var id=entry.getKey();
                            try {
                                if(restart)service.stop(id);
                                service.start(id,raw,entry.getValue());
                                if(service.listener(id).state()!=State.RUNNING)failures.add(id);
                            } catch(RuntimeException failure){failures.add(id);}
                        }
                        return failures;
                    } finally { keys.values().forEach(k->Arrays.fill(k,'\0')); }
                },failures->{
                    if(failures.isEmpty())ui.log(t("netReady")+" "+candidates.size());
                    for(String id:failures){
                        var failed=service.listener(id);
                        ui.log(failed.config().name()+"   ·   "+NetworkText.error(ui,failed.error()));
                    }
                });
            } finally {if(!scheduled)keys.values().forEach(k->Arrays.fill(k,'\0'));}
        }

        private void stop(){
            stop(selection());
        }

        private void stop(List<ListenerView> list){stopListeners(list);}

        private void duplicate(){
            String id=selected;
            work(()->service.duplicate(id),copy->{selected=copy.id();listeners();});
        }

        private void remove(){
            var item=current().config();
            if(!confirm(ui,t("netRemove"),item.name()+"\n\n"+t("netDeleteHint"),true))return;
            work(()->{service.delete(item.id());return true;},deleted->{selected=null;listeners();});
        }
    }

    private void history(ListenerView view){
        var config=view.config();
        ui.async(()->service.history(config.id()),sessions->{
            var list=NetworkControls.<Sessions.Summary>table(ui,"netHistoryTable","sessionEmpty");
            column(list,t("sessionDate"),170,s->date(s.started()));
            column(list,t("sessionState"),115,s->ui.translated("sessionState.",s.status()));
            column(list,t("sessionWritten"),110,Sessions.Summary::recorded);
            column(list,t("captureMissing"),110,Sessions.Summary::incomplete);
            column(list,t("captureRejected"),110,Sessions.Summary::rejected);
            list.getItems().setAll(sessions);
            var dialog=dialog(ui,t("netHistory")+" · "+config.name(),"netHistoryDialog",list,640);
            var open=new ButtonType(t("netPackets"),ButtonBar.ButtonData.OK_DONE);
            var pane=dialog.getDialogPane();
            pane.getButtonTypes().setAll(open,new ButtonType(t("netClose"),ButtonBar.ButtonData.CANCEL_CLOSE));
            pane.lookupButton(open).disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
            if(dialog.showAndWait().orElse(null)==open)inspect(list.getSelectionModel().getSelectedItem().id(),0);
        });
    }

    private void diagnose(ListenerView view) {
        var config=view.config();
        char[] password=config.transport().secure()?new CertificatePane(ui).unlock(config.name()):new char[0];
        if(password==null)return;
        work(()->{
            try {return service.diagnose(config.id(),password);}
            finally {Arrays.fill(password,'\0');}
        },checks->{
            var content=new VBox(10,note(t("netPointInTime")));
            for(var check:checks){
                String code=check.status();
                var mark=label(ui.translated("netResult.",code),"PASS".equals(code)?"success":
                        "NOT_TESTED".equals(code)?"muted":"warning");
                var title=ui.translated("netCheck.",check.key());
                content.getChildren().add(new VBox(4,row(10,mark,label(title,"section")),note(NetworkText.check(ui,check))));
            }
            content.getChildren().add(note(t("netEmulator")));
            var dialog=dialog(ui,t("doctor")+" · "+config.name(),"netChecksDialog",content,575);
            dialog.getDialogPane().getButtonTypes().add(new ButtonType(t("netClose"),ButtonBar.ButtonData.CANCEL_CLOSE));
            dialog.showAndWait();
        });
    }

    void link(String session,long seq){
        if(!ready || session==null || session.isBlank() || seq<=0){ui.log(t("netNoEvent"));return;}
        var book=new Inquiries(ui.store(),ui.project());
        ui.async(book::list,inquiries->{
            var choices=new ComboBox<Inquiries.Inquiry>();
            choices.setConverter(display(Inquiries.Inquiry::title));
            choices.setId("netHypothesis");
            choices.setMaxWidth(Double.MAX_VALUE);
            choices.getItems().setAll(inquiries);
            choices.getSelectionModel().selectFirst();
            var dialog=dialog(ui,t("netLink"),"netLinkDialog",new VBox(10,
                    label(t("events")+" #"+seq,"section"),note(t("netLinkHint")),choices,
                    note(inquiries.isEmpty()?t("netNeedInquiry"):t("netNoStatus"))),465);
            var apply=new ButtonType(t("netLink"),ButtonBar.ButtonData.OK_DONE);
            var pane=dialog.getDialogPane();
            pane.getButtonTypes().setAll(apply,new ButtonType(t("cancel"),ButtonBar.ButtonData.CANCEL_CLOSE));
            pane.lookupButton(apply).setId("netLinkConfirm");
            pane.lookupButton(apply).disableProperty().bind(choices.valueProperty().isNull());
            if(dialog.showAndWait().orElse(null)!=apply)return;
            long inquiry=choices.getValue().id();
            ui.async(()->{service.link(inquiry,session,seq);return true;},ok->ui.log(t("netLinked")),()->ui.log(t("netNoEvent")));
        });
    }
}
