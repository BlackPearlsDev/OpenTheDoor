package openthedoor.desktop;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;
import java.nio.file.*;
import javafx.animation.*;
import javafx.util.Duration;
import javafx.stage.FileChooser;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import openthedoor.storage.*;
import openthedoor.storage.InspectionService.*;
import openthedoor.storage.InspectionBook.*;
import openthedoor.storage.InspectionSearch.*;
import openthedoor.inspection.binary.BinaryTools.*;
import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.NetworkControls.*;

/** No private data is loaded into these windows until the source has been revealed. */
final class InspectionActions {
    private final Workspace ui;
    private final InspectionService service;
    private final InspectionBook book;
    private final ResourceBundle texts;
    private final Supplier<Slice> selection;
    private final Consumer<Slice> open;
    private Anchor left;

    private InspectionActions(Workspace ui,InspectionService service,Supplier<Slice> selection,Consumer<Slice> open){
        this.ui=ui;this.service=service;book=new InspectionBook(service);
        this.selection=selection;this.open=open;
        texts=ResourceBundle.getBundle("openthedoor.desktop.messagesActions",ui.french()?Locale.FRENCH:Locale.ROOT,
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
    }
    static Node bar(Workspace ui,InspectionService service,Supplier<Slice> selection,Consumer<Slice> open){
        return new InspectionActions(ui,service,selection,open).buttons();
    }
    private Node buttons(){
        return actions(btn("understand",()->use(ui.lab::open)),btn("search",()->use(this::search)),btn("compare",()->use(this::compare)),
                btn("profile",()->use(this::explore)),btn("notes",this::notes),btn("groups",this::groups),btn("export",this::export));
    }
    private String t(String key){return texts.containsKey(key)?texts.getString(key):key;}
    private Button btn(String code,Runnable run){
        var b=button(t(code),run,"compact");b.setId("pi-"+code);return b;
    }
    private ComboBox<String> choices(String name,String... keys){
        var c=new ComboBox<String>();c.setId("pi-"+name);
        c.setConverter(display(this::t));c.getItems().addAll(keys);c.getSelectionModel().selectFirst();return c;
    }
    private static <T> ListView<T> list(String id,Function<T,String> show){
        var rows=new ListView<T>();rows.setId("pi-"+id);rows.setPrefHeight(145);
        rows.setCellFactory(view->new ListCell<>(){
            @Override protected void updateItem(T item,boolean empty){
                super.updateItem(item,empty);
                setText(item==null||empty?null:show.apply(item));
            }
        });
        return rows;
    }
    private String ref(Slice s){
        if(s==null)return t("select");
        String id=s.source().id();
        return (s.source().capture()?t("file"):t("listener"))+" "+id.substring(0,Math.min(8,id.length()))
            +"   ·   "+t("flow")+" "+s.flow()+(s.reverse()?"  ←  ":"  →  ")+(s.stream()?t("stream"):"#"+s.seq())
            +"   @"+s.offset()+"  +"+s.length();
    }
    private void use(Consumer<Slice> run){
        var s=selection.get();
        if(s==null){new Panel("selectTitle",470,note(t("select"))).show();return;}
        run.accept(s);
    }

    private final class Panel {
        final Dialog<ButtonType> window;
        final Label info=note("");
        final VBox body=new VBox(9);
        final AtomicBoolean cancel=new AtomicBoolean();
        boolean busy;
        Panel(String name,int width,Node... nodes){
            body.getChildren().addAll(nodes);
            window=dialog(ui,t(name),"pi-"+name+"Dialog",new VBox(7,body,info),width);
            info.setId("pi-actionInfo");
            window.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
            ((Button)window.getDialogPane().lookupButton(ButtonType.CLOSE)).setText(t("close"));
            window.setOnHidden(ev->cancel.set(true));
        }
        void show(Node... content){
            body.getChildren().addAll(content);window.show();
        }
        <T> void run(Callable<T> work,Consumer<T> success){
            if(busy)return;
            busy=true;cancel.set(false);
            info.setText(t("working"));
            ui.async(work,value->{
                busy=false;if(!window.isShowing())return;
                info.setText(t("done"));success.accept(value);
            },()->{
                busy=false;
                info.setText(t(cancel.get()?"cancelled":"failed"));
            });
        }
        void jump(Anchor ref){
            if(ref==null)return;
            run(()->book.verify(ref,cancel::get),value->{window.close();open.accept(ref.range());});
        }
        void save(String suffix,Callable<byte[]> bytes){
            var picker=new FileChooser();
            picker.setInitialFileName("OpenTheDoor-"+System.currentTimeMillis()+"."+suffix);
            var file=picker.showSaveDialog(window.getDialogPane().getScene().getWindow());
            if(file!=null&&file.exists()){info.setText(t("newOnly"));return;}
            if(file!=null)run(()->Files.write(file.toPath(),bytes.call(),StandardOpenOption.CREATE_NEW),v->info.setText(t("saved")));
        }
    }

    private void explore(Slice s){
        var p=new Panel("profile",590);
        var stats=note("");
        stats.setId("pi-stats");
        p.show(note(ref(s)),stats,note(t("unknownHelp")),btn("groups",()->{p.window.close();groups();}));
        p.run(()->{
            byte[] data=service.bytes(s,p.cancel::get);
            var analysis=openthedoor.inspection.binary.BinaryTools.analyze(List.of(data));
            var d=openthedoor.inspection.binary.BinaryTools.decode(data,"AUTO");
            return t("detection")+"    "+d.format()+"  ·  "+d.status()+"\n"+
                t("printable")+"    "+String.format(Locale.ROOT,"%.1f %%",100*analysis.printable())+"\n"+
                t("entropy")+"    "+String.format(Locale.ROOT,"%.3f / 8",analysis.entropy())+"\n"+
                t("hints")+"    "+String.join(" · ",analysis.hints());
        },stats::setText);
    }
    private void export(){
        var s=selection.get();
        var p=new Panel("export",520);
        var share=btn("codex",()->{p.window.close();ui.projects.codex();});
        var raw=btn("raw",()->{
            if(s!=null && confirm(ui,t("raw"),t("privateWarning"),true))p.save("bin",()->service.bytes(s,p.cancel::get));
        });
        raw.setDisable(s==null);
        p.show(note(t("share")),share,note(ref(s)),note(t("privateWarning")),raw);
    }

    private static long number(String value,long fallback){return value.isBlank()?fallback:Long.parseLong(value.strip());}
    private void search(Slice s){
        var p=new Panel("search",755);
        var mode=choices("scope","session","oneFlow","stream");
        if(s.stream())mode.setValue("stream");
        var dir=choices("dir","both","forward","reverse");
        if(s.stream())dir.setValue(s.reverse()?"reverse":"forward");
        var kind=choices("pattern","TEXT","HEX","BASE64","BITS","REGEX","INT8","UINT8","UINT16_BE","UINT16_LE",
                "INT16_BE","INT16_LE","UINT32_BE","UINT32_LE","INT32_BE","INT32_LE","UINT64_BE","UINT64_LE",
                "INT64_LE","INT64_BE","FLOAT32_LE","FLOAT32_BE","FLOAT64_LE","FLOAT64_BE");
        var query=field("pi-query","",t("query"));query.setPrefColumnCount(20);
        var min=field("pi-min","",t("min"));var max=field("pi-max","",t("max"));
        var from=field("pi-from","",t("from"));var to=field("pi-to","",t("until"));
        var transport=field("pi-transport","",t("transport"));var protocol=field("pi-protocol","",t("protocol"));
        var format=field("pi-format","",t("format"));var state=field("pi-state","",t("state"));
        var filters=new VBox(6,row(8,transport,protocol,format),row(8,min,max,from,to));
        var advanced=new TitledPane(t("filters"),new VBox(6,filters,state,note(t("scopeHelp"))));advanced.setExpanded(false);
        var rows=list("matches",(Match m)->ref(m.range())+"    "+m.context());
        var progress=new AtomicLong();
        var timer=new Timeline(new KeyFrame(Duration.millis(200),e->{
            if(p.busy)p.info.setText(t("working")+"   "+progress.get());
        }));
        timer.setCycleCount(Timeline.INDEFINITE);
        p.window.setOnHidden(e->{p.cancel.set(true);timer.stop();});
        mode.setOnAction(e->filters.setDisable(mode.getValue().equals("stream")));
        filters.setDisable(s.stream());
        var start=btn("find",()->{
            if(p.busy)return;
            rows.getItems().clear();
            String type=kind.getValue(),pattern=query.getText(),scope=mode.getValue();
            Boolean reverse=dir.getValue().equals("both")?null:dir.getValue().equals("reverse");
            long flow=scope.equals("session")?0:s.flow();
            String tr=transport.getText().strip(),pr=protocol.getText().strip(),fmt=format.getText().strip(),st=state.getText().strip();
            String a=min.getText(),b=max.getText(),c=from.getText(),d=to.getText();
            boolean stream=scope.equals("stream");
            if((!scope.equals("session")&&flow==0)||(stream&&reverse==null)){p.info.setText(t("needFlow"));return;}
            progress.set(0);timer.play();
            p.run(()->{
                var engine=new InspectionSearch(service,type,pattern,500);
                if(stream)return engine.stream(s.source(),flow,reverse,st,p.cancel::get,progress::set);
                var f=new Filter(flow,reverse,tr,pr,fmt,st,number(a,0),number(b,Long.MAX_VALUE),number(c,Long.MIN_VALUE),number(d,Long.MAX_VALUE));
                return engine.packets(s.source(),f,p.cancel::get,progress::set);
            },result->{
                timer.stop();rows.getItems().setAll(result.matches());
                p.info.setText(result.matches().size()+" "+t("hits")+"   ·   "+result.inspected()+" "+t(stream?"bytes":"events")
                        +"   ·   "+t("absent")+" "+result.unavailable()+(result.limited()?"   ·   "+t("limit"):""));
            });
        });
        var jump=btn("jump",()->{
            Match hit=rows.getSelectionModel().getSelectedItem();
            if(hit!=null){p.window.close();open.accept(hit.range());}
        });
        rows.setOnMouseClicked(e->{if(e.getClickCount()==2)jump.fire();});
        query.setOnAction(e->start.fire());
        p.show(note(ref(s)),actions(mode,dir,kind),row(6,query,start,btn("cancel",()->p.cancel.set(true))),
                advanced,rows,jump);
    }
    private void notes(){
        var p=new Panel("notes",670);
        var s=selection.get();
        var text=new TextArea();text.setId("pi-description");text.setPrefRowCount(3);text.setWrapText(true);
        var author=field("pi-author",t("local"),t("author"));
        var kind=choices("kind",InspectionBook.KINDS.toArray(String[]::new));
        var state=choices("verdict",Inquiries.STATES.toArray(String[]::new));
        var rows=list("notesList",(Note n)->"#"+n.id()+"   "+t(n.kind())+"   ·   "+t(n.state())+"   "+ref(n.anchor().range()));
        var details=note("");
        rows.getSelectionModel().selectedItemProperty().addListener((o,b,n)->details.setText(n==null?"":n.author()+
                "  ·  "+ProjectsPane.date(n.created())+"  ·  "+t("inquiry")+" #"+n.inquiry()+"\n"+n.note()));
        var add=btn("saveNote",()->{
            String desc=text.getText(),k=kind.getValue(),who=author.getText(),v=state.getValue();
            if(s!=null)p.run(()->{book.annotate(s,k,who,desc,v);return book.notes();},result->{
                rows.getItems().setAll(result);rows.getSelectionModel().selectFirst();text.clear();
            });
        });
        add.setDisable(s==null);
        p.show(note(ref(s)),actions(kind,state,author),text,add,note(t("linked")),rows,details,btn("jump",()->{
            var n=rows.getSelectionModel().getSelectedItem();if(n!=null)p.jump(n.anchor());
        }));
        p.run(book::notes,result->rows.getItems().setAll(result));
    }
    private record Members(List<Group> groups,List<Anchor> rows){}
    private void groups(){
        var p=new Panel("groups",690);
        var s=selection.get();
        var group=new ComboBox<Group>();group.setId("pi-group");group.setMaxWidth(Double.MAX_VALUE);
        group.setConverter(display(g->g.name()+"  ·  "+g.count()));
        var title=field("pi-title","",t("title"));var hypothesis=field("pi-hypothesis","",t("hypothesis"));
        var rows=list("members",(Anchor a)->ref(a.range()));
        var result=note("");
        class Editor{
            boolean setting;
            long id(){return group.getValue()==null?0:group.getValue().id();}
            void reload(Callable<Long> job){
                if(p.busy)return;
                group.setDisable(true);
                p.run(()->{
                    long id=job.call();
                    return Map.entry(id,new Members(book.groups(),book.members(id)));
                },value->{
                    setting=true;
                    group.getItems().setAll(value.getValue().groups());
                    group.setValue(group.getItems().stream().filter(g->g.id()==value.getKey()).findFirst().orElse(null));
                    rows.getItems().setAll(value.getValue().rows());
                    var g=group.getValue();
                    title.setText(g==null?"":g.name());hypothesis.setText(g==null?"":g.hypothesis());
                    setting=false;result.setText("");group.setDisable(false);
                });
            }
            void save(boolean create){
                long id=create?0:id();
                String name=title.getText(),text=hypothesis.getText();
                reload(()->book.group(id,name,text));
            }
            void add(boolean peers){
                long id=id();
                if(id==0||s==null){p.info.setText(t("selectGroup"));return;}
                reload(()->{
                    var ranges=new ArrayList<Slice>();ranges.add(s);
                    if(peers){
                        var e=service.entry(s.source(),s.seq());
                        for(var other:service.page(s.source(),s.flow(),0,32)){
                            if(other.available() && other.seq()!=s.seq() && other.reverse()==s.reverse()
                                    && e.size()==other.size()&&e.kind().equals(other.kind()))
                                ranges.add(new Slice(s.source(),other.seq(),s.flow(),s.reverse(),false,s.offset(),s.length()));
                        }
                    }
                    book.add(id,ranges,p.cancel::get);return id;
                });
            }
        }
        var editor=new Editor();
        group.setOnAction(e->{if(!editor.setting){long id=editor.id();editor.reload(()->id);}});
        p.info.textProperty().addListener((o,b,n)->{if(!p.busy)group.setDisable(false);});
        var add=btn("add",()->editor.add(false));add.setDisable(s==null);
        var peers=btn("peers",()->editor.add(true));peers.setDisable(s==null||s.stream()||s.flow()==0);
        var remove=btn("remove",()->{
            long id=editor.id();var a=rows.getSelectionModel().getSelectedItem();
            if(a!=null)editor.reload(()->{book.remove(id,a);return id;});
        });
        var analyze=btn("statistics",()->{
            long id=editor.id();if(id==0){p.info.setText(t("selectGroup"));return;}
            p.run(()->book.analyze(id,p.cancel::get),v->result.setText(t("prefix")+" "+v.prefix()+"  ·  "+t("suffix")+" "+
                v.suffix()+"  ·  "+t("sizes")+" "+v.sizes()+"\n"+t("constants")+" "+spans(v.constants())+"\n"+
                t("variables")+" "+spans(v.variables())+"\n"+t("hints")+" "+String.join(" · ",v.hints())));
        });
        p.show(note(ref(s)),group,row(8,title,hypothesis),actions(btn("create",()->editor.save(true)),btn("update",()->editor.save(false))),
                actions(add,peers,remove),note(t("peerLimit")),rows,
                actions(analyze,btn("jump",()->p.jump(rows.getSelectionModel().getSelectedItem()))),result);
        editor.reload(()->book.groups().stream().findFirst().map(Group::id).orElse(0L));
    }
    private static String spans(List<Hit> hits){
        return String.join(", ",hits.stream().limit(32).map(h->h.offset()+" +"+h.length()).toList())+(hits.size()>32?" …":"");
    }
    private static String preview(byte[] bytes,int off,int len){
        int n=Math.min(12,len);
        var value=new StringBuilder();
        for(int i=off;i<off+n;i++)value.append(bytes[i]>=32&&bytes[i]<127?(char)bytes[i]:'.');
        return "@"+off+" +"+len+"   "+HexFormat.ofDelimiter(" ").formatHex(bytes,off,off+n)+"   "+value+(n<len?" …":"");
    }
    private void compare(Slice s){
        var p=new Panel("compare",915);
        var align=new CheckBox(t("align"));
        var a=note(left==null?t("pickA"):"A    "+ref(left.range()));
        var summary=note("");
        var current=new AtomicReference<Compared>();
        var rows=new TableView<Change>();rows.setId("pi-diff");rows.setPrefHeight(211);rows.setPlaceholder(note(t("pickA")));
        column(rows,t("change"),110,c->t(c.kind()));
        column(rows,"A",380,c->preview(current.get().left(),c.left(),c.leftLength()));
        column(rows,"B",380,c->preview(current.get().right(),c.right(),c.rightLength()));
        rows.setRowFactory(v->new TableRow<>(){
            @Override protected void updateItem(Change item,boolean empty){
                super.updateItem(item,empty);
                setStyle(item!=null&&!empty&&!item.kind().equals("EQUAL")?"-fx-background-color:rgba(255,123,30,0.22);":"");
            }
        });
        var saved=new ComboBox<Saved>();saved.setMaxWidth(Double.MAX_VALUE);saved.setPromptText(t("history"));
        saved.setConverter(display(v->"#"+v.id()+"   "+v.mode()+"   ="+v.identical()+"   ≠"+v.modified()+"   +"+v.inserted()+"   −"+v.deleted()));
        var mark=btn("mark",()->p.run(()->book.anchor(s,p.cancel::get),value->{left=value;p.window.close();}));
        Consumer<Compared> show=v->{
            current.set(v);rows.getItems().setAll(v.diff().changes());
            var d=v.diff();
            summary.setText("#"+v.id()+"  ·  "+d.mode()+"    = "+d.identical()+"    ≠ "+d.modified()+"    + "+d.inserted()+
                "    − "+d.deleted()+"    ·    JSON "+d.json()+(d.changes().size()>=4096?"    ·    "+t("limit"):""));
        };
        var run=btn("diffRun",()->{
            boolean aligned=align.isSelected();
            if(left!=null)p.run(()->book.compare(left,book.anchor(s,p.cancel::get),aligned,p.cancel::get),show);
        });
        run.setDisable(left==null);
        var export=btn("report",()->{
            var value=current.get();
            if(value!=null)p.save("md",()->value.diff().report().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        });
        p.show(a,note("B    "+ref(s)),actions(mark,run,align),note(t("diffHelp")),summary,rows,actions(export),
                saved,actions(btn("left",()->{if(saved.getValue()!=null)p.jump(saved.getValue().a());}),
                              btn("right",()->{if(saved.getValue()!=null)p.jump(saved.getValue().b());})));
        p.run(book::saved,result->saved.getItems().setAll(result));
    }
}
