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

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletableFuture;

final class ServerTools extends ServerSupport {
    Supplier<Server> current;
    Consumer<Server> edit,open;
    BiConsumer<String,String> focus;
    final Map<String,ServerRuntime> active=new ConcurrentHashMap<>();
    final Set<String> pending=new HashSet<>();
    final Map<String,CompletableFuture<Void>> starting=new HashMap<>();
    void cancelStartup(){starting.values().forEach(signal->signal.complete(null));}
    ServerDebug debug;
    ServerMonitor monitor;
    ServerTools(Workspace ui){super(ui);}
    void bind(Supplier<Server> current,Consumer<Server> edit,Consumer<Server> open,BiConsumer<String,String> focus){
        this.current=current;this.edit=edit;this.open=open;this.focus=focus;
        if(debug!=null)debug.stop();
        debug=null;monitor=null;
    }
    void reset(){
        cancelStartup();
        if(debug!=null)debug.stop();
        debug=null;monitor=null;
        if(!active.isEmpty())ui.async(()->{close();return true;},unused->{});
    }
    void close(){
        RuntimeException failure=null;
        for(var app:active.values()){
            try{app.close();}catch(RuntimeException ex){failure=ex;}
            finally{active.remove(app.server().id());}
        }
        if(failure!=null)throw failure;
    }
    boolean running(String key){return pending.contains(key)||active.containsKey(key);}
    void stop(String key){
        var app=active.get(key);
        if(app==null||!pending.add(key))return;
        ui.async(()->{
            try{app.close();return true;}finally{active.remove(key);}
        },unused->{pending.remove(key);if(monitor!=null)monitor.stopped(key);},()->{
            pending.remove(key);ui.log(t("stopFailure"));
            if(monitor!=null)monitor.status.setText(t("stopFailure"));
        });
    }
    void tick(){
        for(var app:active.values())if(!app.live().running())stop(app.server().id());
        if(monitor!=null&&monitor.visible())monitor.refresh();
    }
    Node simulator(){
        if(debug==null||debug.s!=current.get()){
            if(debug!=null)debug.stop();
            debug=new ServerDebug(this);
        }
        return debug.page;
    }
    Node tests(){return new ServerSuite(this).view();}
    Node live(){monitor=new ServerMonitor(this);return monitor.view();}
    Node files(){return new ServerHistory(this).view();}
}

class ServerSupport extends ServerUi {
    private static final ResourceBundle EN=load(Locale.ROOT),FR=load(Locale.FRENCH);
    private static ResourceBundle load(Locale locale){
        return ResourceBundle.getBundle("openthedoor.desktop.messagesScenario",locale,
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
    }
    ServerSupport(Workspace ui){super(ui);}
    @Override String t(String key){
        var bundle=ui.french()?FR:EN;
        return key!=null&&bundle.containsKey(key)?bundle.getString(key):super.t(key);
    }
    ServerStore db(){return new ServerStore(ui.store(),ui.project());}
    static TextArea area(String value,int lines,boolean editable){
        var area=new TextArea(value);area.setPrefRowCount(lines);
        area.setEditable(editable);area.setWrapText(true);
        area.setMinHeight(44);
        return area;
    }
    static String pairs(Map<String,String> values){
        var lines=new StringJoiner("\n");
        values.forEach((k,v)->lines.add(k+"="+v));
        return lines.toString();
    }
    static Map<String,String> pairs(String value){
        var entries=new LinkedHashMap<String,String>();
        for(var line:value.lines().toList())if(!line.isBlank()){
            int eq=line.indexOf('=');
            if(eq<1||entries.put(line.substring(0,eq).strip(),line.substring(eq+1))!=null)
                throw new IllegalArgumentException("badPair");
        }
        return entries;
    }
    Path file(boolean save,String extension){
        var picker=new FileChooser();
        if(save)picker.setInitialFileName("server-"+System.currentTimeMillis()+"."+extension);
        var chosen=save?picker.showSaveDialog(ui.stage):picker.showOpenDialog(ui.stage);
        return chosen==null?null:chosen.toPath();
    }
    static String result(Result r){
        return r.name()+"   "+r.status()+"  "+r.micros()+" µs  "+r.error()+"\n"+r.expected()+"\n→ "+r.actual();
    }
    class PacketForm {
        final ComboBox<Endpoint> listener;
        final ComboBox<String> event,encoding;
        final TextArea body=area("",2,true),query=area("",2,true),headers=area("",2,true);
        final TextField method=input("method",""),path=input("path",""),time=input("clock",0);
        final CheckBox binary=new CheckBox(t("binaryFrame"));
        final VBox controls;
        PacketForm(Server s){
            listener=options("endpoint",s.listeners(),null,e->e.name()+" · "+e.transport());
            event=choose("eventType","MESSAGE","MESSAGE","UDP","WS","HTTP","START","CONNECT","TIMEOUT","ERROR","DISCONNECT");
            encoding=choose("encoding","TEXT","TEXT","HEX");
            body.setId("sv-input-body");body.setPromptText(t("wireInfo"));
            var more=new TitledPane(t("httpFields"),stack(row(7,named("method",method),named("path",path)),
                    named("queryPairs",query),named("headersPairs",headers)));
            more.setExpanded(false);
            controls=stack(row(7,listener,event),row(7,encoding,binary,named("clock",time)),body,more);
            listener.setOnAction(action->{
                var ep=listener.getValue();
                if(ep!=null)event.setValue(ScenarioKit.event(ep));
            });
            listener.getSelectionModel().selectFirst();
        }
        void load(Input in){
            listener.setValue(listener.getItems().stream().filter(e->e.id().equals(in.listener())).findFirst().orElse(null));
            event.setValue(in.event());encoding.setValue("HEX");binary.setSelected(in.binary());
            body.setText(HexFormat.ofDelimiter(" ").formatHex(in.body()));
            method.setText(in.method());path.setText(in.path());time.setText(String.valueOf(in.now()));
            query.setText(pairs(in.query()));headers.setText(pairs(in.headers()));
        }
        Input packetValue(){
            var ep=require(listener.getValue());
            String kind=event.getValue();
            boolean data=Set.of("MESSAGE","UDP","WS","HTTP").contains(kind);
            byte[] bytes=!data?new byte[0]:encoding.getValue().equals("HEX")
                ?HexFormat.of().parseHex(body.getText().replaceAll("\\s","")):ScenarioKit.packet(ep,body.getText());
            return new Input(ep.id(),kind,bytes,text(method),text(path),pairs(query.getText()),pairs(headers.getText()),
                    binary.isSelected(),Long.parseLong(text(time)));
        }
    }
}
