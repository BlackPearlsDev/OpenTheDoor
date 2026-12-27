package openthedoor.desktop;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.function.*;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import openthedoor.discovery.CaptureService;
import openthedoor.inspection.InvestigationPlanner;
import openthedoor.inspection.ObservationPlan;
import openthedoor.scan.Analysis;
import openthedoor.storage.*;
import openthedoor.storage.GuidedInvestigation.*;
import static openthedoor.desktop.GuideUi.*;

/** One bookmark per project. A step change never replays an analysis or an observation. */
final class GuidedPane {
    final Workspace ui;
    final GuideMonitor monitor;
    private GuidedInvestigation book;
    private ResourceBundle strings;
    private boolean french;
    private int step, previous, generation;
    final SimpleWorkspace simple;
    private boolean tutorialMode;
    boolean single(){return !tutorialMode;}
    void tutorialMode(boolean enabled){tutorialMode=enabled; simple.cancelIntent();}
    void toggleTutorial(){ tutorialMode(!tutorialMode); selected("overview"); ui.guided(); }
    private boolean loading, scanning, tour;
    private String error="";
    private Path file;
    private Preview preview;
    private List<Path> choices=List.of();
    Research.Run run;
    Discovery summary;
    boolean demo;
    private List<Attempt> history=List.of();
    BiFunction<Analysis,CaptureService,InvestigationPlanner.Plan> planner=InvestigationPlanner::plan;

    GuidedPane(Workspace ui) {
        this.ui=ui;
        monitor=new GuideMonitor(this);
        simple=new SimpleWorkspace(this);
    }

    String t(String key) {
        if(strings==null || french!=ui.french()) {
            french=ui.french();
            strings=ResourceBundle.getBundle("openthedoor.desktop.messagesGuide",french?Locale.FRENCH:Locale.ROOT);
        }
        return strings.getString(key);
    }

    String translated(String key) { return strings.containsKey(key)?t(key):t("unknown"); }
    Path inputPath() { return file; }
    boolean hasRun() { return run!=null; }
    boolean hasSource() { return monitor.hasSource(); }
    boolean active() { return monitor.active(); }
    int port() { return monitor.port(); }
    void tick() { monitor.tick(); }
    String name() {
        return demo?t("example"):run!=null?clean(summary.name()):file!=null?file.getFileName().toString():t("independent");
    }
    static String clean(String s) {
        String text=s.replaceAll("[\\p{Cntrl}\\p{Cf}]"," ").split("[?#]",2)[0].strip();
        return text.length()>124?text.substring(0,120)+"…":text;
    }

    void activate() {
        generation++;
        simple.activate();
        step=previous=1;
        demo=tour=scanning=false;
        file=null; preview=null; run=null; summary=null;
        choices=List.of(); history=List.of(); error="";
        monitor.reset();
        loading=true;
        var db=book=new GuidedInvestigation(ui.store(),ui.project());
        var research=new Research(ui.store(),ui.project());
        record Open(State state, Research.Run run, Discovery summary) {}
        ui.async(()->{
            var s=db.load();
            var last=s.run()==0?null:research.load(s.run());
            // Offer pre-guide analyses too, without touching an original file.
            if(last==null && s.step()==1 && s.file()==null && !s.demo()) {
                var runs=research.runs();
                if(!runs.isEmpty()) last=research.load(runs.getFirst().id());
            }
            return new Open(s,last,last==null?null:GuidedInvestigation.describe(last));
        },o->{
            if(book!=db)return;
            loading=false;
            var s=o.state();
            run=o.run(); summary=o.summary();
            if(run!=null)ui.analyzer.restore(run);
            demo=s.demo() || run!=null && run.name().isEmpty();
            file=s.file();
            history=s.history();
            previous=s.step()==1 && run!=null?3:s.step();
            monitor.restore(s);
            refresh();
        },()->{loading=false;error="readError";refresh();});
    }

    void save(String action,String outcome) {
        int position=previous;
        long id=run==null?0:run.id();
        boolean synthetic=demo;
        Path input=id>0?null:file;
        var db=book;
        if(!monitor.bookmarkable())return;
        String session=monitor.session, capture=monitor.capture, method=monitor.method;
        ui.async(()->{
            var s=db.save(position,input,id,synthetic,session,capture,method);
            return action.isEmpty()?s:db.attempt(action,outcome);
        },s->{
            if(book==db){
                history=s.history();
                if(id>0 && run!=null && run.id()==id)file=s.file();
            }
        },()->{
            if(book==db){error="saveError";ui.log(t(error));refresh();}
        });
    }

    void fromExpert(Research.Run result) {
        if(loading || scanning || active() || result==null || run!=null && run.id()==result.id())return;
        if(file!=null && run==null)return;
        simple.forgetApproval();
        file=null;preview=null;demo=result.name().isEmpty();error="";
        finished(result,null);
    }
    void refresh() { if(ui.onGuide())ui.render(); }
    void selected(String id) {
        if(id.equals("overview") || id.equals("analysis")) {
            tour=false;
            step=scanning?2:id.equals("analysis")?(hasRun()?3:file!=null||demo?2:1):active()?5:1;
        }
    }
    void home() { go(1); }
    void resume() {
        if(active())dashboard();
        else if(previous==6 && hasSource())dashboard();
        else go(previous);
    }
    void review() { ui.goEasy("investigation"); }
    void more() { go(7); }
    void plan() {
        if(active())dashboard();
        else if(hasRun()) { monitor.prepare(); go(4); }
        else home();
    }
    void dashboard() { go(5); }
    void showLive() { step=5;tour=false;ui.guided(); }
    void diagnose() { go(8); }
    void inspect() { monitor.inspect(null); }
    void importCapture() { monitor.choose(); }
    void importCapture(Path path) { monitor.file(path); }
    void reopen(SimpleHistory.Entry entry) {
        if(!ready())return;
        int ticket=++generation;
        simple.forgetApproval();
        record Restored(Research.Run result,Discovery details,String kind){}
        loading=true;
        refresh();
        var research=new Research(ui.store(),ui.project());
        ui.async(()->{
            var saved=entry.run()==0?null:research.load(entry.run());
            if(entry.run()>0 && saved==null)throw new IOException("NO_RUN");
            var source=entry.source();
            String kind=source.capture()?ui.discovery.service().data().summary(source.id()).progress().source():"LOCAL";
            return new Restored(saved,saved==null?null:GuidedInvestigation.describe(saved),kind);
        },values->{
            if(ticket!=generation)return;
            loading=false;run=values.result();summary=values.details();
            if(run!=null)ui.analyzer.restore(run);
            demo=run!=null && run.name().isEmpty();
            file=null;preview=null;choices=List.of();error="";
            monitor.reset();
            var source=entry.source();
            String method=switch(values.kind()){
                case "FILE" -> "IMPORT";
                case "LIVE" -> "PASSIVE";
                case "LOCAL" -> demo?"DEMO":run==null?"TEST":"LOCAL";
                default -> values.kind();
            };
            monitor.restore(new State(5,null,entry.run(),demo,source.capture()?"":source.id(),
                    source.capture()?source.id():"",method,List.of()));
            previous=step=5;
            save("","");refresh();
        },()->{loading=false;error="readError";refresh();});
    }

    void localTest() {
        if(active()){dashboard();return;}
        if(loading || scanning || ui.analyzer.busy())return;
        simple.forgetApproval();
        monitor.prepareTest();
        step=4;tour=false;ui.guided();
    }
    void tutorial() { tour=true; ui.layout.put("tourSeen",true); ui.guided(); }
    private void go(int target) {
        step=scanning?2:target;
        tour=false;
        if(!loading && step>1 && step<=7 && step!=previous && (hasRun() || file!=null || demo || hasSource())) {
            previous=step;
            save("","");
        }
        ui.guided();
    }
    void sourceOpened(String action) {
        previous=5;
        save(action,"START");
    }
    void openedEvent() { previous=6;save("INSPECT","OPEN"); }

    private void jump(int n) {
        switch(n) {
            case 4 -> {if(monitor.test || active())go(4);else plan();}
            case 6 -> inspect();
            default -> go(n);
        }
    }

    private Node steps(int index) {
        var row=new HBox(4);
        row.getStyleClass().add("guide-steps");
        for(int i=1;i<=7;i++) {
            int target=i;
            String name=t("step"+i);
            var b=Controls.button(i+"  "+name,()->jump(target));
            if(i!=index)b.textProperty().bind(javafx.beans.binding.Bindings.when(ui.stage.widthProperty().lessThan(1120))
                    .then(""+i).otherwise(i+"  "+name));
            b.setId("guide-step-"+i);
            b.setTooltip(new Tooltip(name));
            b.setAccessibleText(t("step")+" "+i+" / 7   "+name);
            b.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(b,Priority.ALWAYS);
            boolean ready=switch(i){
                case 2 -> file!=null || demo;
                case 3 -> hasRun();
                case 4 -> hasRun() || monitor.test;
                case 5 -> hasSource() || active();
                case 6 -> monitor.canInspect();
                case 7 -> hasSource() || hasRun();
                default -> true;
            };
            b.setDisable(i!=index && (!ready || scanning || loading));
            if(i==index)b.getStyleClass().add("current");
            else if(ready && i<index)b.getStyleClass().add("done");
            row.getChildren().add(b);
        }
        return row;
    }

    Node view() {
        if(single() && !tour && step!=7)
            return simple.view(step,loading,scanning,error,preview,choices);
        if(loading)return page(intro(t("loading")),new ProgressBar());
        if(tour)return lesson();
        var content=new VBox(14);
        if(!error.isEmpty()){
            var issue=warning(translated(error));
            issue.getStyleClass().add("guide-error");
            content.getChildren().add(issue);
        }
        if(step>1){
            content.getChildren().add(steps(step==8?5:step));
            if(demo && (step<4 || step==4 && !monitor.test || step>=5 && monitor.method.equals("DEMO")))
                content.getChildren().add(caption(t("synthetic")));
            if(active() && step!=5 && step!=8)content.getChildren().add(
                    secondary("guide-running",t("live"),this::dashboard));
        }
        var body=switch(step) {
            case 2 -> analysis();
            case 3 -> hasRun()?discoveries():welcome();
            case 4 -> monitor.plan();
            case 5 -> monitor.dashboard();
            case 7 -> deeper();
            case 8 -> monitor.diagnostic();
            default -> welcome();
        };
        content.getChildren().add(body);
        return page(content);
    }

    private Node welcome() {
        if(ui.analysisPage() && choices.isEmpty() && error.isEmpty()){
            var start=empty("analysis",t("analyseTitle"),t("analyseIntro"),
                    primary("guide-browse",t("browse"),this::browse),secondary("guide-demo",t("demo"),this::demo));
            start.setId("guide-drop");
            drop(start,this::accept);
            return new VBox(16,start,section(t("findTitle")),caption(t("search")),caption(t("formats")));
        }
        var mark=Controls.icon("upload");
        mark.getStyleClass().add("upload");
        var title=heading(t("drop"));
        title.getStyleClass().add("guide-hero");
        var info=intro(t("formats"));
        var privacy=caption(t("privacy"));
        for(var l:List.of(title,info,privacy))l.setAlignment(Pos.CENTER);
        var zone=new VBox(14,mark,title,info,primary("guide-browse",t("browse"),this::browse),privacy);
        zone.setId("guide-drop");
        zone.setMinHeight(255);
        zone.setAlignment(Pos.CENTER);
        zone.getStyleClass().add("guide-drop");
        drop(zone,this::accept);
        var box=new VBox(16);
        if(previous>1 || hasRun() || hasSource()) {
            var label=section(name()+"   ·   "+t("step")+ " "+previous+" / 7");
            HBox.setHgrow(label,Priority.ALWAYS);
            box.getChildren().add(Controls.row(14,label,secondary("guide-resume",t(active()?"live":"resume"),this::resume)));
        }
        if(!choices.isEmpty()) {
            var pick=new ComboBox<Path>();
            pick.setId("guide-files");pick.getItems().setAll(choices);
            pick.setConverter(new javafx.util.StringConverter<>(){
                public String toString(Path p){return p==null?"":p.getFileName().toString();}
                public Path fromString(String s){return null;}
            });
            pick.getSelectionModel().selectFirst();
            pick.setMaxWidth(430);pick.setAccessibleText(t("folder"));
            box.getChildren().addAll(intro(t("folder")),actions(pick,secondary("guide-select",t("choose"),()->accept(pick.getValue()))));
        }
        var actions=actions(secondary("guide-demo",t("demo"),this::demo),
                link("guide-open",t("open"),()->ui.goEasy("projects")),
                link("guide-new",t("create"),()->ui.projects.edit(null)));
        actions.setAlignment(Pos.CENTER);
        box.getChildren().addAll(zone,actions,new Separator());
        var help=link("guide-tutorial",t("learn"),this::tutorial);
        if(!ui.layout.flag("tourSeen",false)){
            box.getChildren().add(Controls.row(8,help,Controls.space(),
                    link("guide-skip",t("skip"),()->{ui.layout.put("tourSeen",true);refresh();})));
            box.getChildren().add(caption(t("offer")));
        }else box.getChildren().add(help);
        return box;
    }

    void drop(Node area,Consumer<Path> receive) {
        area.setOnDragOver(e->{
            if(!loading && !scanning && e.getDragboard().hasFiles() && e.getDragboard().getFiles().size()==1){
                e.acceptTransferModes(TransferMode.COPY);
                if(!area.getStyleClass().contains("guide-over"))area.getStyleClass().add("guide-over");
            }
            e.consume();
        });
        area.setOnDragExited(e->area.getStyleClass().remove("guide-over"));
        area.setOnDragDropped(e->{
            var files=e.getDragboard().getFiles();
            boolean ok=!loading && !scanning && files!=null && files.size()==1;
            e.setDropCompleted(ok);
            area.getStyleClass().remove("guide-over");
            if(ok)receive.accept(files.getFirst().toPath());
            e.consume();
        });
    }

    void browse(){
        if(!ready())return;
        var dialog=new FileChooser();
        dialog.setTitle(t("browse"));
        dialog.getExtensionFilters().addAll(new FileChooser.ExtensionFilter(t("clients"),
                "*.exe","*.apk","*.xapk","*.apks","*.apkm","*.jar","*.swf","*.air","*.dll","*.zip","*.aab","*.obb",
                "*.so","*.elf","*.ini","*.json","*.txt","*.dex","*.xml"),new FileChooser.ExtensionFilter(ui.t("allFiles"),"*.*"));
        var f=dialog.showOpenDialog(ui.stage);
        if(f!=null)accept(f.toPath());
    }
    private boolean ready() {
        if(active()){dashboard();return false;}
        if(loading || scanning || ui.analyzer.busy()){ui.log(ui.t("finishWork"));return false;}
        return true;
    }
    void demo() { if(ready())prepare(null,null); }
    void accept(Path input) {
        if(!ready() || input==null)return;
        var path=input.toAbsolutePath().normalize();
        simple.cancelIntent();
        error="";choices=List.of();loading=true;refresh();
        record Pick(Preview info,List<Path> files,String reason){}
        ui.async(()->{
            try{return new Pick(GuidedInvestigation.preview(path),List.of(),"");}
            catch(IOException e){
                if("DIRECTORY".equals(e.getMessage())){
                    var files=GuidedInvestigation.suggest(path);
                    return new Pick(null,files,files.isEmpty()?"noFiles":"");
                }
                return new Pick(null,List.of(),switch(Objects.toString(e.getMessage(),"")){
                    case "EMPTY" -> "emptyFile";
                    case "SIZE" -> "tooBig";
                    default -> "badFile";
                });
            }
        },p->{
            loading=false;
            if(single() && p.info()==null && p.files().size()==1){accept(p.files().getFirst());return;}
            if(p.info()==null){simple.forgetApproval();choices=p.files();error=p.reason();home();}
            else prepare(path,p.info());
        },()->{loading=false;simple.forgetApproval();error="badFile";home();});
    }

    private void prepare(Path path,Preview info) {
        generation++;
        simple.input(path);
        demo=path==null;
        file=path;
        preview=info;
        run=null; summary=null;
        choices=List.of();
        monitor.reset();
        error="";
        previous=2; save("IMPORT","READY"); go(2);
    }

    void analyze() {
        if(!ready())return;
        if(!demo && file==null){home();return;}
        error="";scanning=true;
        ui.analyzer.guided(file);
    }

    void androidFromExpert(Research.Run result) {
        if(!ready())return;
        if(run!=null && result.id()==run.id()){plan();return;}
        simple.forgetApproval();
        file=null;preview=null;demo=false;error="";
        ui.guided();
        finished(result,null,true);
    }

    void finished(Research.Run result,String problem) { finished(result,problem,false); }
    private void finished(Research.Run result,String problem,boolean openPlan) {
        scanning=false;
        if(result==null) {
            simple.cancelIntent();
            error=problem==null?"cancelled":"analysisError";
            save("ANALYZE",problem==null?"CANCEL":"ERROR");
            return;
        }
        loading=true;
        int expected=generation;
        ui.async(()->GuidedInvestigation.describe(result),details->{
            if(expected!=generation)return;
            loading=false;run=result;summary=details;
            monitor.reset();
            previous=step=3;
            save("ANALYZE","OK");
            if(single() && simple.analyzed()){
                previous=step=4;
                monitor.prepare();
            }else if(openPlan)plan();
            refresh();
        },()->{loading=false;error="readError";refresh();});
    }

    private Node analysis() {
        if(scanning) {
            var progress=new ProgressBar();
            progress.setMaxWidth(600);
            return new VBox(16,heading(t("scanning")),intro(t("search")),progress,ui.analyzer.progress(),
                    caption(t("logs")),secondary("guide-cancel",ui.t(ui.analyzer.stopping()?"stoppingScan":"cancel"),ui.analyzer::stop));
        }
        var details=new VBox(15,heading(name()),intro(t(demo?"demoPrep":"prep")));
        if(preview!=null)details.getChildren().addAll(fact(t("type"),String.join("   ·   ",known(preview.format()),
                known(preview.platform()),DiscoveryPane.size(preview.size()))),
                caption(t("UNKNOWN".equals(preview.format())?"partial":"integrity")));
        details.getChildren().addAll(fact(ui.t("projects"),ui.project().name()),
                actions(primary("guide-analyze",t("analyze"),this::analyze),link("guide-change",t("change"),this::home)));
        return details;
    }

    private String known(String value) {return value==null || value.isBlank() || "UNKNOWN".equals(value)?t("unknown"):clean(value);}
    private String join(List<String> values) {return known(String.join(", ",values.stream().limit(3).map(GuidedPane::clean).toList()));}
    String candidate(ObservationPlan.Candidate c) {
        return clean(c.host())+(c.port()>0?"  ·  "+t(c.explicit()?"port":"usual")+" "+c.port():"")
                +"  ·  "+known(c.protocol());
    }
    List<String> clues() {
        if(run==null)return List.of();
        return ObservationPlan.from(run.data()).choices().stream().filter(c->!c.secondary()).limit(3).map(this::candidate).toList();
    }

    private Node discoveries() {
        var s=summary;
        var c=s.coverage();
        var targets=clues();
        var result=new VBox(12,
                heading(name()+(s.version().isBlank()?"":"   ·   "+clean(s.version()))),
                intro(t("found")+"   "+known(s.platform())+"   /   "+known(s.format())),
                fact(t("engine"),s.engines().isEmpty() && s.architectures().isEmpty()?t("noEngine"):join(s.engines())+"   ·   "+join(s.architectures())),
                fact(t("servers"),targets.isEmpty()?t("none"):String.join("\n",targets)),
                caption(t("coverage").formatted(c.analyzed(),s.files(),c.partial(),c.invalid())+(s.limited()?"   "+t("limited"):"")),
                text(t(targets.isEmpty()?"noTarget":"verify")),
                actions(primary("guide-observe",t("observe"),this::plan),
                        link("guide-proof",t("evidence"),()->ui.analyzer.open(run.id(),null))));
        result.getChildren().add(details(t("files"),new VBox(10,
                fact(t("significant"),join(s.important())),fact(t("extra"),""+c.thirdParty()),
                fact("SHA-256",run.data().sha256()),secondary("guide-addresses",t("all"),()->ui.expert("endpoints")))));
        return result;
    }

    Node reviewPage() {
        var items=new VBox(9);
        for(var h:history)items.getChildren().add(fact(ProjectsPane.date(h.at()),
                translated("action."+h.action())+"   ·   "+translated("outcome."+h.outcome())));
        if(history.isEmpty())items.getChildren().add(caption(t("noTests")));
        return page(heading(t("review")+"   ·   "+(monitor.method.equals("TEST")?t("independent"):name())),
                fact(t("static"),String.join("\n",clues().isEmpty()?List.of(t("none")):clues())),
                fact(t("observed"),monitor.observed()),fact(t("link"),monitor.relation()),
                text(t("hypothesis")),
                actions(primary("guide-next",t(hasSource()?"showSession":"observe"),hasSource()?this::dashboard:this::plan),
                        secondary("guide-history",t("evidence"),()->ui.expert("investigation"))),
                details(t("attempts"),items));
    }

    private Node deeper() {
        boolean example=demo && (!hasSource() || monitor.method.equals("DEMO"));
        var content=new VBox(14,heading(t("deeper")),intro(t(example?"decode":"further")));
        if(example) {
            content.getChildren().addAll(fact(t("sample"),"00 08   |   01   |   11 00   |   04   |   4E 6F 76 61"),
                    text(t("parts")),actions(primary("guide-lab",t("lab"),ui.lab::example),
                    secondary("guide-server",t("scenario"),()->ui.servers.fromProfile(openthedoor.lab.LabService.demo()))));
        }else content.getChildren().add(actions(primary("guide-lab",t("lab"),()->ui.goEasy("lab")),
                secondary("guide-server",t("scenario"),()->ui.goEasy("servers"))));
        content.getChildren().add(link("guide-new-client",t("change"),this::home));
        return content;
    }
    private Node lesson() {
        var box=new VBox(11,heading(t("learn")),intro(t("practice")));
        for(int i=1;i<=7;i++)box.getChildren().add(fact(i+"   "+t("step"+i),t("lesson"+i)));
        box.getChildren().add(actions(primary("guide-demo",t("demo"),this::demo),
                link("guide-skip",t("skip"),this::home)));
        return page(box);
    }
}
