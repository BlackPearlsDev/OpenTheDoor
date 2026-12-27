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

import java.util.concurrent.Callable;

/** Private revisions, suite reports and optional synthetic data. */
final class ServerHistory extends ServerSupport {
    private final ServerTools owner;
    private final Server s;
    private final ServerStore store;
    private final Label status=label("","muted");
    private final TextArea changes=area("",6,false),report=area("",7,false);
    private final ComboBox<Server> left=combo("previous",ServerHistory::title),right=combo("nextVersion",ServerHistory::title);
    private final ComboBox<Run> runs=combo("reports",x->ExplorerControls.date(x.at())+"  v"+x.version()+"  "+x.kind()+"  "+x.status());
    private final TableView<Item> table=grid("data","empty");
    private int offset;
    ServerHistory(ServerTools owner){super(owner.ui);this.owner=owner;s=owner.current.get();store=db();}
    private static String title(Server x){return "v"+x.version()+" · "+x.name()+" · "+x.author();}
    Node view(){
        var formats=choose("exportType","JSON","JSON","ZIP","MD","JAVA");
        var selected=new ListView<Fixture>();selected.setPrefHeight(114);
        selected.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        selected.setCellFactory(view->new ListCell<>(){
            protected void updateItem(Fixture x,boolean empty){super.updateItem(x,empty);setText(empty||x==null?"":x.name());}
        });
        selected.getItems().setAll(s.tests());
        var transfer=stack(note(t("privateNote")),row(7,formats,btn("readFile",this::read),
            btn("saveFile",()->write(formats.getValue(),List.copyOf(selected.getSelectionModel().getSelectedItems())),"primary")),
            named("include",selected),actions(btn("selectAll",()->selected.getSelectionModel().selectAll()),
            btn("clearAll",()->selected.getSelectionModel().clearSelection())));
        var versions=stack(row(7,left,right),actions(btn("diff",this::compare),btn("revert",this::restore)),changes);
        runs.setOnAction(e->{
            var run=runs.getValue();
            if(run==null){report.clear();return;}
            var text=new StringBuilder(run.note());
            for(var row:run.results())text.append("\n").append(result(row)).append("\n");
            report.setText(text.toString());
        });
        var history=stack(row(7,runs,btn("prevPage",()->{offset=Math.max(0,offset-100);reloadRuns();}),
                btn("nextPage",()->{if(runs.getItems().size()==100){offset+=100;reloadRuns();}})),report);
        column(table,t("collection"),145,Item::collection);column(table,t("itemKey"),145,Item::key);
        column(table,t("itemType"),100,Item::type);column(table,t("itemValue"),260,x->clip(x.value(),160));
        var data=stack(note(t("itemHelp")),table,actions(btn("addEntry",()->edit(null)),
            btn("editEntry",()->{if(pick(table)!=null)edit(pick(table));}),btn("remove",this::remove),btn("clearData",this::clear),
            btn("saveData",this::saveData)));
        var accordion=new Accordion(new TitledPane(t("transfer"),transfer),new TitledPane(t("versions"),versions),
                new TitledPane(t("reports"),history),new TitledPane(t("data"),data));
        accordion.setExpandedPane(accordion.getPanes().getFirst());
        ui.async(()->store.versions(s.id()),list->{
            left.getItems().setAll(list);right.getItems().setAll(list);
            right.getSelectionModel().selectFirst();left.getSelectionModel().select(list.size()>1?1:0);
            if(list.isEmpty())status.setText(t("saveHint"));
            else{reloadRuns();reloadItems();}
        });
        return scroll(stack(status,accordion));
    }
    private void reloadRuns(){
        int start=offset;
        ui.async(()->store.history(s.id(),start),list->{runs.getItems().setAll(list);runs.getSelectionModel().selectFirst();});
    }
    private void reloadItems(){ui.async(()->store.items(s.id()),list->table.getItems().setAll(list));}
    private void compare(){
        var a=left.getValue();var b=right.getValue();if(a==null||b==null)return;
        ui.async(()->{
            var text=new StringBuilder();
            for(var x:List.of(a,b))text.append(title(x)).append("   ").append(ExplorerControls.date(store.created(x.id(),x.version())))
                    .append("\n").append(x.description()).append("\n");
            var list=ServerDiff.compare(a,b);
            text.append("Δ ").append(list.size()).append("\n");
            for(var c:list)text.append(c.path()).append("   ").append(c.prior()).append(" → ").append(c.next()).append("\n");
            return text.toString();
        },changes::setText);
    }
    private void restore(){
        var chosen=left.getValue();if(chosen==null||!ui.servers.discard()||
            !confirm(ui,t("revert"),title(chosen)+"\n"+t("newRevision"),false))return;
        ui.async(()->store.restore(s.id(),chosen.version()),x->{if(owner.current.get()==s)owner.open.accept(x);});
    }
    private void read(){
        if(!ui.servers.discard())return;
        var path=file(false,"");if(path==null)return;
        ui.async(()->store.create(ServerFiles.copy(path)),x->{
            if(owner.current.get()==s)owner.open.accept(x);
        },()->status.setText(t("fileError")));
    }
    private void operation(Callable<Boolean> action){
        status.setText(t("working"));
        ui.async(action,ok->{status.setText(t("completed"));reloadItems();},()->status.setText(t("fileError")));
    }
    private void write(String format,List<Fixture> selected){
        if(!confirm(ui,t("saveFile"),t("privateNote")+"\n"+t("cases")+"  "+selected.size(),false))return;
        var path=file(true,switch(format){case "JSON"->"json";case "MD"->"md";default->"zip";});
        if(path!=null)operation(()->{ServerFiles.write(path,format,s.withTests(selected));return true;});
    }
    private void edit(Item item){
        if(item!=null&&item.collection().equals("_runtime")){status.setText(t("reserved"));return;}
        var group=input("collection",item==null?"":item.collection());var key=input("itemKey",item==null?"":item.key());
        group.setEditable(item==null);key.setEditable(item==null);
        var type=choose("itemType",item==null?"STRING":item.type(),"BOOLEAN","INTEGER","STRING","DECIMAL","STRUCT","LIST","BYTES","JSON");
        var value=area(item==null?"":item.value(),5,true);
        form("editEntry",()->{
            var next=new Item(require(text(group)),require(text(key)),type.getValue(),value.getText());
            operation(()->{store.put(s.id(),next);return true;});
        },named("collection",group),named("itemKey",key),type,named("itemValue",value));
    }
    private void remove(){
        var item=pick(table);if(item==null)return;
        if(item.collection().equals("_runtime")){status.setText(t("reserved"));return;}
        if(confirm(ui,t("remove"),item.key(),true))
            operation(()->{store.remove(s.id(),item.collection(),item.key());return true;});
    }
    private void clear(){
        if(owner.running(s.id())){status.setText(t("stopFirst"));return;}
        if(confirm(ui,t("clearData"),t("clearConfirm"),true))operation(()->{store.reset(s.id());return true;});
    }
    private void saveData(){
        if(!confirm(ui,t("saveData"),t("privateNote"),false))return;
        var path=file(true,"json");
        if(path!=null)operation(()->{ServerFiles.data(path,store.items(s.id()));return true;});
    }
}
