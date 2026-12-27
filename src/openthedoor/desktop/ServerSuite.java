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

import java.util.concurrent.atomic.AtomicBoolean;

final class ServerSuite extends ServerSupport {
    private final ServerTools owner;
    private final Server s;
    private final TableView<Fixture> tests=grid("cases","empty");
    private final Label status=label("","muted");
    private final TextArea details=area("",5,false);
    private final Map<String,Result> results=new HashMap<>();
    private final Button run=btn("run-suite",this::run,"primary");
    private final AtomicBoolean cancel=new AtomicBoolean();
    ServerSuite(ServerTools tools){super(tools.ui);owner=tools;s=tools.current.get();}
    Node view(){
        status.setId("sv-suite-result");
        column(tests,t("name"),170,Fixture::name);
        column(tests,t("initial"),118,f->f.state().isEmpty()?s.initial():f.state());
        column(tests,t("events"),80,f->f.events().size());
        column(tests,t("checks"),90,f->f.checks().size());
        column(tests,t("outcome"),120,f->results.containsKey(f.name())?results.get(f.name()).status():"NOT TESTED");
        column(tests,"µs",90,f->results.containsKey(f.name())?""+results.get(f.name()).micros():"");
        tests.getItems().setAll(s.tests());
        tests.getSelectionModel().selectedItemProperty().addListener((o,a,b)->render());
        tests.getSelectionModel().selectFirst();
        return stack(actions(run,btn("cancelSuite",()->cancel.set(true)),status),
            tests,actions(btn("addCase",()->edit(null)),btn("editCase",()->{if(pick(tests)!=null)edit(pick(tests));}),
            btn("remove",()->{
                if(pick(tests)!=null&&confirm(ui,t("remove"),pick(tests).name(),true))
                    owner.edit.accept(s.withTests(update(s.tests(),tests.getSelectionModel().getSelectedIndex(),null)));
            })),named("comparisons",details));
    }
    private void render(){
        var f=pick(tests);
        if(f==null){details.clear();return;}
        var r=results.get(f.name());
        details.setText(r==null?f.checks().toString():result(r));
    }
    private void run(){
        var db=db();run.setDisable(true);cancel.set(false);status.setText(t("working"));
        ui.async(()->ServerRuntime.test(db,s,cancel::get),report->{
            run.setDisable(false);results.clear();
            report.results().forEach(x->results.put(x.name(),x));
            status.setText(report.status()+"  ·  "+results.values().stream().filter(x->"PASS".equals(x.status())).count()+
                " / "+s.tests().size()+"   "+(report.id()==0?t("draft"):t("stored")));
            tests.refresh();render();
        },()->{run.setDisable(false);status.setText(t("failed"));});
    }
    private void edit(Fixture before){
        var name=input("name",before==null?"":before.name());
        var state=options("initial",s.states(),before==null||before.state().isEmpty()?s.initial():before.state(),Function.identity());
        var vars=area(before==null?"":pairs(before.initial()),2,true);
        var max=input("deadline",before==null?1000:before.maxMillis());
        var events=new ListView<Input>();events.setPrefHeight(105);
        events.setCellFactory(view->new ListCell<>(){
            protected void updateItem(Input value,boolean empty){
                super.updateItem(value,empty);
                setText(empty||value==null?"":value.now()+" ms   "+value.listener()+"  "+value.event()+"  "+value.body().length+" B");
            }
        });
        var checks=new ListView<Expect>();checks.setPrefHeight(105);
        checks.setCellFactory(view->new ListCell<>(){
            protected void updateItem(Expect value,boolean empty){
                super.updateItem(value,empty);setText(empty||value==null?"":t("assert."+value.kind())+"   "+value.key()+"   "+clip(value.value(),100));
            }
        });
        if(before!=null){events.getItems().setAll(before.events());checks.getItems().setAll(before.checks());}
        Consumer<Input> event=in->{
            var fields=new PacketForm(s);
            if(in!=null)fields.load(in);
            int i=in==null?-1:events.getSelectionModel().getSelectedIndex();
            form("eventType",()->{
                var message=fields.packetValue();
                if(i<0)events.getItems().add(message);else events.getItems().set(i,message);
            },note(t("wireInfo")),fields.controls);
        };
        Consumer<Expect> check=x->{
            var kind=options("assertion",ScenarioTests.KINDS,x==null?"TEXT":x.kind(),k->t("assert."+k));
            var key=input("variableKey",x==null?"":x.key());
            var value=area(x==null?"":x.kind().equals("TEXT")?escape(x.value()):x.value(),3,true);
            int i=x==null?-1:checks.getSelectionModel().getSelectedIndex();
            form("assertion",()->{
                var expect=new Expect(kind.getValue(),text(key),kind.getValue().equals("TEXT")?unescape(value.getText()):value.getText());
                if(i<0)checks.getItems().add(expect);else checks.getItems().set(i,expect);
            },kind,named("variableKey",key),named("expected",value),note(t("checkHelp")));
        };
        form("editCase",()->{
            var f=new Fixture(require(text(name)),require(state.getValue()),pairs(vars.getText()),events.getItems(),checks.getItems(),number(max));
            int i=before==null?-1:tests.getSelectionModel().getSelectedIndex();
            var next=s.withTests(update(s.tests(),i,f));
            var problems=ScenarioTests.validate(next);
            if(!problems.isEmpty())throw new IllegalArgumentException(problems.getFirst().detail());
            owner.edit.accept(next);
        },row(8,named("name",name),named("deadline",max)),named("initial",state),named("overrides",vars),
            named("events",events),listActions(events,event),named("checks",checks),listActions(checks,check));
    }
    private <T> Node listActions(ListView<T> list,Consumer<T> editor){
        return actions(btn("addEntry",()->editor.accept(null)),btn("editEntry",()->{
            T x=list.getSelectionModel().getSelectedItem();if(x!=null)editor.accept(x);
        }),btn("remove",()->{
            int i=list.getSelectionModel().getSelectedIndex();if(i>=0)list.getItems().remove(i);
        }),btn("earlier",()->{
            int i=list.getSelectionModel().getSelectedIndex();
            if(i>0){Collections.swap(list.getItems(),i,i-1);list.getSelectionModel().select(i-1);}
        }));
    }
    private static String escape(String text){return text.replace("\\","\\\\").replace("\r","\\r").replace("\n","\\n");}
    private static String unescape(String text){
        var b=new StringBuilder();
        for(int i=0;i<text.length();i++){
            char ch=text.charAt(i);
            if(ch=='\\'&&i+1<text.length())ch=switch(text.charAt(++i)){
                case 'r'->'\r';case 'n'->'\n';case '\\'->'\\';default->throw new IllegalArgumentException("checkHelp");
            };
            b.append(ch);
        }
        return b.toString();
    }
}
