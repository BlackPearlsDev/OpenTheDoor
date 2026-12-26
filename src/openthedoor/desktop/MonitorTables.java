package openthedoor.desktop;

import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import openthedoor.network.*;
import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.NetworkControls.*;
import static openthedoor.desktop.ExplorerControls.date;

/** Virtualized tables read snapshots at the desktop clock rate. A pause only freezes display. */
final class MonitorTables {
    private final Workspace ui;
    private final NetworkService service;
    private final Map<String,String> names=new LinkedHashMap<>();
    private Runnable pulse=()->{};
    private boolean updating;

    MonitorTables(Workspace ui,NetworkService service){
        this.ui=ui;
        this.service=service;
        service.listeners().forEach(l->names.put(l.config().id(),l.config().name()));
    }
    private String t(String key){return ui.t(key);}
    private String name(String id){return names.getOrDefault(id,"—");}
    void refresh(){pulse.run();}

    private ComboBox<String> filter(String id,String... keys){
        var box=new ComboBox<String>();
        box.setId(id);
        box.setAccessibleText(t("netFilter"));
        box.getItems().add(t("netAll"));
        for(var key:keys)box.getItems().add(t(key));
        box.getSelectionModel().selectFirst();
        return box;
    }

    private ComboBox<String> services(String selected){
        var view = new ComboBox<String>();
        view.setId("netListenerFilter");
        view.setAccessibleText(t("netServices"));
        view.getItems().add("");
        view.getItems().addAll(names.keySet());
        view.setConverter(display(id->id.isEmpty()?t("netAllServices"):name(id)));
        view.setMaxWidth(215);
        view.setValue(names.containsKey(selected)?selected:"");
        return view;
    }

    private void update(TableView<?> table){
        if(!table.getSortOrder().isEmpty())table.sort();
        updating=false;
    }

    Node connections(String selected) {
        var table=NetworkControls.<Peer>table(ui,"netPeerTable","netPeerEmpty");
        var search=field("netPeerSearch","",t("netFindPeer"));
        var services=services(selected);
        var filter=filter("netPeerFilter","netConnected","netClosed","netCorrespondents");
        var details=note("");
        details.setId("netPeerDetail");
        column(table,"#",54,Peer::id);
        column(table,t("netName"),140,p->name(p.listener()));
        column(table,t("transport"),98,Peer::transport);
        column(table,t("netRemote"),176,Peer::remote);
        column(table,t("sessionState"),124,this::state);
        column(table,t("netLastSeen"),160,p->date(p.last()));
        column(table,"↓ "+t("bytes"),98,Peer::bytesIn);
        column(table,"↑ "+t("bytes"),98,Peer::bytesOut);
        var selection=table.getSelectionModel();
        var inspect=action(ui,"netPackets","netPeerPackets",()->{
            var p=selection.getSelectedItem();
            ui.network.inspect(p.session(),p.id());
        },"primary");
        var history=action(ui,"netOpenSession","netPeerSession",()->ui.network.inspect(selection.getSelectedItem().session(),0));
        var drop=action(ui,"netDisconnect","netDisconnect",()->{
            var p=selection.getSelectedItem();
            if(p==null || !p.active() || p.transport()==Transport.UDP)return;
            var listener=service.listener(p.listener());
            if(listener==null || !Objects.equals(listener.session(),p.session()))return;
            ui.async(()->{
                if(Objects.equals(service.listener(p.listener()).session(),p.session()))
                    service.disconnect(p.listener(),p.id());
                return true;
            },ignored->refresh());
        },"danger");
        Runnable detail=()->{
            var p=selection.getSelectedItem();
            inspect.setDisable(p==null);
            history.setDisable(p==null);
            drop.setDisable(p==null || !p.active() || p.transport()==Transport.UDP);
            details.setText(p==null?t("netPeersHint"):info(p));
        };
        selection.selectedItemProperty().addListener((o,old,value)->{if(!updating)detail.run();});
        pulse=()->{
            String q=search.getText().strip().toLowerCase(Locale.ROOT);
            int kind=filter.getSelectionModel().getSelectedIndex();
            String listener=services.getValue();
            var items=service.peers().stream()
                    .filter(p->listener.isEmpty() || listener.equals(p.listener()))
                    .filter(p->switch(kind){
                        case 1->p.active() && p.transport()!=Transport.UDP;
                        case 2->!p.active();
                        case 3->p.transport()==Transport.UDP;
                        default->true;
                    })
                    .filter(p->q.isBlank() || (p.remote()+" "+p.local()+" "+p.id()+" "+p.transport()+" "+p.session()+" "+name(p.listener()))
                            .toLowerCase(Locale.ROOT).contains(q)).toList();
            var prior=selection.getSelectedItem();
            if(!items.equals(table.getItems())){
                updating=true;
                table.getItems().setAll(items);
                update(table);
                selection.clearSelection();
                if(prior!=null)for(var p:table.getItems())if(p.session().equals(prior.session()) && p.id()==prior.id()){
                    selection.select(p);
                    break;
                }
            }
            detail.run();
        };
        search.textProperty().addListener((o,a,b)->refresh());
        services.setOnAction(e->refresh());
        filter.setOnAction(e->refresh());
        return new VBox(8,row(8,search,services,filter),table,actions(inspect,history,drop),details);
    }

    private String state(Peer p) {
        return t(p.transport()==Transport.UDP?p.active()?"netRecent":"netExpired":p.active()?"netConnected":"netClosed");
    }

    private String info(Peer p) {
        long elapsed=Math.max(0,(p.active()?System.currentTimeMillis():p.closed())-p.opened())/1000;
        var text=new StringBuilder(t("netLocal")).append("   ").append(p.local())
                .append("    ·    ").append(t("netRemote")).append("   ").append(p.remote())
                .append("\n").append(date(p.opened())).append("    ·    ").append(elapsed).append(" s")
                .append("    ·    ↓ ").append(p.received()).append(" / ").append(p.bytesIn()+" "+t("netUnit"))
                .append("    ·    ↑ ").append(p.sent()).append(" / ").append(p.bytesOut()+" "+t("netUnit"))
                .append("\n").append(t("sessionName")).append("   ").append(p.session());
        if(!p.tls().isBlank())text.append("\n").append(p.tls()).append(" · ").append(p.cipher());
        if(!p.error().isBlank())text.append("\n").append(NetworkText.error(ui,p.error()));
        if(p.transport()==Transport.UDP)text.append("\n").append(t("netUdpHint"));
        return text.toString();
    }

    Node console(){
        var table=NetworkControls.<NetworkEvent>table(ui,"netConsoleTable","netConsoleEmpty");
        var search=field("netConsoleSearch","",t("netFindLog"));
        var services=services(null);
        var filters=filter("netConsoleFilter","netLifecycle","netTraffic","netIssues");
        var pause=new ToggleButton(t("netPause"));
        pause.setId("netPause");
        var view=table.getSelectionModel();
        column(table,t("sessionDate"),166,e->date(e.at()));
        column(table,t("netName"),145,e->name(e.listener()));
        column(table,"#",60,NetworkEvent::connection);
        column(table,t("transport"),100,NetworkEvent::transport);
        column(table,t("netActivity"),154,e->NetworkText.kind(ui,e.kind()));
        column(table,"↓ / ↑",70,this::direction);
        column(table,t("bytes"),85,NetworkEvent::size);
        var note=note(t("netWindow"));
        var copy=action(ui,"netCopy","netLogCopy",()->{
            var clip=new ClipboardContent();
            clip.putString(line(view.getSelectedItem()));
            if(Clipboard.getSystemClipboard().setContent(clip))ui.log(t("netCopied"));
        });
        var export=action(ui,"netExport","netLogExport",()->save(List.copyOf(table.getItems())));
        var inspect=action(ui,"netOpenSession","netLogSession",()->ui.network.inspect(view.getSelectedItem().session(),0));
        copy.disableProperty().bind(view.selectedItemProperty().isNull());
        inspect.disableProperty().bind(view.selectedItemProperty().isNull());
        view.selectedItemProperty().addListener((o,old,item)->{
            if(!updating)note.setText(item==null?t("netWindow"):line(item));
        });
        class Window {
            List<NetworkEvent> snapshot=List.of();
            boolean dirty=true;
            void filter(){
                dirty=true;
                show();
            }
            void show(){
                var events=pause.isSelected()?snapshot:service.events();
                if(!dirty && events.equals(snapshot))return;
                dirty=false;
                snapshot=events;
                String listener=services.getValue();
                String q=search.getText().toLowerCase(Locale.ROOT).strip();
                int kind=filters.getSelectionModel().getSelectedIndex();
                var rows=new ArrayList<>(events.stream().filter(e->listener.isEmpty() || e.listener().equals(listener))
                        .filter(e->switch(kind){
                            case 1->e.seq()==0;
                            case 2->e.seq()>0;
                            case 3->Set.of("ERROR","REJECTED").contains(e.kind());
                            default->true;
                        }).filter(e->q.isBlank() || line(e).toLowerCase(Locale.ROOT).contains(q)).toList());
                Collections.reverse(rows);
                var prior=view.getSelectedItem();
                updating=true;
                table.getItems().setAll(rows);
                update(table);
                if(prior!=null && rows.contains(prior))view.select(prior);
                else {
                    view.clearSelection();
                    long evicted=service.evicted();
                    note.setText(t("netWindow")+(evicted==0?"":"    ·    "+t("netEvicted")+" "+evicted));
                }
                export.setDisable(rows.isEmpty());
            }
        }
        var window=new Window();
        pulse=window::show;
        pause.setOnAction(e->{pause.setText(t(pause.isSelected()?"netResume":"netPause"));window.filter();});
        search.textProperty().addListener((o,a,b)->window.filter());
        services.setOnAction(e->window.filter());
        filters.setOnAction(e->window.filter());
        return new VBox(8,row(8,search,services,filters),table,actions(pause,copy,export,inspect),note);
    }

    private String direction(NetworkEvent e){return e.seq()==0?"—":e.sent()?"↑":"↓";}

    private String line(NetworkEvent e){
        String detail=Set.of("ERROR","REJECTED").contains(e.kind())?NetworkText.error(ui,e.metadata()):
                e.kind().equals("TLS")?e.metadata():e.format();
        return date(e.at())+" · "+name(e.listener())+" · "+e.transport()+" #"+e.connection()
                +" · "+direction(e)+" "+NetworkText.kind(ui,e.kind())+" · "+e.size()+" "+t("netUnit")+"    "+detail;
    }

    private void save(List<NetworkEvent> rows){
        var chooser=new FileChooser();
        chooser.setTitle(t("netExport"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV","*.csv"));
        chooser.setInitialFileName("OpenTheDoor-network-"+System.currentTimeMillis()+".csv");
        var file=chooser.showSaveDialog(ui.stage);
        if(file==null)return;
        ui.async(()->{
            var aliases=new LinkedHashMap<String,Integer>();
            var sessions=new LinkedHashMap<String,Integer>();
            long epoch=rows.stream().mapToLong(NetworkEvent::at).min().orElse(0);
            try(var writer=Files.newBufferedWriter(file.toPath(),StandardOpenOption.CREATE_NEW)){
                writer.write("elapsed_ms,listener,session,peer,transport,direction,kind,bytes\n");
                for(var e:rows){
                    int listener=aliases.computeIfAbsent(e.listener(),id->aliases.size()+1);
                    int session=sessions.computeIfAbsent(e.session(),id->sessions.size()+1);
                    String type=e.kind().matches("[A-Z_]{1,24}")?e.kind():"OTHER";
                    writer.write((e.at()-epoch)+","+listener+","+session+","+e.connection()+","+e.transport()+","
                            +(e.seq()==0?"CONTROL":e.sent()?"OUT":"IN")+","+type+","+e.size()+"\n");
                }
            }
            return true;
        },ok->ui.log(t("fileSaved")),()->ui.log(t("newFileError")));
    }
}
