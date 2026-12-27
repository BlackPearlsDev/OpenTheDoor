package openthedoor.desktop;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.*;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import openthedoor.lab.*;
import openthedoor.storage.InspectionService.Slice;
import static openthedoor.lab.Protocol.*;
import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.NetworkControls.*;

/** A project draft survives navigation. Private bytes require a fresh selection after leaving. */
final class LabPane extends LabUi {
    private final Deque<Profile> undo=new ArrayDeque<>(),redo=new ArrayDeque<>();
    private Slice incoming;
    private Screen current;
    private Profile draft,saved;
    private Sample sample;
    private String editedJson;
    private int section;

    LabPane(Workspace ui){super(ui);}
    void reset(){deactivate(true);undo.clear();redo.clear();incoming=null;draft=saved=null;editedJson=null;section=0;}
    void deactivate(boolean leaving){
        if(current!=null){
            current.stop.set(true);
            section=current.tabs.getSelectionModel().getSelectedIndex();
            current=null;
        }
        if(leaving)sample=null;
    }
    void example() {
        ui.navigate("lab");
        if(current!=null)current.demo();
    }
    void open(Slice slice){incoming=slice;section=0;ui.navigate("lab");}
    Node view(){
        if(draft==null)draft=LabService.blank();
        current=new Screen();
        return current.view();
    }

    final class Screen {
        final LabService lab=new LabService(ui.store(),ui.project());
        final TabPane tabs=new TabPane();
        final ComboBox<Profile> profiles=combo("profiles",p->p.name()+"  ·  v"+p.version());
        final ComboBox<Sample> samples=combo("samples",s->s.name()+"  ·  "+s.length()+" B");
        final Label feedback=label("","muted"),title=label("","lab-name"),origin=note(""),tips=note("");
        final TextArea json=new TextArea();
        final CheckBox archived=new CheckBox(t("archived"));
        final Button back=btn("undo",()->travel(undo,redo)),forward=btn("redo",()->travel(redo,undo));
        final Button sourceLink=btn("source",this::source);
        final Button cancel=btn("cancelTask",()->this.stop.set(true));
        final LabResults results=new LabResults(ui,()->draft,()->sample,this::load,this::openProfile);
        final LabDesigner designer=new LabDesigner(ui,this);
        final LabTools tools=new LabTools(ui,this);
        final VBox body=new VBox(5);
        final Tab workbench=new Tab(t("workbench"));
        AtomicBoolean stop=new AtomicBoolean();
        boolean updating;
        byte[] source;
        Profile profile(){return draft;}
        Sample sample(){return sample;}
        void select(int n){tabs.getSelectionModel().select(n);}
        void say(String s){feedback.setText(s);feedback.setTooltip(new Tooltip(s));}

        Node view(){
            profiles.setPrefWidth(200);
            samples.setPrefWidth(200);
            title.setMinWidth(64);
            title.setMaxWidth(300);
            feedback.setId("lab-status");
            feedback.setMinWidth(0);
            HBox.setHgrow(feedback,Priority.ALWAYS);
            title.setId("lab-title");
            var manage=btn("manage",this::manage);
            var save=btn("save",this::save,"primary");
            var open=btn("open",()->{
                if(profiles.getValue()!=null&&discard())openProfile(profiles.getValue());
            });
            open.disableProperty().bind(profiles.valueProperty().isNull());
            var toolbar=row(6,title,profiles,open,manage,space(),back,forward,save);
            var read=btn("load",()->{
                if(samples.getValue()!=null)load(samples.getValue());
            });
            read.disableProperty().bind(samples.valueProperty().isNull());
            var pick=row(6,sourceLink,samples,read,btn("clear",()->{
                sample=null;source=null;refresh();say(t("empty"));
                if(tabs.getSelectionModel().getSelectedItem()==workbench)select(0);
            }),btn("files",()->{if(clean())results.files();}));
            tabs.setId("lab-tabs");
            tabs.getStyleClass().add("research");
            tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
            tabs.getTabs().setAll(new Tab(t("guide"),guide()),new Tab(t("designer"),designer.view()),
                    new Tab(t("framing"),tools.framing()),new Tab(t("pipeline"),tools.pipeline()),
                    new Tab(t("encode"),tools.encode()),workbench,new Tab("JSON",expert()));
            tabs.getSelectionModel().selectedItemProperty().addListener((o,b,a)->{
                if(a==workbench)workbench.setContent(scroll(results.view()));
                if(a!=workbench&&b==workbench)reloadSamples();
            });
            VBox.setVgrow(tabs,Priority.ALWAYS);
            tabs.setMinHeight(370);
            body.getChildren().setAll(toolbar,pick,tabs);
            VBox.setVgrow(body,Priority.ALWAYS);
            var root=new VBox(4,body,row(6,feedback,cancel));
            root.setId("lab-screen");
            root.setMinSize(605,485);
            cancel.setDisable(true);
            refresh();
            select(editedJson==null?Math.max(0,section):6);
            reload();
            Slice slice=incoming;
            incoming=null;
            if(slice!=null) {
                record Selected(Sample data,Profile related){}
                job(token->new Selected(lab.selection(slice,token),lab.associated(slice)),selected->{
                    if(selected.related()!=null&&draft!=null&&editedJson==null&&(draft.equals(saved)||undo.isEmpty()&&saved==null))
                        adopt(selected.related());
                    load(selected.data());
                    select(editedJson==null?0:6);
                });
            } else if(sample!=null)load(sample);
            return root;
        }

        private Node guide(){
            origin.setId("lab-origin");
            tips.setId("lab-tips");
            var card=panel(8,label(t("intro"),"section"),note(t("introHelp")),
                    actions(btn("demo",this::demo,"primary"),btn("inspect",()->ui.navigate("inspector")),btn("create",this::create)),
                    origin,tips,actions(btn("testServer",()->{
                        if(editedJson!=null){say(t("applyFirst"));return;}
                        ui.servers.fromProfile(draft);
                    }),note(t("testServerHelp"))));
            var steps=stack(label(t("path"),"section"),
                    row(10,btn("one",()->select(2)),note(t("oneHint"))),
                    row(10,btn("two",()->select(1)),note(t("twoHint"))),
                    row(10,btn("three",()->select(5)),note(t("threeHint"))),
                    note(t("limits")));
            var more=new TitledPane(t("glossary"),note(t("glossaryHelp")));
            more.setExpanded(false);
            return scroll(stack(card,steps,more));
        }
        private Node expert(){
            json.setId("lab-json");
            json.getStyleClass().add("mono");
            json.setAccessibleText(t("expert"));
            json.textProperty().addListener((o,a,b)->{
                if(!updating){editedJson=b;lockEditor(true);say(t("applyFirst"));}
            });
            VBox.setVgrow(json,Priority.ALWAYS);
            return stack(note(t("expert")),json,actions(btn("parse",()->{
                var raw=json.getText();
                var expected=draft;
                job(token->{
                    var parsed=ProfileJson.parse(raw);
                    if(!parsed.id().equals(expected.id())||parsed.version()!=expected.version())
                        throw new IllegalArgumentException("IDENTITY");
                    return parsed;
                },p->{editedJson=null;change(p);});
            },"primary"),btn("revert",()->{editedJson=null;sync();say(t("restored"));})));
        }

        @FunctionalInterface interface Job<T>{T run(BooleanSupplier cancel)throws Exception;}
        <T> void job(Job<T> work,Consumer<T> done){
            if(current!=this)return;
            var token=stop=new AtomicBoolean();
            body.setDisable(true);cancel.setDisable(false);say(ui.t("workingLocal"));
            record Answer<V>(V value,String error){}
            ui.async(()->{
                try{return new Answer<T>(work.run(token::get),null);}
                catch(Exception e){return new Answer<T>(null,diagnostic(e));}
            },answer->{
                if(current!=this||stop!=token)return;
                body.setDisable(false);cancel.setDisable(true);
                if(token.get()||answer.error()!=null){say(token.get()?t("cancelled"):answer.error());return;}
                say(t("ready"));done.accept(answer.value());
            },()->{
                if(current!=this||stop!=token)return;
                body.setDisable(false);cancel.setDisable(true);say(t("failed"));
            });
        }
        void progress(BooleanSupplier token,int n,int total){
            javafx.application.Platform.runLater(()->{
                if(current==this&&body.isDisable()&&!token.getAsBoolean())say(t("reading")+" "+n+" / "+total);
            });
        }
        private void reload(){
            var wanted=archived.isSelected();
            ui.async(()->lab.db.profiles(wanted),list->{
                if(current!=this||wanted!=archived.isSelected())return;
                profiles.getItems().setAll(list);
                profiles.setValue(list.stream().filter(p->p.id().equals(draft.id())).findFirst().orElse(list.isEmpty()?null:list.getFirst()));
            });
            reloadSamples();
        }
        void reloadSamples(){
            String id=draft.id();
            samples.getItems().clear();samples.setValue(null);
            if(saved==null)return;
            ui.async(()->lab.db.samples(id),list->{
                if(current!=this||!draft.id().equals(id))return;
                samples.getItems().setAll(list);
                if(!list.isEmpty())samples.setValue(list.stream().filter(s->sample!=null&&s.id()==sample.id()).findFirst().orElse(list.getFirst()));
            });
        }
        private void lockEditor(boolean locked){
            for(int i=0;i<6;i++)tabs.getTabs().get(i).setDisable(locked);
        }
        private void sync(){
            updating=true;
            lockEditor(editedJson!=null);
            json.setText(editedJson==null?ProfileJson.draft(draft):editedJson);
            json.positionCaret(0);
            updating=false;
        }
        private void refresh(){
            title.setText(draft.name()+"  ·  v"+draft.version()+(draft.equals(saved)?"":" *"));
            title.setTooltip(new Tooltip(title.getText()));
            origin.setText(sample==null?t("empty"):sample.name()+"  ·  "+sample.length()+" B  ·  "+t(sample.integrity()));
            sourceLink.setDisable(sample==null||sample.anchor()==null);
            if(sample==null)tips.setText("");
            back.setDisable(undo.isEmpty());forward.setDisable(redo.isEmpty());
            sync();designer.refresh();tools.refresh();
        }
        private boolean discard(){
            return editedJson==null&&(draft.equals(saved)||saved==null&&undo.isEmpty())||
                confirm(ui,t("replace"),t("discard"),true);
        }
        boolean clean(){
            if(editedJson==null)return true;
            say(t("applyFirst"));select(6);return false;
        }
        void change(Profile next){
            if(!clean())return;
            if(ProfileJson.draft(next).length()>1048576){say(t("JSON_SIZE"));return;}
            if(!next.equals(draft)){
                undo.push(draft);if(undo.size()>60)undo.removeLast();
                redo.clear();draft=next;
            }
            refresh();if(tabs.getSelectionModel().getSelectedItem()==workbench)select(1);preview();
        }
        private void travel(Deque<Profile> from,Deque<Profile> to){
            if(!clean()||from.isEmpty())return;
            to.push(draft);draft=from.pop();refresh();if(tabs.getSelectionModel().getSelectedItem()==workbench)select(1);preview();
        }
        void edit(List<Message> messages,Framing framing,List<Step> pipeline){
            var p=draft;
            change(new Profile(p.format(),p.id(),p.name(),p.description(),p.author(),p.version(),p.transport(),framing,messages,pipeline));
        }

        private void adopt(Profile p){
            draft=saved=p;undo.clear();redo.clear();editedJson=null;
            designer.reset();refresh();reload();
            if(tabs.getSelectionModel().getSelectedItem()==workbench)workbench.setContent(scroll(results.view()));
        }
        private void openProfile(Profile p){
            if(p==null)return;
            if(sample!=null&&sample.id()>0&&!draft.id().equals(p.id())){sample=null;source=null;}
            adopt(p);select(1);preview();
        }
        private void create(){
            if(!discard())return;
            draft=LabService.blank();saved=null;undo.clear();redo.clear();editedJson=null;
            designer.reset();refresh();reloadSamples();select(1);preview();
        }
        private void save(){
            if(!clean())return;
            Profile p=draft;
            job(token->lab.db.save(p),s->{adopt(s);say(t("saved")+"  ·  v"+s.version());preview();});
            cancel.setDisable(true);
        }
        private void demo(){
            if(!discard())return;
            record Demo(Profile p,Sample s){}
            job(token->{
                var profile=lab.installDemo();
                return new Demo(profile,lab.db.samples(profile.id()).getFirst());
            },d->{adopt(d.p());load(d.s());select(1);});
            cancel.setDisable(true);
        }
        void load(Sample s){
            if(s==null)return;
            sample=null;source=null;refresh();
            record Input(byte[] bytes,List<String> hints){}
            job(token->{
                byte[] bytes=lab.bytes(s,token);
                if(!LabTools.inspectable(s))return new Input(bytes,List.of());
                var hints=LabPipeline.inspect(bytes,token).stream().filter(stage->stage.status().equals("SUCCESS"))
                        .map(stage->stage.step().kind()).toList();
                return new Input(bytes,hints);
            },input->{
                sample=s;source=input.bytes();refresh();
                tips.setText(!LabTools.inspectable(s)?t("OPAQUE"):input.hints().isEmpty()?t("noFormat"):t("detected")+"  ·  "+String.join(" / ",input.hints()));
                if(tabs.getSelectionModel().getSelectedItem()==workbench)select(1);
                preview();
            });
        }
        void preview(){
            Profile p=draft;
            String message=designer.forced();
            var bytes=source;
            var s=sample;
            if(bytes==null||s==null){
                job(token->{ProfileJson.validate(p);return true;},ok->say(t("validDraft")));
                return;
            }
            job(token->LabService.decode(p,message,s.direction(),bytes,s.integrity(),token),designer::show);
        }
        private void source(){
            Sample selected=sample;
            if(selected==null||selected.anchor()==null)return;
            job(token->lab.bytes(selected,token),bytes->ui.inspector.open(selected.anchor().range()));
        }
        private void manage(){
            var name=input("name",draft.name());var author=input("author",draft.author());
            var detail=new TextArea(draft.description());detail.setPrefRowCount(2);var transport=input("transport",draft.transport());
            Runnable edit=()->{
                if(text(name).isEmpty()||text(name).length()>128||text(author).length()>128||detail.getLength()>8192||
                   text(transport).isEmpty()||text(transport).length()>128)throw new IllegalArgumentException("NAME");
                change(new Profile(draft.format(),draft.id(),text(name),detail.getText(),text(author),draft.version(),
                        text(transport),draft.framing(),draft.messages(),draft.pipeline()));
            };
            var box=stack(row(6,named("name",name),named("author",author)),
                    row(6,named("description",detail),named("transport",transport)));
            var actions=stack();
            var dialog=dialog(ui,t("manage"),"lab-manageDialog",stack(box,actions),610);
            var pane=dialog.getDialogPane();
            pane.getButtonTypes().add(new ButtonType(ui.t("cancel"),ButtonBar.ButtonData.CANCEL_CLOSE));
            var warning=note("");
            Runnable done=()->{try{edit.run();dialog.close();}catch(IllegalArgumentException ex){warning.setText(diagnostic(ex));}};
            var duplicate=btn("duplicate",()->{
                dialog.close();
                if(!clean())return;
                draft=draft.identity(UUID.randomUUID().toString(),clip(draft.name(),110)+" "+t("copy"));saved=null;
                undo.clear();redo.clear();refresh();reloadSamples();select(1);say(t("copyHelp"));
            });
            var archive=btn(archived.isSelected()?"restore":"archive",()->{dialog.close();retire(false);});
            var remove=btn("delete",()->{dialog.close();retire(true);},"danger");
            archive.setDisable(saved==null||profiles.getItems().stream().noneMatch(p->p.id().equals(saved.id())));remove.setDisable(saved==null);
            archived.setOnAction(e->{dialog.close();reload();});
            var create=btn("new",()->{dialog.close();create();});
            actions.getChildren().addAll(warning,actions(btn("rename",done,"primary"),duplicate,create),
                    note(t("manageHint")),actions(archive,remove,archived));
            dialog.show();
        }
        private void retire(boolean delete){
            Profile p=saved;
            if(p==null)return;
            boolean hide=!archived.isSelected();
            if(!confirm(ui,t(delete?"delete":hide?"archive":"restore"),p.name()+"\n"+t(delete?"removeHint":"archiveHint"),delete))return;
            job(token->{
                if(delete)lab.db.delete(p.id());else lab.db.archive(p.id(),hide);
                return true;
            },ignored->{sample=null;source=null;draft=LabService.blank();saved=null;editedJson=null;
                undo.clear();redo.clear();designer.reset();refresh();reload();select(0);});
            cancel.setDisable(true);
        }
    }
}
