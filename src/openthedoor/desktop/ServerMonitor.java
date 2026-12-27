package openthedoor.desktop;

import java.util.*;
import java.util.function.*;
import java.nio.file.*;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import openthedoor.scenario.*;
import openthedoor.storage.ServerStore;
import static openthedoor.scenario.Scenario.*;
import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.NetworkControls.*;

import openthedoor.network.*;

final class ServerMonitor extends ServerSupport {
    final ServerTools owner;
    final Server s;
    final Label status=label("","muted"),metrics=label("","muted");
    private final ComboBox<ServerRuntime> instances=combo("instances",x->x.server().name()+" · v"+x.server().version());
    private final ComboBox<String> slots=combo("slots",Function.identity());
    private final CheckBox raw=new CheckBox(t("logBytes")),persist=new CheckBox(t("storeValues"));
    private final TextField cert=input("certificate","");
    private final PasswordField password=new PasswordField();
    private final TableView<LiveServer.View> clients=grid("peers","empty");
    private final TableView<LiveServer.Event> events=grid("liveTrace","empty");
    private final Button start=btn("start",this::start,"primary");
    private final Button stop=btn("stop",this::stopSelected,"danger");
    private final Label values=label("","muted");
    ServerMonitor(ServerTools owner){super(owner.ui);this.owner=owner;s=owner.current.get();}
    private void stopSelected(){
        var waiting=owner.starting.get(s.id());
        if(waiting!=null)waiting.complete(null);
        else if(selected()!=null)owner.stop(selected().server().id());
    }
    private ServerRuntime selected(){return instances.getValue();}
    boolean visible(){return status.getScene()!=null;}
    Node view(){
        status.setId("sv-live-status");metrics.setWrapText(true);
        var security=actions(cert,btn("pickCert",()->{var file=file(false,"");if(file!=null)cert.setText(file.toString());}),password);
        boolean tls=s.listeners().stream().anyMatch(x->Set.of("WSS","HTTPS").contains(x.transport()));
        security.setVisible(tls);security.setManaged(tls);password.setPromptText(t("passphrase"));
        column(clients,t("endpoint"),95,LiveServer.View::listener);
        column(clients,"#",64,LiveServer.View::connection);
        column(clients,t("sessionState"),105,LiveServer.View::state);
        column(clients,"↓",65,LiveServer.View::received);
        column(clients,"↑",65,LiveServer.View::sent);
        column(clients,t("outcome"),80,LiveServer.View::status);
        column(events,t("clock"),145,x->ExplorerControls.date(x.at()));
        column(events,"#",65,LiveServer.Event::connection);
        column(events,t("eventType"),98,x->x.event().equals("TRANSPORT")?t("transport"):t("kind."+x.event()));
        column(events,t("flow"),90,LiveServer.Event::flow);
        column(events,t("message"),95,LiveServer.Event::message);
        column(events,t("sessionState"),95,LiveServer.Event::state);
        column(events,t("outcome"),95,LiveServer.Event::status);
        column(events,t("details"),105,LiveServer.Event::error);
        column(events,"µs",65,x->x.nanos()/1000);
        instances.setOnAction(e->{slots.getItems().clear();clients.getItems().clear();draw();});
        clients.setOnMouseClicked(e->history());
        slots.setOnAction(e->history());
        var split=new SplitPane(clients,events);VBox.setVgrow(split,Priority.ALWAYS);
        refresh();
        return stack(note(t("liveNote")),security,actions(start,raw,persist),
            row(7,instances,slots,stop),status,metrics,split,values,
            actions(btn("allPeers",()->{clients.getSelectionModel().clearSelection();history();}),
                btn("tryClient",()->{if(slot()!=null)ui.network.test(slot());}),
                btn("seePacket",()->{
                    var view=listener();
                    if(view!=null)ui.inspector.listener(view.session(),pick(clients)==null?0:pick(clients).connection(),0);
                }),btn("monitor",()->ui.navigate("listener")),btn("lab",()->ui.navigate("lab")),
                btn("simulator",()->ui.servers.selectTab("simulator")),btn("sessions",()->ui.navigate("sessions")),
                btn("investigate",()->ui.navigate("investigation"))));
    }
    private void start(){
        if(owner.running(s.id())||!confirm(ui,t("start"),t("startConfirm")+"\n"+s.name()+"  ·  v"+s.version()+"\n"+
                s.listeners().stream().map(e->e.transport()+"   127.0.0.1  /  "+e.port()).toList(),false))return;
        if(!owner.pending.add(s.id()))return;
        var cancel=new java.util.concurrent.CompletableFuture<Void>();
        owner.starting.put(s.id(),cancel);
        start.setDisable(true);stop.setDisable(false);
        var network=ui.network.service();var db=db();var path=text(cert);
        char[] secret=password.getText().toCharArray();password.clear();
        boolean save=persist.isSelected(),record=raw.isSelected();
        status.setText(t("working"));
        ui.async(()->{
            var app=new ServerRuntime(db,s,network,record,save,path,secret,cancel);
            owner.active.put(s.id(),app);
            return app;
        },app->{
            owner.starting.remove(s.id());owner.pending.remove(s.id());
            if(cancel.isDone()){owner.stop(s.id());return;}
            refresh();instances.setValue(app);draw();
        },()->{
            owner.starting.remove(s.id());owner.pending.remove(s.id());refresh();
            if(cancel.isDone())status.setText("STOPPED");
            else{status.setText(t("startError"));ui.log(t("startError"));}
        });
    }
    void stopped(String key){status.setText("STOPPED");refresh();}
    void refresh(){
        var previous=selected();
        var list=owner.active.values().stream().sorted(Comparator.comparing(x->x.server().name())).toList();
        if(!instances.getItems().equals(list)){
            instances.getItems().setAll(list);
            instances.setValue(previous!=null&&list.contains(previous)?previous:owner.active.getOrDefault(s.id(),list.isEmpty()?null:list.getFirst()));
        }
        start.setDisable(owner.running(s.id()));draw();
    }
    private String slot(){
        if(selected()==null||slots.getValue()==null)return null;
        return selected().live().listeners().get(slots.getValue());
    }
    private ListenerView listener(){
        try{String key=slot();return key==null?null:ui.network.service().listener(key);}
        catch(IllegalArgumentException ex){return null;}
    }
    private void draw(){
        var app=selected();stop.setDisable(!owner.starting.containsKey(s.id())&&(app==null||owner.pending.contains(app.server().id())));
        if(app==null){metrics.setText("");events.getItems().clear();clients.getItems().clear();values.setText("");return;}
        var live=app.live();
        if(slots.getItems().isEmpty()){
            slots.getItems().setAll(live.listeners().keySet());slots.getSelectionModel().selectFirst();
        }
        var v=listener();
        if(v==null)return;
        var st=live.stats();var store=v.stats();
        status.setText(v.state()+"  127.0.0.1  /  "+v.port()+"  ·  "+app.server().endpoint(slots.getValue()).transport()
                +"  ·  "+v.session());
        metrics.setText("↓ "+st.received()+"   ↑ "+st.sent()+"   "+t("unknownCount")+" "+st.unknown()+"   "+
            t("errorsCount")+" "+st.errors()+"   "+t("rejected")+" "+st.rejected()+"   "+t("unfinished")+" "+st.incomplete()+
            "    "+(st.nanos()/1000)+" µs   "+(store==null?"":t("recorded")+" "+store.recorded()+"   "+
            t("pending")+" "+store.pending()+"  "+(store.saturated()?t("pressure"):"")+" "+Objects.toString(store.error(),"")));
        var old=pick(clients);
        var list=live.sessions().stream().filter(x->x.listener().equals(slots.getValue())).toList();
        if(!list.equals(clients.getItems())){
            clients.getItems().setAll(list);
            if(old!=null)list.stream().filter(x->x.connection()==old.connection()).findFirst().ifPresent(clients.getSelectionModel()::select);
        }
        history();
    }
    private void history(){
        var app=selected();if(app==null)return;
        var peer=pick(clients);
        values.setText(peer==null?"":clip(peer.values().toString(),320));
        var list=app.live().history().stream().filter(x->x.listener().equals(slots.getValue())&&
                (peer==null||peer.connection()==x.connection())).toList().reversed();
        if(!events.getItems().equals(list))events.getItems().setAll(list);
    }
}
