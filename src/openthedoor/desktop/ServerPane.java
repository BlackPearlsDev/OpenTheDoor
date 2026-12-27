package openthedoor.desktop;

import java.util.*;
import java.util.function.*;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import openthedoor.lab.Protocol.*;
import openthedoor.scenario.*;
import static openthedoor.scenario.Scenario.*;
import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.NetworkControls.*;

import javafx.animation.PauseTransition;
import javafx.util.Duration;
import openthedoor.storage.*;

/** One project draft shared by the graph, wizard, simulator and version manager. */
final class ServerPane extends ServerUi {
    final ServerTools tools;
    final ServerForms forms;
    private final Deque<Server> undo=new ArrayDeque<>(),redo=new ArrayDeque<>();
    private final PauseTransition validation=new PauseTransition(Duration.millis(350));
    private Server draft,saved;
    private Screen current;
    private String flowId="",section="graph";
    private boolean changed,saving;
    private int validationId;

    ServerPane(Workspace ui){
        super(ui);
        tools=new ServerTools(ui);
        forms=new ServerForms(ui,this);
    }
    void reset(){
        validation.stop();validationId++;
        current=null;draft=saved=null;changed=saving=false;
        undo.clear();redo.clear();tools.reset();section="graph";flowId="";
    }
    Server server(){return draft;}
    Flow flow(){
        return draft.flows().stream().filter(f->f.id().equals(flowId)).findFirst()
                .orElse(draft.flows().isEmpty()?null:draft.flows().getFirst());
    }
    ServerStore store(){return new ServerStore(ui.store(),ui.project());}
    void say(String text){
        if(current==null)return;
        current.status.setText(text);current.status.setTooltip(new Tooltip(text));
    }
    boolean discard(){
        return !saving&&(!changed||confirm(ui,t("replace"),t("discard"),true));
    }
    void fromProfile(Profile profile){
        if(!discard())return;
        ui.async(()->ScenarioKit.fromProfile(profile),s->{
            current=null;adopt(s,false);ui.navigate("servers");say(t("profileHint"));
        },()->ui.log(t("profileError")));
    }
    private void adopt(Server s,boolean stored){
        undo.clear();redo.clear();
        draft=s;saved=stored?s:null;changed=!stored;
        flowId="";section="graph";
        if(current!=null){
            current.graph.clear();current.select("graph");current.update();current.load();
        }
    }
    void create(Server s,boolean simulate){
        adopt(s,false);
        if(simulate)current.select("simulator");
    }
    void edit(Server next){
        if(next.equals(draft))return;
        undo.push(draft);
        if(undo.size()>50)undo.removeLast();
        redo.clear();replace(next);
    }
    void replaceFlow(Flow before,Flow after){
        flowId=after==null?"":after.id();
        edit(flows(draft,update(draft.flows(),before==null?-1:draft.flows().indexOf(before),after)));
    }
    void travel(boolean back){
        var from=back?undo:redo;
        if(from.isEmpty())return;
        (back?redo:undo).push(draft);
        replace(from.pop().version(draft.version()));
    }
    private void replace(Server next){
        draft=next;changed=!next.equals(saved);
        current.update();
    }
    void focus(String flow,String node){
        flowId=flow;
        current.graph.focus(node);
    }
    void selectTab(String key){current.select(key);}
    void showGraph(String flow,String node){
        focus(flow,node);current.select("graph");
    }
    Node view(){
        if(draft==null) {
            draft=ScenarioKit.template("PING_PONG");
            section="start";
        }
        current=new Screen();
        return current.view();
    }
    private final class Screen {
        final ServerGraph graph=new ServerGraph(ui,ServerPane.this);
        final Label title=label("","sv-title"),status=label("","muted");
        final TabPane tabs=new TabPane();
        final ComboBox<Problem> issues=combo("issues",p->p.severity()+" · "+t("issue."+p.code())+
                "  "+p.flow()+" "+p.node()+"  "+p.detail());
        final ComboBox<Server> library=combo("library",s->s.name()+"  ·  v"+s.version()+"  /  "+s.id().substring(0,8));
        final CheckBox archived=new CheckBox(t("archived"));
        final Map<String,Supplier<Node>> pages=new LinkedHashMap<>();
        final Button save=btn("save",this::save,"primary");
        final Button open=btn("open",this::open);
        final Button archive=btn("archive",()->manage(false));
        final Button delete=btn("delete",()->manage(true),"danger");
        final Button back=btn("undo",()->travel(true));
        final Button forward=btn("redo",()->travel(false));
        final Button lamp=btn("validate",this::validate);

        Node view(){
            tools.bind(()->draft,ServerPane.this::edit,s->adopt(s,true),ServerPane.this::focus);
            pages.put("start",forms::wizard);
            pages.put("graph",graph::view);
            pages.put("settings",forms::settings);
            pages.put("states",forms::stateView);
            pages.put("simulator",tools::simulator);
            pages.put("tests",tools::tests);
            pages.put("live",tools::live);
            pages.put("files",tools::files);
            tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
            tabs.setId("sv-tabs");tabs.getStyleClass().add("research");
            pages.keySet().forEach(k->{var tab=new Tab(t(k));tab.setId("sv-tab-"+k);tabs.getTabs().add(tab);});
            tabs.setMinHeight(288);VBox.setVgrow(tabs,Priority.ALWAYS);
            select(section);
            tabs.getSelectionModel().selectedItemProperty().addListener((o,a,b)->{
                if(current!=this||b==null)return;
                if(a!=null)a.setContent(null);
                section=b.getId().substring(7);
                refresh();
            });
            library.setPrefWidth(200);library.setMaxWidth(340);
            archived.setOnAction(e->load());
            title.setMinWidth(60);title.setMaxWidth(325);title.setId("sv-title");
            status.setId("sv-status");status.setMinWidth(0);status.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(status,Priority.ALWAYS);
            issues.setVisible(false);issues.managedProperty().bind(issues.visibleProperty());
            var go=btn("go",()->{
                Problem p=issues.getValue();
                if(p!=null){
                    if(!p.flow().isBlank())showGraph(p.flow(),p.node());
                    else select(Set.of("VARIABLE","TYPE","STATE").contains(p.code())?"states":"settings");
                    say(t("issue."+p.code())+"  "+p.detail());
                }
            });
            go.visibleProperty().bind(issues.visibleProperty());go.managedProperty().bind(go.visibleProperty());
            var body=new VBox(5,row(6,title,space(),btn("new",()->{
                        if(section.equals("start"))refresh();else select("start");
                        var field=(TextField)tabs.getSelectionModel().getSelectedItem().getContent().lookup("#sv-name");
                        if(field!=null){field.requestFocus();field.selectAll();}
                    }),back,forward,lamp,save),
                    tabs,row(6,issues,go,status));
            body.setId("sv-screen");body.setMinHeight(370);
            update();load();
            return body;
        }
        void select(String key){tabs.getSelectionModel().select(new ArrayList<>(pages.keySet()).indexOf(key));}
        void refresh(){
            var tab=tabs.getSelectionModel().getSelectedItem();
            if(section.equals("graph")&&tab.getContent()!=null){graph.refresh();return;}
            Node page=pages.get(section).get();
            if(section.equals("start")||section.equals("settings")){
                var manager=row(7,library,archived,open,archive,delete);
                page=new VBox(8,manager,page);VBox.setVgrow(((VBox)page).getChildren().getLast(),Priority.ALWAYS);
            }
            tab.setContent(page);
        }
        void update(){
            if(current!=this)return;
            title.setText(draft.name()+"  ·  "+(saved==null?t("draft"):"v"+draft.version())+(changed?" *":""));
            title.setTooltip(new Tooltip(title.getText()));
            back.setDisable(undo.isEmpty());forward.setDisable(redo.isEmpty());save.setDisable(saving);
            say(saved==null||changed?t("unsaved"):t("saved"));
            issues.setVisible(false);lamp.setText(t("validate"));
            lamp.getStyleClass().removeAll("sv-good","sv-bad");
            refresh();
            validation.stop();
            validation.setOnFinished(e->validate());
            validation.playFromStart();
        }
        void validate(){
            validation.stop();
            int ticket=++validationId;
            Server expected=draft;
            ui.async(()->ScenarioEngine.validate(expected),problems->{
                if(current!=this||draft!=expected||ticket!=validationId)return;
                boolean error=problems.stream().anyMatch(p->p.severity().equals("ERROR"));
                lamp.setText(t(error?"invalid":"valid"));
                lamp.getStyleClass().removeAll("sv-good","sv-bad");
                lamp.getStyleClass().add(error?"sv-bad":"sv-good");
                issues.getItems().setAll(problems.stream().filter(p->!p.severity().equals("INFORMATION")).toList());
                issues.setVisible(!issues.getItems().isEmpty());
                issues.getSelectionModel().selectFirst();
                graph.errors(problems);
            },()->{if(current==this&&draft==expected)say(t("failed"));});
        }
        void save(){
            if(saving)return;
            var expected=draft;var db=store();saving=true;save.setDisable(true);
            ui.async(()->db.save(expected),s->{
                saving=false;
                if(draft.id().equals(expected.id())){
                    saved=s;
                    draft=draft==expected?s:draft.version(s.version());
                    changed=!draft.equals(saved);
                }
                current.update();current.load();
            },()->{saving=false;current.save.setDisable(false);say(t("saveError"));});
        }
        void load(){
            boolean hidden=archived.isSelected();
            archive.setText(t(hidden?"restore":"archive"));
            var db=store();
            ui.async(()->db.servers(hidden),results->{
                if(current!=this||hidden!=archived.isSelected())return;
                library.getItems().setAll(results);
                library.setValue(results.stream().filter(s->s.id().equals(draft.id())).findFirst()
                        .orElse(results.isEmpty()?null:results.getFirst()));
                open.setDisable(hidden||results.isEmpty());
                archive.setDisable(results.isEmpty());delete.setDisable(results.isEmpty());
            });
        }
        void open(){if(library.getValue()!=null&&discard())adopt(library.getValue(),true);}
        void manage(boolean remove){
            Server s=library.getValue();
            if(s==null||saving)return;
            if(tools.running(s.id())){say(t("stopFirst"));return;}
            boolean hide=!archived.isSelected();
            boolean same=s.id().equals(draft.id());
            if(same&&!discard())return;
            if(!confirm(ui,t(remove?"delete":hide?"archive":"restore"),s.name()+"  ·  "+(remove?t("permanent"):t("confirm")),remove))return;
            var db=store();
            ui.async(()->{
                if(remove)db.delete(s.id());else db.archive(s.id(),hide);
                return true;
            },ignored->{
                if(same&&draft.id().equals(s.id())){
                    adopt(ScenarioKit.template("PING_PONG"),false);changed=false;current.select("start");
                }
                current.load();
            });
        }
    }
}
