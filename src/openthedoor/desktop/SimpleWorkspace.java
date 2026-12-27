package openthedoor.desktop;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import openthedoor.storage.*;
import openthedoor.storage.AutoMessages.Row;
import openthedoor.storage.AutoMessages.Page;
import openthedoor.storage.GuidedInvestigation.Preview;
import openthedoor.storage.InspectionService.Source;
import static openthedoor.desktop.GuideUi.*;
import static openthedoor.desktop.Controls.row;
import static openthedoor.desktop.Controls.space;

/** One surface over the existing analyzer, observation lifecycle and private project. */
final class SimpleWorkspace {
    private final Workspace ui;
    private final GuidedPane guide;
    private final GuideMonitor monitor;
    private final SimpleMessages messages;
    private final ExecutorService reader=Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().name("openthedoor-automatic-reader").factory());
    private ResourceBundle strings;
    private boolean french;
    private SimpleHistory history;
    private List<SimpleHistory.Entry> entries=List.of();
    private ComboBox<SimpleHistory.Entry> picker;
    private Label status,stats;
    private AutoMessages engine;
    private Source source;
    private long generation, processed=-1, requested;
    private boolean analyzing, retry, decoding, finalRead, sensitive, first, quiet, closed;
    private boolean preparing;
    private int announcedFormats;
    private Future<?> pendingRead, pastRead;
    private final Set<String> notices=new HashSet<>();
    private Approval approval;
    private record Approval(Path file,String digest,String kind,Object scope,String label,boolean deep){}
    boolean deep;

    SimpleWorkspace(GuidedPane guide){
        this.guide=guide;
        ui=guide.ui;
        monitor=guide.monitor;
        messages=new SimpleMessages(this,guide);
    }
    String t(String key){
        if(strings==null || french!=ui.french()){
            french=ui.french();
            strings=ResourceBundle.getBundle("openthedoor.desktop.messagesSimple",french?Locale.FRENCH:Locale.ROOT,
                    ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
        }
        return strings.getString(key);
    }
    void event(String code,String text){ui.message("["+t(code)+"]  "+text);}
    void activate(){
        forgetApproval(); clear();
        history=new SimpleHistory(ui.store(),ui.project());
        entries=List.of();
        var db=history;
        ui.async(db::list,found->{if(history==db)history(found);});
        event("info",t("welcome"));
    }
    void input(Path file){
        if(approval!=null && (!Objects.equals(file,approval.file()) || file==null))forgetApproval();
        cancelIntent();clear();
        event("info",t(file==null?"sample":"picked"));
    }
    void cancelIntent(){analyzing=retry=false;}
    void forgetApproval(){approval=null;deep=false;cancelIntent();}
    void grant(String kind,Object scope,String label,boolean raw){
        cancelIntent();
        approval=new Approval(guide.inputPath(),guide.hasRun()?guide.run.data().sha256():"",kind,scope,label,raw);
        deep=raw;
    }
    // A repeat is a new button press with the last scope visible. Never persist a permission.
    boolean tryAgain(String kind,Object scope,Consumer<Boolean> start){
        var a=approval;
        if(!retry || !ui.onGuide() || a==null || !a.kind().equals(kind) || !a.scope().equals(scope)
                || !guide.hasRun() || a.digest().isBlank() || !a.digest().equals(guide.run.data().sha256()))return false;
        cancelIntent();start.accept(a.deep());return true;
    }
    boolean analyzed(){
        if(!analyzing)return false;
        analyzing=false;
        if(approval!=null && !approval.digest().equals(guide.run.data().sha256()))forgetApproval();
        event("ok",t("analyzed"));return true;
    }
    private void begin(){
        if(guide.active())return;
        if(monitor.test){guide.localTest();return;}
        if(guide.hasRun()){
            retry=approval!=null;
            guide.plan();
        }else{
            retry=approval!=null;
            analyzing=true;
            guide.analyze();
        }
    }

    private void history(List<SimpleHistory.Entry> list){
        entries=list;
        if(picker!=null){
            var action=picker.getOnAction();
            picker.setOnAction(null);
            picker.getItems().setAll(entries);
            picker.setOnAction(action);
            if(!guide.active() && !preparing && !list.isEmpty())picker.setDisable(false);
        }
    }
    Node sessions(){
        var box=picker=new ComboBox<>();
        box.setId("simple-sessions");box.setPromptText(t("history"));box.setAccessibleText(t("history"));
        box.setConverter(NetworkControls.display(e->GuidedPane.clean(e.game())+" — "+ProjectsPane.date(e.started())+
                " — "+t("count").formatted(e.count())));
        box.setMinWidth(80);box.setPrefWidth(215);box.setMaxWidth(320);
        box.getItems().setAll(entries);
        box.setDisable(guide.active() || ui.analyzer.busy() || preparing);
        box.setOnAction(e->{if(box.getValue()!=null)guide.reopen(box.getValue());});
        return box;
    }
    private void clear(){
        generation++;
        if(pendingRead!=null)pendingRead.cancel(true);
        cancelPage();
        pendingRead=null;
        engine=null;source=null;processed=-1;requested=0;
        decoding=finalRead=sensitive=first=quiet=false;
        notices.clear();announcedFormats=0;
        messages.reset();
    }

    /** Source windows are read on a dedicated worker. At most one coalesced request per source. */
    void received(ObservationStatus next){
        if(closed || !guide.single() || next==null || !monitor.hasSource())return;
        var key=monitor.source();
        if(!key.equals(source)){
            clear();source=key;
            engine=new AutoMessages(ui.store(),ui.project(),key);
        }
        update(next);
        if(!next.active() && (!next.issue().isBlank() || !monitor.error().isBlank()))forgetApproval();
        if(!first && next.saved()>0){
            first=true;
            event("ok",next.active()?guide.t("firstEvent"):t("reopened"));
        }
        if(!quiet && next.active() && next.elapsed()>=10000 && next.saved()==0){
            quiet=true;event("attention",t("quiet"));
        }
        if(!next.active() && !finalRead){
            finalRead=true;
            processed=-1;
            event(next.issue().isBlank()?"info":"attention",guide.t(next.issue().isBlank()?"ended":"incomplete"));
        }
        requested=next.saved();
        read();
    }
    void reveal(boolean enabled){
        sensitive=enabled;
        processed=-1;
        cancelPage();
        messages.privacyChanged();
        read();
    }
    boolean sensitive(){return sensitive;}

    void cancelPage(){
        if(pastRead!=null)pastRead.cancel(true);
        pastRead=null;
    }

    /** Page requests never change the live cursor, session count or recording. */
    void olderPage(long before,Consumer<Page> render){
        cancelPage();
        var service=engine;
        long ticket=generation;
        boolean raw=sensitive;
        if(closed || service==null)return;
        pastRead=reader.submit(()->{
            Page result;
            try{result=service.page(raw,before);}
            catch(Exception | LinkageError failure){result=null;}
            var page=result;
            Platform.runLater(()->{
                if(ticket!=generation || closed || raw!=sensitive || !Objects.equals(source,monitor.source()))return;
                render.accept(page);
            });
        });
    }

    void refreshProfiles(){
        if(source==null || !source.equals(monitor.source()) || engine==null)return;
        // An expert may just have validated and associated a profile with a stopped session.
        processed=-1;
        read();
    }
    private void read(){
        if(closed || engine==null || decoding || processed==requested || !monitor.bookmarkable())return;
        var service=engine;
        long ticket=generation, count=requested;
        boolean raw=sensitive;
        decoding=true;
        pendingRead=reader.submit(()->{
            try{
                var result=service.page(raw,0);
                Platform.runLater(()->complete(ticket,count,raw,result));
            }catch(Exception | LinkageError failure){
                Platform.runLater(()->complete(ticket,count,raw,null));
            }
        });
    }
    private void complete(long ticket,long count,boolean raw,Page result){
        if(ticket!=generation || closed)return;
        decoding=false;
        if(!Objects.equals(source,monitor.source()))return;
        if(raw!=sensitive){read();return;}
        processed=count;
        if(result==null)event("attention",t("decodeError"));
        else{
            messages.latest(result);
            for(var item:result.rows()){
                String code=switch(item.category()){
                    case "ENCRYPTED" -> item.note().equals("CANDIDATE")?"possibleProtection":"encrypted";
                    case "BINARY" -> "binary";
                    case "READABLE" -> switch(item.note()){
                        case "DECODED","COMPRESSED","PROFILE" -> "decoded";
                        default -> "fragment";
                    };
                    default -> item.note().equals("TCP_RESET")?"resetHint":item.note().equals("NO_BYTES")?"noContent":"fragment";
                };
                // The first TCP read can be text and later form a complete document.
                if(code.equals("decoded")){
                    if(announcedFormats<8 && notices.add("decoded."+item.format())){
                        announcedFormats++;
                        event("ok",t(code).formatted(messages.format(item)));
                    }
                }else if(notices.add(code))event("info",t(code));
            }
            if(count==requested && (finalRead || entries.stream().noneMatch(e->e.source().equals(source))))
                remember(result.rows().size());
        }
        read();
    }
    private void remember(long count){
        var db=history;
        var saved=new SimpleHistory.Entry(monitor.test?guide.t("independent"):guide.name(),
                guide.hasRun()&&!monitor.test?guide.run.id():0,source,0,count);
        ui.async(()->{db.save(saved);return db.list();},list->{if(db==history)history(list);},
                ()->event("attention",guide.t("saveError")));
    }
    void close(){
        closed=true;
        reader.shutdownNow();
        ui.release(()->{
            try{reader.awaitTermination(8,TimeUnit.SECONDS);}
            catch(InterruptedException stopped){Thread.currentThread().interrupt();}
        });
    }
    private String describe(Preview preview){
        if(monitor.test)return guide.t("independent");
        if(guide.demo)return guide.t("synthetic");
        String info=guide.t("formats");
        if(guide.summary!=null){
            var s=guide.summary;
            var engines=s.engines().stream().filter(e->!s.platform().equalsIgnoreCase(e)).limit(2).toList();
            info=s.platform()+"   ·   "+s.format()+"   ·   "+
                    (engines.isEmpty()?t("noEngine"):String.join(", ",engines));
        }else if(preview!=null)info=preview.platform()+"   ·   "+preview.format()+"   ·   "+DiscoveryPane.size(preview.size());
        if(!preparing && !monitor.androidLabel().isBlank())info+="   ·   "+monitor.androidLabel();
        else if(!preparing && guide.hasSource())info+="   ·   "+guide.translated("kind."+monitor.method);
        return info;
    }
    private void update(ObservationStatus s){
        if(status==null || preparing || s==null)return;
        boolean failed=s.diagnosis()==ObservationStatus.Diagnosis.FAILED;
        String code=failed?"failure":monitor.working()?"stopping":!s.active()?s.saved()==0?"empty":"done":
                !"RUNNING".equals(s.state())?"loading":s.saved()>0?"receiving":
                monitor.method.equals("IMPORT")?"importing":guide.demo?"waitingDemo":"waiting";
        String state=monitor.androidState(guide.t(code));
        if(!monitor.error().isEmpty())state=guide.t(monitor.error());
        if(!s.issue().isBlank() && monitor.androidLabel().isBlank())
            state+="  "+(s.source().equals("LOCAL")?NetworkText.error(ui,s.issue()):ui.discovery.t(s.issue()));
        if(monitor.port()>0)state="127.0.0.1:"+monitor.port()+"   ·   "+state;
        status.setText(state);
        if(s.active() && s.saved()==0 && notices.add("state."+state))event("info",state);
        long seconds=s.elapsed()/1000;
        stats.setText("%02d:%02d".formatted(seconds/60,seconds%60)+"   ·   "+t("stored").formatted(s.saved())+
                "   ·   "+DiscoveryPane.size(s.bytes())+(s.dropped()==null?"":"   ·   "+guide.t("loss")+" "+s.dropped()));
    }
    Node view(int step,boolean loading,boolean scanning,String error,Preview preview,List<Path> choices){
        boolean locked=loading||scanning||guide.active();
        preparing=step==4 && !guide.active() && !loading && !scanning;
        if(picker!=null)picker.setDisable(locked || preparing || entries.isEmpty());
        if(!Objects.equals(source,monitor.source()))clear();
        if(monitor.status()!=null && source==null)received(monitor.status());
        boolean chosen=guide.hasRun()||guide.inputPath()!=null||guide.demo||monitor.test;
        var name=Controls.label(chosen?(monitor.test?guide.t("independent"):guide.name()):t("drop"),"simple-name");
        var description=Controls.label(describe(preview),"muted");
        for(var label:List.of(name,description)){label.setMinWidth(0);label.setTooltip(new Tooltip(label.getText()));}
        var labels=new VBox(3,name,description);labels.setMinWidth(0);HBox.setHgrow(labels,Priority.ALWAYS);
        var browse=chosen?secondary("guide-browse",guide.t("browse"),guide::browse)
                :primary("guide-browse",guide.t("browse"),guide::browse);
        browse.setDisable(locked);
        var mark=Controls.icon(chosen?"analysis":"upload");mark.getStyleClass().add("upload");
        var client=row(14,mark,labels,space());
        client.setId("guide-drop");client.getStyleClass().add("simple-drop");
        if(!locked)guide.drop(client,guide::accept);
        if(!chosen && !locked)client.getChildren().add(link("guide-demo",t("demo"),guide::demo));
        if(!guide.active())client.getChildren().add(browse);
        if(scanning)client.getChildren().add(secondary("guide-cancel",ui.t("cancel"),ui.analyzer::stop));
        else if(guide.active()){
            var stop=danger("guide-stop",t("stop"),monitor::stop);
            stop.setDisable(monitor.working());
            client.getChildren().add(stop);
        }else if(chosen && !preparing){
            var action=primary("simple-start",t(guide.hasSource()?"again":guide.hasRun()?"observe":"analyze"),this::begin);
            action.setDisable(!chosen||loading||!choices.isEmpty());
            client.getChildren().add(action);
        }
        var body=new VBox(7,client);
        body.getStyleClass().add("simple-workspace");
        body.setId("simple-workspace");body.setMinWidth(0);body.setMinHeight(0);
        if(!choices.isEmpty()){
            var pick=new ComboBox<Path>();
            pick.setId("guide-files");pick.setConverter(NetworkControls.display(p->p.getFileName().toString()));
            pick.getItems().setAll(choices);pick.getSelectionModel().selectFirst();pick.setAccessibleText(guide.t("folder"));
            body.getChildren().add(actions(caption(guide.t("folder")),pick,
                    secondary("guide-select",guide.t("choose"),()->guide.accept(pick.getValue()))));
        }
        if(!error.isBlank())body.getChildren().add(warning(guide.translated(error)));
        status=caption(loading?guide.t("loading"):scanning?guide.t("scanning"):chosen?t("ready"):t("empty"));
        status.setId("simple-state");
        stats=Controls.label("","muted");
        var state=row(8,status,space(),stats);
        if(scanning)state.getChildren().addAll(ui.analyzer.progress(),new ProgressBar());
        if(!preparing)body.getChildren().add(state);
        if(!locked && !preparing && approval!=null){
            status.setText(t("repeat")+"  "+approval.label()+"   ·   "+guide.t(approval.deep()?"record":"metadata"));
            state.getChildren().add(link("simple-change",t("change"),()->{
                forgetApproval();
                if(guide.hasRun())guide.plan();else guide.refresh();
            }));
            if(monitor.status()!=null && !monitor.androidLabel().isBlank()){
                String cleanup=monitor.androidState("");
                if(!cleanup.isBlank())body.getChildren().add(warning(cleanup));
            }
        }else if(!loading && !scanning)update(monitor.status());
        if(!preparing && !monitor.error().isBlank() && monitor.status()==null)status.setText(guide.t(monitor.error()));
        if(preparing){
            var preparation=monitor.plan();
            var scroll=new ScrollPane(preparation);
            scroll.setFitToWidth(true);scroll.setMinHeight(0);scroll.setPadding(new Insets(4,8,4,4));
            scroll.setId("simple-permission");
            // Keep the table in the same workspace while checking a source.
            // Give permission choices priority on short displays.
            scroll.setMaxHeight(Region.USE_PREF_SIZE);
            scroll.setPrefHeight(Region.USE_COMPUTED_SIZE);
            var prompt=new VBox(3,row(8,section(t("scope")),space(),
                    link("simple-cancel",ui.t("cancel"),()->{cancelIntent();guide.home();})),scroll);
            prompt.setMinHeight(0);
            VBox.setVgrow(scroll,Priority.ALWAYS);
            var pane=messages.view(true);
            pane.setMinHeight(0);
            pane.setPrefHeight(270);
            pane.visibleProperty().bind(body.heightProperty().greaterThan(670));
            pane.managedProperty().bind(pane.visibleProperty());
            VBox.setVgrow(pane,Priority.ALWAYS);
            body.getChildren().addAll(prompt,pane);
        }else{
            var pane=messages.view(loading || scanning);
            VBox.setVgrow(pane,Priority.ALWAYS);body.getChildren().add(pane);
        }
        return body;
    }
    void export(List<Row> rows,List<Row> selected){
        var selection=new CheckBox(t("include").formatted(selected.size()));
        selection.setDisable(selected.isEmpty());
        selection.setId("simple-include");
        selection.setWrapText(true);
        var readable=new CheckBox(t("includeValues"));
        readable.setWrapText(true);
        readable.setId("simple-readable");
        if(selected.stream().anyMatch(r->r.category().equals("READABLE") && !r.content().isBlank()))
            readable.disableProperty().bind(selection.selectedProperty().not());
        else readable.setDisable(true);
        selection.selectedProperty().addListener((o,b,a)->{if(!a)readable.setSelected(false);});
        var dialog=NetworkControls.dialog(ui,t("export"),"simple-export-dialog",
                new VBox(10,text(t("privacy")),caption(t("selectionHelp")),selection,readable),560);
        var next=new ButtonType(t("save"),ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(next,new ButtonType(ui.t("cancel"),ButtonBar.ButtonData.CANCEL_CLOSE));
        var origin=monitor.source();
        var data=guide.hasRun()&&!monitor.test?guide.run.data():null;
        boolean sample=guide.demo && !monitor.test;
        if(dialog.showAndWait().orElse(null)!=next || !Objects.equals(origin,monitor.source()))return;
        boolean values=selection.isSelected() && readable.isSelected();
        if(values && !NetworkControls.confirm(ui,t("allowValues"),t("privateWarning"),true))return;
        var chooser=new FileChooser();chooser.setTitle(t("export"));chooser.setInitialFileName("OpenTheDoor-Codex.zip");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("ZIP","*.zip"));
        var file=chooser.showSaveDialog(ui.stage);if(file==null)return;
        var included=selection.isSelected()?selected:List.<Row>of();
        ui.async(()->{SimpleExport.write(file.toPath(),data,rows,included,sample,values);return true;},
                done->event("ok",t(values?"privateExported":"exported")),()->event("attention",t("exportError")));
    }
}
