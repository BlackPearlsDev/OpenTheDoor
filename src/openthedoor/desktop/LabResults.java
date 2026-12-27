package openthedoor.desktop;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import openthedoor.lab.*;
import openthedoor.storage.*;
import static openthedoor.lab.Protocol.*;
import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.NetworkControls.*;

/** FX only. All evidence access, validation and database work runs on the workspace queue. */
final class LabResults extends LabUi {
    private final Supplier<Profile> draft;
    private final Supplier<Sample> sample;
    private final Consumer<Sample> openSample;
    private final Consumer<Profile> openProfile;
    private final LabService lab;
    private final InspectionBook book;
    private final ResourceBundle words;
    private Screen current;
    LabResults(Workspace ui,Supplier<Profile> draft,Supplier<Sample> sample,Consumer<Sample> openSample,Consumer<Profile> openProfile){
        super(ui);
        this.draft=draft;this.sample=sample;this.openSample=openSample;this.openProfile=openProfile;
        words=messages(ui);
        lab=new LabService(ui.store(),ui.project());
        book=new InspectionBook(new InspectionService(ui.store(),ui.project()));
    }
    static ResourceBundle messages(Workspace ui){
        return ResourceBundle.getBundle("openthedoor.desktop.messagesResults",ui.french()?Locale.FRENCH:Locale.ROOT,
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
    }
    @Override String t(String key){return key!=null&&words.containsKey(key)?words.getString(key):super.t(key);}
    Node view(){current=new Screen(draft.get());return current.view();}
    private void show(String title,Node node,int width){
        var d=dialog(ui,t(title),"lab-"+title,node,width);
        d.getDialogPane().getButtonTypes().add(new ButtonType(t("closeWindow"),ButtonBar.ButtonData.CANCEL_CLOSE));
        d.showAndWait();
    }
    private void notice(String text){show("notice",note(text),440);}
    private void error(){notice(t("failure"));}
    void annotate(Sample s,Readout result,Value value){
        if(s==null||s.anchor()==null||result==null||value==null||!result.derived().stages().isEmpty()){
            notice(t("rawOnly"));return;
        }
        var input=input("annotation","");
        form("annotation",()->{
            String content=text(input);
            if(content.isEmpty())throw new IllegalArgumentException("annotation");
            ui.async(()->lab.annotate(s,result,value,content),id->notice(t("added")+" #"+id),this::error);
        },note(value.path()+" · @"+(s.anchor().range().offset()+result.bodyOffset()+value.offset())),input);
    }

    private record Loaded(List<Profile> versions,List<Sample> samples,List<Report> history){}
    private final class Screen {
        final Profile p;
        final Label status=note(t("loading"));
        final TableView<Sample> table=grid("corpus","emptyCorpus");
        final TextArea detail=new TextArea();
        final TextField hypo=input("hypothesis",""),limits=input("limits","");
        final ComboBox<Profile> older=combo("older",v->"v"+v.version()+" · "+v.name());
        final Map<Long,Outcome> results=new HashMap<>();
        final Button run=button(t("test"),()->start(false,null),"primary","compact"),
                compare=button(t("compareVersions"),()->start(true,null),"compact"),
                cancel=btn("stop",()->this.stop.set(true)),
                timeline=btn("sequence",this::sequence),
                diff=btn("diff",this::diff);
        final ProgressBar progress=new ProgressBar(0);
        final VBox body=new VBox(6);
        final FlowPane tools=actions();
        final SplitPane panels=new SplitPane();
        AtomicBoolean stop=new AtomicBoolean();
        boolean saved;
        List<Report> history=List.of();
        LabWorkbench.Run last;
        Report displayed;
        Screen(Profile p){this.p=p;}
        Node view(){
            table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
            table.setPrefHeight(196);table.setMinHeight(116);
            table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
            column(table,"#",47,Sample::id);
            column(table,t("vector"),140,Sample::name);
            column(table,t("cohort"),138,s->t(s.group()));
            column(table,t("result"),132,s->results.containsKey(s.id())?t(results.get(s.id()).status()):"—");
            column(table,"B",50,Sample::length);
            table.getSelectionModel().selectedItemProperty().addListener((o,b,a)->details(a));
            detail.setEditable(false);detail.getStyleClass().add("mono");detail.setPrefSize(280,192);
            detail.setPromptText(t("detailHint"));
            panels.getItems().addAll(table,detail);panels.setDividerPositions(.64);
            panels.setMinHeight(124);VBox.setVgrow(panels,Priority.ALWAYS);
            status.setId("labReport");run.setId("labRun");compare.setId("labCompare");
            older.setPrefWidth(140);older.setMaxWidth(165);
            progress.setPrefWidth(76);
            tools.getChildren().setAll(btn("add",this::add),btn("groupImport",this::group),btn("openVector",()->{
                if(pick(table)!=null)openSample.accept(pick(table));else status.setText(t("pickOne"));
            }),btn("remove",this::remove),btn("history",()->history(history)),timeline,diff,btn("links",this::bindings));
            var top=actions(run,older,compare,cancel,progress);
            body.getChildren().setAll(top,status,panels,tools,row(8,hypo,limits),note(t("independent")));
            body.setMinHeight(345);
            reload();
            return body;
        }
        void busy(boolean busy){
            run.setDisable(busy||!saved||table.getItems().isEmpty());
            compare.setDisable(busy||!saved||older.getItems().isEmpty()||table.getItems().isEmpty());
            cancel.setDisable(!busy);
            tools.setDisable(busy||!saved);
            timeline.setDisable(last==null);
            diff.setDisable(displayed==null||displayed.other()==0);
        }
        void reload(){
            busy(true);cancel.setDisable(true);
            ui.async(()->new Loaded(lab.db.versions(p.id()),lab.db.samples(p.id()),lab.db.history(p.id())),data->{
                history=data.history();
                saved=data.versions().contains(p);
                older.getItems().setAll(data.versions().stream().filter(v->v.version()!=p.version()).toList());
                older.getSelectionModel().selectFirst();
                table.getItems().setAll(data.samples());
                status.setText(saved?t("choice"):t("saveFirst"));
                if(saved&&!history.isEmpty()&&history.getFirst().version()==p.version())report(history.getFirst());
                busy(false);
            },this::failed);
        }
        void failed(){status.setText(t("failure"));busy(false);}
        void details(Sample s){
            if(s==null){detail.clear();return;}
            var r=results.get(s.id());
            detail.setText(s.name()+" · "+t(s.integrity())+" · "+s.direction()+"\n"+
                (s.anchor()==null?t("synthetic"):s.sequence()+"  @"+s.anchor().range().offset())+"\n"+
                (r==null?t("choice"):r.detail()));
        }
        List<Sample> selection(){
            var selected=table.getSelectionModel().getSelectedItems();
            return List.copyOf(selected.isEmpty()?table.getItems():selected);
        }
        void add(){
            var s=sample.get();
            if(s==null){status.setText(t("noSource"));return;}
            var group=choose("cohort","DEVELOPMENT","DEVELOPMENT","VALIDATION","INCOMPATIBLE","COUNTEREXAMPLE");
            var sequence=input("series",s.sequence());
            var name=input("vector",s.name());
            form("add",()->{
                var copy=new Sample(0,text(name),group.getValue(),text(sequence),s.direction(),s.at(),s.integrity(),s.anchor(),s.fixture());
                ui.async(()->lab.db.add(p.id(),copy),v->{table.getItems().add(v);busy(false);status.setText(t("added"));},this::failed);
            },named("vector",name),named("cohort",group),named("series",sequence),note(t("independent")));
        }
        void group(){
            ui.async(book::groups,items->{
                if(items.isEmpty()){status.setText(t("noGroup"));return;}
                ComboBox<InspectionBook.Group> groups=combo("groupImport",g->g.name()+" ("+g.count()+")");
                groups.getItems().setAll(items);groups.getSelectionModel().selectFirst();
                var cohort=choose("cohort","DEVELOPMENT","DEVELOPMENT","VALIDATION","INCOMPATIBLE","COUNTEREXAMPLE");
                form("groupImport",()->{
                    var g=groups.getValue();var c=cohort.getValue();var token=stop=new AtomicBoolean();
                    busy(true);
                    ui.async(()->{
                        var out=new ArrayList<Sample>();
                        long volume=0;
                        for(var ref:book.members(g.id())){
                            if((volume+=ref.range().length())>16*1048576L)throw new IllegalArgumentException("LIMIT");
                            var s=lab.selection(ref.range(),token::get);
                            if(!ref.equals(s.anchor()))throw new IllegalArgumentException("STALE");
                            out.add(new Sample(0,s.name(),c,g.name(),s.direction(),s.at(),s.integrity(),ref,null));
                        }
                        if(token.get())throw new CancellationException();
                        return lab.db.addAll(p.id(),out);
                    },list->{table.getItems().addAll(list);busy(false);status.setText(t("added")+" · "+list.size());},this::failed);
                },groups,cohort,note(t("independent")));
            },this::failed);
        }
        void remove(){
            Sample s=pick(table);
            if(s==null){status.setText(t("pickOne"));return;}
            if(confirm(ui,t("remove"),s.name()+"\n"+t("retain"),true))
                ui.async(()->{lab.db.remove(p.id(),s.id());return s;},v->{table.getItems().remove(v);busy(false);},this::failed);
        }
        void start(boolean compareTo,Report prior){
            if(!draft.get().equals(p)){status.setText(t("saveFirst"));return;}
            var selected=selection();var previous=older.getValue();
            if(compareTo&&previous==null)return;
            var token=stop=new AtomicBoolean();
            int amount=prior==null?selected.size():prior.outcomes().size();
            String hypothesis=text(hypo),limitations=text(limits);
            status.setText(t("running"));progress.setProgress(0);busy(true);
            IntConsumer update=index->Platform.runLater(()->progress.setProgress((double)index/amount));
            ui.async(()->{
                var runner=new LabWorkbench(lab);
                return prior!=null?runner.replay(prior,p.version(),token::get,update):
                    runner.run(p,compareTo?previous.version():0,selected,hypothesis,limitations,token::get,update);
            },result->{
                last=result;report(result.report());busy(false);
                ui.async(()->lab.db.history(p.id()),list->history=list);
            },()->{busy(false);status.setText(t(token.get()?"cancelled":"failure"));});
        }
        void report(Report r){
            displayed=r;
            results.clear();for(var result:r.outcomes())results.put(result.sample(),result);
            table.refresh();details(pick(table));
            var counts=LabWorkbench.totals(r);
            status.setText("v"+r.version()+(r.other()>0?" ↔ v"+r.other():"")+" · "+t(r.decision())+
                " · "+r.outcomes().size()+" "+t("tested")+" · "+t("units")+"  "+counts.complete()+" "+t("good")+
                " · "+counts.partial()+" "+t("partial")+" · "+counts.invalid()+" "+t("bad")+
                " · "+counts.ambiguous()+" "+t("ambiguous")+" · "+counts.failed()+" "+t("violations")+
                " · "+counts.remaining()+" B "+t("unexplained"));
            long negatives=table.getItems().stream().filter(s->Set.of("INCOMPATIBLE","COUNTEREXAMPLE").contains(s.group())
                &&results.containsKey(s.id())&&Set.of("INVALID","INCOMPLETE","PARTIAL").contains(results.get(s.id()).status())).count();
            if(negatives>0)status.setText(status.getText()+" · "+t("expected")+" "+negatives);
            status.setTooltip(new Tooltip(status.getText()));
        }
        void diff(){
            if(displayed==null)return;
            var area=new TextArea(displayed.diff());area.setEditable(false);area.getStyleClass().add("mono");
            show("diff",stack(note(t("deltaHint")),area),860);
        }
        void history(List<Report> page){
            if(page.isEmpty()){status.setText(t("noHistory"));return;}
            ComboBox<Report> list=combo("history",r->"#"+r.id()+" · "+DiscoveryDetails.date(r.at())+
                " · v"+r.version()+" · "+t(r.decision())+" · "+r.author());
            var area=new TextArea();area.setEditable(false);area.setPrefRowCount(15);
            var modal=dialog(ui,t("history"),"lab-history-view",stack(list,area),780);
            list.valueProperty().addListener((o,b,r)->{
                if(r==null)return;
                StringBuilder info=new StringBuilder(r.engine()+"\n"+r.hypothesis()+"\n"+r.limits()+"\n");
                for(var result:r.outcomes()){
                    info.append("\n#").append(result.sample()).append(" · ").append(result.detail());
                    if(info.length()>160000){info.append("\n… LIMIT");break;}
                }
                area.setText(info.toString());
            });
            list.getItems().setAll(page);list.getSelectionModel().selectFirst();
            ButtonType replay=new ButtonType(t("replay")),more=new ButtonType(t("olderReports")),view=new ButtonType(t("loadReport"));
            modal.getDialogPane().getButtonTypes().addAll(replay,view,more,new ButtonType(t("closeWindow"),ButtonBar.ButtonData.CANCEL_CLOSE));
            modal.showAndWait().ifPresent(b->{
                if(b==replay)start(false,list.getValue());
                if(b==view){last=null;report(list.getValue());busy(false);}
                if(b==more)ui.async(()->lab.db.history(p.id(),page.getLast().id()),this::history,this::failed);
            });
        }
        void sequence(){
            if(last==null)return;
            var rows=new ArrayList<>(last.sequence());rows.addAll(last.other());
            var keys=new LinkedHashSet<String>();
            for(var m:rows)keys.add("v"+m.version()+" · "+m.series());
            var panes=new SplitPane(series(rows,keys,0),series(rows,keys,Math.min(1,keys.size()-1)));
            panes.setPrefHeight(330);
            show("sequence",stack(note(t("observed")),panes),1040);
        }
        Node series(List<LabWorkbench.Moment> all,Set<String> keys,int index){
            ComboBox<String> series=combo("series",Function.identity());
            series.getItems().setAll(keys);
            TableView<LabWorkbench.Moment> table=grid("sequence","emptyCorpus");
            column(table,"#",35,LabWorkbench.Moment::order);
            column(table,"A/B",50,LabWorkbench.Moment::direction);
            column(table,t("vector"),80,m->"#"+m.sample()+" @"+m.offset());
            column(table,t("message"),95,m->m.message().isEmpty()?"?":m.message());
            column(table,"Δ ms",60,LabWorkbench.Moment::interval);
            column(table,t("result"),95,m->t(m.status()));
            column(table,t("integrity"),110,m->t(m.integrity()));
            column(table,t("time"),170,m->m.at()<0?"—":DiscoveryDetails.date(m.at()));
            series.setOnAction(e->table.getItems().setAll(all.stream()
                .filter(m->("v"+m.version()+" · "+m.series()).equals(series.getValue())).toList()));
            series.getSelectionModel().select(index);
            table.getItems().setAll(all.stream().filter(m->("v"+m.version()+" · "+m.series()).equals(series.getValue())).toList());
            return stack(series,table);
        }

        record Target(String scope,String key,String title){}
        void bindings(){
            Sample selected=pick(table)!=null?pick(table):sample.get();
            var slice=selected==null||selected.anchor()==null?null:selected.anchor().range();
            ui.async(()->{
                List<Target> targets=new ArrayList<>();
                lab.targets(slice).forEach((scope,key)->targets.add(new Target(scope,key,key)));
                for(var listener:new NetworkData(ui.store(),ui.project()).load()){
                    if(targets.stream().noneMatch(v->v.scope().equals("LISTENER")&&listener.id().equals(v.key())))
                        targets.add(new Target("LISTENER",listener.id(),listener.name()));
                    targets.add(new Target("CLIENT",listener.id(),listener.name()));
                }
                List<Binding> links=lab.db.bindings();
                for(var binding:links)if(targets.stream().noneMatch(v->v.key().equals(binding.target())&&v.scope().equals(binding.scope())))
                    targets.add(new Target(binding.scope(),binding.target(),binding.target()));
                return Map.entry(targets,links);
            },data->{
                ComboBox<Target> target=combo("links",v->t(v.scope())+" · "+v.title());
                target.getItems().setAll(data.getKey());
                var state=note("");var unset=new CheckBox(t("unlink"));
                target.valueProperty().addListener((o,b,a)->{
                    if(a!=null)state.setText(data.getValue().stream().filter(v->v.scope().equals(a.scope())&&v.target().equals(a.key()))
                        .map(v->v.profile()+" · v"+v.version()).findFirst().orElse(t("noLink")));
                });
                target.getSelectionModel().selectFirst();
                form("links",()->{
                    var item=target.getValue();
                    boolean remove=unset.isSelected();
                    ui.async(()->{
                        if(remove)lab.db.unbind(item.scope(),item.key());
                        else lab.db.bind(new Binding(item.scope(),item.key(),p.id(),p.version()));
                        return item;
                    },item2->status.setText(t("updated")+" · "+t(item2.scope())),this::failed);
                },note(t("linkHint")),target,state,note("→ "+p.name()+" · v"+p.version()),unset);
            },this::failed);
        }
    }

    void files(){
        var p=draft.get();
        ui.async(()->{
            var folder=LabFiles.library(ui.store().root());
            return Map.entry(folder,lab.db.samples(p.id()).stream().filter(s->s.anchor()==null).toList());
        },data->{
            var operation=choose("operation","import","import","export","global");
            var format=choose("format","JSON","JSON","ZIP","MD","CSV");
            TableView<Sample> samples=grid("corpus","noSynthetic");
            column(samples,"#",54,Sample::id);column(samples,t("vector"),270,Sample::name);
            column(samples,"B",104,Sample::length);
            samples.getItems().setAll(data.getValue());
            samples.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
            format.disableProperty().bind(operation.valueProperty().isNotEqualTo("export"));
            samples.disableProperty().bind(format.disabledProperty().or(format.valueProperty().isNotEqualTo("ZIP")));
            form("files",()->{
                String op=operation.getValue();
                boolean importing=op.equals("import"),global=op.equals("global");
                String kind=global?"JSON":format.getValue();
                List<Sample> selected=kind.equals("ZIP")?List.copyOf(samples.getSelectionModel().getSelectedItems()):List.of();
                if(!importing)ProfileJson.validate(p);
                var choose=new FileChooser();
                choose.setTitle(t(op));choose.setInitialDirectory(data.getKey().toFile());
                String ext=kind.toLowerCase(Locale.ROOT);
                choose.getExtensionFilters().add(importing?new FileChooser.ExtensionFilter("JSON / ZIP","*.json","*.zip"):
                        new FileChooser.ExtensionFilter(kind,"*."+ext));
                if(!importing)choose.setInitialFileName("protocol-v"+p.version()+"."+ext);
                Path file;
                if(global)file=data.getKey().resolve(p.id()+"-v"+p.version()+".json");
                else{
                    var choice=importing?choose.showOpenDialog(ui.stage):choose.showSaveDialog(ui.stage);
                    if(choice==null)return;
                    file=choice.toPath();
                }
                if(importing){
                    if(!confirm(ui,t("import"),t("importHint"),false))return;
                    ui.async(()->LabFiles.importNew(lab,file),openProfile,LabResults.this::error);
                }else ui.async(()->{LabFiles.write(file,kind,p,selected);return file;},f->notice(t("savedFile")+"\n"+f),LabResults.this::error);
            },note(t("privateHint")),operation,format,note(t("fixtureHint")),samples,note(data.getKey().toString()));
        },this::error);
    }
}
