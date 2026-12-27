package openthedoor.desktop;

import java.util.*;
import java.util.function.*;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.*;
import static openthedoor.lab.Protocol.*;
import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.NetworkControls.*;

/** The source has its own coordinates. Field offsets always refer to the displayed body. */
final class LabDesigner extends LabUi {
    private final LabPane.Screen screen;
    private final ComboBox<Message> types=combo("types",m->m.name()+"  ·  "+t(m.direction()));
    private final ComboBox<Readout> frames=combo("frame",r->"@"+r.offset()+"  +"+r.length()+"  ·  "+t(r.status()));
    private final TableView<Row> fields=grid("fields","noFields");
    private final TableView<Value> values=grid("values","noValue");
    private final Label info=note(""),scope=label("","muted");
    private final CheckBox force=new CheckBox(t("force")),raw=new CheckBox(t("original"));
    private final InspectorHex hex;
    private boolean updating;
    private byte[] display=new byte[0];
    private int index;
    private record Row(String path,Field field,List<Integer> route){}
    private static final String[] TYPES={"UINT8","UINT16","UINT32","UINT64","INT8","INT16","INT32","INT64","FLOAT32",
        "FLOAT64","BOOLEAN","ENUM","FLAGS","BYTES","ASCII","UTF8","UTF16LE","UTF16BE","VARINT","STRUCT","RESERVED"};

    LabDesigner(Workspace ui,LabPane.Screen owner){
        super(ui);screen=owner;
        hex=new InspectorHex(new InspectorText(ui),this::page,()->{});
    }
    Node view(){
        types.setOnAction(e->{
            if(updating||types.getValue()==null)return;
            index=types.getSelectionModel().getSelectedIndex();
            redraw();
            if(force.isSelected())screen.preview();
        });
        force.setOnAction(e->screen.preview());
        force.setTooltip(new Tooltip(t("forceHelp")));
        column(fields,t("fieldName"),112,r->"    ".repeat(r.route().size()-1)+r.field().name());
        column(fields,t("type"),76,r->r.field().type());
        column(fields,t("offset"),74,r->dim(r.field().offset()));
        column(fields,t("size"),60,r->dim(r.field().size()));
        column(fields,t("order"),70,r->r.field().order());
        column(fields,t("constraint"),190,r->summary(r.field()));
        column(fields,t("description"),210,r->r.field().description());
        fields.getColumns().forEach(c->c.setSortable(false));
        fields.setOnMouseClicked(e->{if(e.getClickCount()==2)edit();});
        fields.setOnKeyPressed(e->{if(e.getCode()==KeyCode.ENTER)edit();});
        fields.getSelectionModel().selectedItemProperty().addListener((o,b,r)->{
            if(r==null||frames.getValue()==null||!message().name().equals(frames.getValue().decoded().message()))return;
            for(var v:values.getItems())if(v.path().replaceAll("\\[\\d+\\]","").equals(r.path())){
                values.getSelectionModel().select(v);values.scrollTo(v);highlight(v);break;
            }
        });
        column(values,t("fieldName"),118,Value::path);
        column(values,t("value"),116,v->clip(v.value(),200));
        column(values,t("offset"),74,Value::offset);
        column(values,t("size"),65,Value::length);
        column(values,t("type"),85,Value::type);
        column(values,t("diagnostic"),170,v->v.issue().isEmpty()?"✓":v.issue());
        values.getSelectionModel().selectedItemProperty().addListener((o,b,v)->highlight(v));
        frames.setOnAction(e->render());
        raw.setOnAction(e->renderBytes());
        info.setId("lab-detail");
        scope.setId("lab-scope");
        scope.setMinWidth(0);
        HBox.setHgrow(scope,Priority.ALWAYS);
        var left=stack(row(5,types,btn("typeEdit",()->type(false)),btn("typeNew",()->type(true))),
                actions(force,btn("typeDrop",this::dropType)),fields,
                actions(btn("addField",()->field(null,false,false)),btn("edit",this::edit),btn("child",()->field(null,true,false)),
                    btn("clone",this::duplicate),btn("up",()->move(-1)),btn("down",()->move(1)),btn("removeField",this::remove)),
                note(t("fieldHelp")));
        left.setMinWidth(250);
        hex.setPrefHeight(168);
        var right=stack(row(6,frames,btn("decode",screen::preview,"primary"),btn("annotate",this::annotate)),
                info,values,row(5,raw,scope,btn("range",()->field(null,false,true))),hex);
        right.setMinWidth(420);
        VBox.setVgrow(hex,Priority.ALWAYS);
        var split=new SplitPane(left,right);
        ui.layout.split(split,"labSplit",.41);
        split.setMinSize(0,380);
        var host=scroll(split);
        host.viewportBoundsProperty().addListener((o,b,a)->{
            boolean compact=a.getWidth()<815;
            var orientation=compact?javafx.geometry.Orientation.VERTICAL:javafx.geometry.Orientation.HORIZONTAL;
            if(split.getOrientation()==orientation)return;
            split.setOrientation(orientation);
            split.setMinHeight(compact?710:380);
            split.setDividerPositions(.41);
        });
        return host;
    }
    private static String dim(int n){return n<0?"·":String.valueOf(n);}
    private static String summary(Field f){
        var s=new StringBuilder();
        if(!f.constant().isEmpty())s.append("= ").append(clip(f.constant(),80));
        if(!f.min().isEmpty()||!f.max().isEmpty())s.append(" [").append(f.min()).append("…").append(f.max()).append("]");
        if(!f.condition().isEmpty())s.append(" ? ").append(f.condition());
        if(!f.lengthFrom().isEmpty())s.append(" #").append(f.lengthFrom());
        if(f.prefix()>0)s.append(" +").append(f.prefix());
        if(!f.delimiter().isEmpty())s.append(" / ").append(f.delimiter());
        if(!f.countFrom().isEmpty()||f.count()>1)s.append(" × ").append(f.countFrom().isEmpty()?f.count():f.countFrom());
        return s.toString();
    }
    private Message message(){return screen.profile().messages().get(index);}
    String forced(){return force.isSelected()?message().name():"";}
    void reset(){index=0;force.setSelected(false);}
    void refresh(){
        updating=true;
        var list=screen.profile().messages();
        index=Math.clamp(index,0,list.size()-1);
        types.getItems().setAll(list);types.setValue(message());
        updating=false;
        frames.getItems().clear();frames.setValue(null);raw.setSelected(false);render();
        redraw();
    }
    private void redraw(){
        fields.getItems().clear();append(message().fields(),"",List.of());
    }
    private void append(List<Field> list,String prefix,List<Integer> route){
        for(int i=0;i<list.size();i++){
            Field f=list.get(i);
            String path=prefix+f.name();
            var next=update(route,-1,i);
            fields.getItems().add(new Row(path,f,next));
            append(f.children(),path+".",next);
        }
    }
    void show(Trial trial){
        frames.getItems().setAll(trial.messages());
        frames.getSelectionModel().selectFirst();
        render();
        screen.say(t("profileStatus")+"  ·  "+t(trial.status())+"  ·  "+trial.messages().size()+" "+t(trial.messages().size()==1?"oneMessage":"messages")+"  ·  "+
                trial.remaining()+" "+t("unsplit")+"  ·  "+t(trial.integrity()));
    }
    private void render(){
        var r=frames.getValue();
        values.getItems().clear();
        if(r==null){info.setText(t(screen.source==null?"empty":"noFrames"));renderBytes();return;}
        var d=r.decoded();
        var details=(d.message().isBlank()?t("unknown"):d.message())+"  ·  "+t(d.status())+"  ·  "+
            d.consumed()+" "+t("read")+"  ·  "+d.remaining()+" "+t("left")+
            (d.candidates().size()>1?"  ·  "+d.candidates():"")+(d.issues().isEmpty()?"":"  ·  "+d.issues());
        info.setText(clip(details,130));info.setTooltip(new Tooltip(clip(details,2048)));
        values.getItems().setAll(d.fields());
        screen.tools.trace(r.derived());
        renderBytes();
    }
    private void renderBytes(){
        var r=frames.getValue();
        boolean original=raw.isSelected()||r==null;
        display=original?screen.source:r.derived().bytes();
        if(display==null)display=new byte[0];
        String label=original?t("sampleBase"):r.derived().stages().isEmpty()?t("bodyBase")+" @"+r.bodyOffset():t("derived");
        scope.setText(label);scope.setTooltip(new Tooltip(label));
        page(0,0);
    }
    private void page(long at,int count){
        int from=(int)at;
        if(from<0||from>=display.length){hex.clear();return;}
        int end=Math.min(display.length,from+Math.max(count,InspectorHex.WINDOW));
        hex.show(Arrays.copyOfRange(display,from,end),from,display.length,end,false,count);
    }
    private void highlight(Value v){
        if(v==null||v.length()<=0)return;
        if(raw.isSelected()){raw.setSelected(false);renderBytes();}
        long start=v.offset()-hex.base();
        if(start>=0&&start+v.length()<=hex.size())hex.select((int)start,v.length());
        else page(v.offset(),v.length());
    }
    private void annotate(){
        if(pick(values)==null){screen.say(t("pickValue"));return;}
        screen.results.annotate(screen.sample(),frames.getValue(),pick(values));
    }

    private void type(boolean add){
        var m=message();
        var name=input("messageName",add?"":m.name());
        var id=input("identifier",add?"":m.id());
        var direction=choose("direction",add?"BOTH":m.direction(),"BOTH","A","B");
        form(add?"typeNew":"typeEdit",()->{
            if(text(name).isEmpty()||text(name).length()>128||text(id).length()>128)throw new IllegalArgumentException("NAME");
            var list=screen.profile().messages();
            if(add&&list.size()>=64)throw new IllegalArgumentException("MESSAGES");
            for(int i=0;i<list.size();i++)if((add||i!=index)&&text(name).equals(list.get(i).name()))
                throw new IllegalArgumentException("DUPLICATE_MESSAGE");
            var next=new Message(text(name),text(id),direction.getValue(),add?List.of(Field.of("data","BYTES")):m.fields());
            commit(update(list,add?-1:index,next),add?list.size():index);
        },row(6,named("messageName",name),named("identifier",id),named("direction",direction)),note(t("typeHelp")));
    }
    private void dropType(){
        if(screen.profile().messages().size()==1){screen.say(t("MESSAGES"));return;}
        commit(update(screen.profile().messages(),index,null),0);
    }
    private void commit(List<Message> messages,int n){
        if(!screen.clean())return;
        int prior=index;
        index=n;
        screen.edit(messages,screen.profile().framing(),screen.profile().pipeline());
        if(!screen.profile().messages().equals(messages))index=prior;
    }
    private void replace(List<Integer> route,Consumer<List<Field>> action){
        var m=message();
        var fields=replace(m.fields(),route,action);
        var next=new Message(m.name(),m.id(),m.direction(),fields);
        commit(update(screen.profile().messages(),index,next),index);
    }
    private List<Field> replace(List<Field> list,List<Integer> route,Consumer<List<Field>> action){
        var copy=new ArrayList<>(list);
        if(route.isEmpty())action.accept(copy);
        else{
            int parent=route.getFirst();
            var f=list.get(parent);
            var nested=replace(f.children(),route.subList(1,route.size()),action);
            copy.set(parent,copy(f,f.name(),nested));
        }
        return copy;
    }
    private static Field copy(Field f,String name,List<Field> children){
        return new Field(name,f.type(),f.offset(),f.size(),f.order(),f.lengthFrom(),f.countFrom(),f.count(),
            f.condition(),f.constant(),f.min(),f.max(),f.delimiter(),f.prefix(),f.labels(),f.description(),children);
    }
    private Row selected(){
        Row r=pick(fields);
        if(r==null)screen.say(t("pickField"));
        return r;
    }
    private List<Integer> parent(Row r){return r.route().subList(0,r.route().size()-1);}
    private void remove(){
        Row r=selected();
        if(r!=null)replace(parent(r),list->list.remove((int)r.route().getLast()));
    }
    private void duplicate(){
        Row r=selected();
        if(r==null)return;
        if(fields.getItems().size()>256){screen.say(t("FIELDS"));return;}
        replace(parent(r),list->list.add(r.route().getLast()+1,copy(r.field(),r.field().name()+"_2",r.field().children())));
    }
    private void move(int delta){
        Row r=selected();
        if(r==null)return;
        int n=r.route().getLast();
        replace(parent(r),list->{if(n+delta>=0&&n+delta<list.size())Collections.swap(list,n,n+delta);});
        fields.getItems().stream().filter(row->row.field()==r.field()).findFirst().ifPresent(row->fields.getSelectionModel().select(row));
    }
    private void edit(){var r=selected();if(r!=null)field(r,false,false);}

    private void field(Row editing,boolean child,boolean range){
        if(!screen.clean())return;
        if(range&&(!hex.hasSelection()||raw.isSelected()||frames.getValue()==null)){
            screen.say(t("selectRange"));return;
        }
        Row target=child?selected():editing;
        if(child&&(target==null||!target.field().type().equals("STRUCT"))){screen.say(t("pickStruct"));return;}
        List<Integer> route=target==null?List.of():child?target.route():parent(target);
        if(route.size()>=8){screen.say(t("DEPTH"));return;}
        Field f=editing==null?Field.of("field"+(fields.getItems().size()+1),"BYTES"):editing.field();
        var name=input("fieldName",f.name());var type=choose("type",f.type(),TYPES);
        var offset=input("offset",range?hex.base()+hex.start():f.offset());
        var size=input("size",range?hex.count():f.size());
        var order=choose("order",f.order(),"BE","LE");
        var lengthFrom=input("lengthFrom",f.lengthFrom());var countFrom=input("countFrom",f.countFrom());
        var count=input("count",f.count());var condition=input("condition",f.condition());
        var constant=input("constant",f.constant());var min=input("min",f.min());var max=input("max",f.max());
        var delimiter=input("delimiter",f.delimiter());var prefix=input("prefix",f.prefix());
        var description=new TextArea(f.description());description.setPrefRowCount(2);description.setId("lab-description");
        var originalLabels=String.join(" | ",f.labels().entrySet().stream().map(Object::toString).toList());
        var labels=input("labels",originalLabels);
        type.setOnAction(e->{if(type.getValue().equals("STRUCT")||type.getValue().equals("VARINT"))size.setText("-1");});
        var advanced=new TitledPane(t("advanced"),stack(
                row(6,named("lengthFrom",lengthFrom),named("delimiter",delimiter),named("prefix",prefix)),
                row(6,named("count",count),named("countFrom",countFrom),named("condition",condition)),
                named("labels",labels),note(t("advancedHelp"))));
        advanced.setExpanded(!f.labels().isEmpty()||!f.lengthFrom().isEmpty()||f.count()!=1||!f.countFrom().isEmpty()
            ||!f.condition().isEmpty()||f.prefix()>0||!f.delimiter().isEmpty());
        form(editing==null?"addField":"edit",()->{
            if(!text(name).matches("[\\p{L}_][\\p{L}\\p{M}\\p{N}_]{0,63}"))throw new IllegalArgumentException("FIELD_NAME");
            if(type.getValue().equals("STRUCT")&&route.size()>=7)throw new IllegalArgumentException("DEPTH");
            if(editing==null&&fields.getItems().size()>=512)throw new IllegalArgumentException("FIELDS");
            if(!f.children().isEmpty()&&!type.getValue().equals("STRUCT"))throw new IllegalArgumentException("CHILDREN");
            var entries=new LinkedHashMap<String,String>();
            if(labels.getText().equals(originalLabels))entries.putAll(f.labels());
            else if(!text(labels).isEmpty())for(String mapping:text(labels).split("\\|")){
                var pair=mapping.split("=",2);
                if(pair.length!=2||entries.put(pair[0].strip(),pair[1].strip())!=null)throw new IllegalArgumentException("LABELS");
            }
            var children=type.getValue().equals("STRUCT")&&f.children().isEmpty()?List.of(Field.of("item","UINT8")):f.children();
            var next=new Field(text(name),type.getValue(),number(offset),number(size),order.getValue(),text(lengthFrom),
                    text(countFrom),number(count),text(condition),constant.getText(),text(min),text(max),text(delimiter),
                    number(prefix),entries,description.getText(),children);
            replace(route,list->{
                if(range&&list.size()==1&&list.getFirst().equals(Field.of("data","BYTES")))list.set(0,next);
                else if(editing==null)list.add(next);
                else list.set(editing.route().getLast(),next);
            });
        },row(6,named("fieldName",name),named("type",type),named("order",order)),
          row(6,named("offset",offset),named("size",size)),note(t("positionHelp")),
          row(6,named("constant",constant),named("min",min),named("max",max)),named("description",description),advanced);
    }
}
