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

import javafx.application.Platform;
import javafx.geometry.Point2D;
import javafx.scene.Group;
import javafx.scene.input.*;
import javafx.scene.shape.CubicCurve;
import javafx.scene.shape.Polygon;

/** Every gesture commits a single immutable change to the same Flow consumed by the compiler. */
final class ServerGraph extends ServerUi {
    private static final int W=184,H=76;
    static final Set<String> EVENTS=Set.of("START","CONNECT","DISCONNECT","MESSAGE","HTTP","UDP","WS","TIMEOUT","ERROR");
    private final ServerPane owner;
    private final ServerBlocks editor;
    private final ComboBox<Flow> scenarios=combo("flow",f->f.name()+"   ·   "+f.listener()+"   /   "+f.priority());
    private final Pane canvas=new Pane();
    private final Group scaled=new Group(canvas);
    private final ScrollPane viewport=new ScrollPane(new Group(scaled));
    private final Map<String,VBox> cards=new LinkedHashMap<>();
    private final Set<String> selected=new LinkedHashSet<>(),invalid=new HashSet<>();
    private final Label footer=label("","muted");
    private final CheckBox grid=new CheckBox(t("grid"));
    private final TextField search=input("find","");
    private final Button zoom=btn("zoom",()->zoom(1));
    private final MenuButton add=new MenuButton(t("addBlock"));
    private final List<Control> single=new ArrayList<>(),multiple=new ArrayList<>();
    private final VBox view=new VBox(5);
    private Flow clipboard;
    private String previous="",source="",port="";
    private Point2D start;
    private boolean built,updating;

    private double scale;

    ServerGraph(Workspace ui,ServerPane owner){
        super(ui);this.owner=owner;editor=new ServerBlocks(ui,owner);
    }
    void clear(){selected.clear();source="";previous="";clipboard=null;invalid.clear();}
    Node view(){
        if(!built){
            built=true;
            viewport.setPannable(true);viewport.setMinHeight(122);
            viewport.setFocusTraversable(true);viewport.setId("sv-canvas");
            viewport.setAccessibleText(t("graphHelp"));VBox.setVgrow(viewport,Priority.ALWAYS);
            viewport.addEventFilter(KeyEvent.KEY_PRESSED,this::key);
            viewport.addEventFilter(ScrollEvent.SCROLL,e->{
                if(e.isShortcutDown()){zoom(scale+(e.getDeltaY()>0?.1:-.1));e.consume();}
            });
            canvas.setOnMouseClicked(e->{if(e.getTarget()==canvas&&e.isStillSincePress()){
                selected.clear();source="";style();viewport.requestFocus();
            }});
            grid.setSelected(ui.layout.flag("serverGrid",true));
            grid.setOnAction(e->{ui.layout.put("serverGrid",grid.isSelected());refresh();});
            zoom(ui.layout.dimension("serverZoom",.9,.25,2));
            scenarios.setOnAction(e->{
                if(updating||scenarios.getValue()==null)return;
                owner.focus(scenarios.getValue().id(),"");
            });
            scenarios.setPrefWidth(215);
            search.setPrefColumnCount(8);search.setMinWidth(64);
            search.setOnAction(e->find());
            add.setId("sv-addBlock");
            var menus=new LinkedHashMap<String,Menu>();
            for(String key:List.of("events","conditions","actions","layout"))menus.put(key,new Menu(t(key)));
            for(String kind:ScenarioEngine.kinds()){
                String category=EVENTS.contains(kind)?"events":kind.equals("IF")?"conditions":
                        Set.of("COMMENT","POINT").contains(kind)?"layout":"actions";
                var item=new MenuItem(t("kind."+kind));
                item.setId("sv-add-"+kind);
                item.setOnAction(e->add(kind));menus.get(category).getItems().add(item);
            }
            add.getItems().setAll(menus.values());
            var edit=btn("editBlock",this::edit);var link=btn("link",this::link);
            var duplicate=btn("duplicate",()->{copy();paste();});
            var delete=btn("remove",this::remove);var align=btn("align",this::align);
            single.addAll(List.of(edit,link));multiple.addAll(List.of(duplicate,delete));
            var extras=new MenuButton(t("more"));
            for(var b:List.of(btn("copy",this::copy),btn("paste",this::paste),align,
                    btn("arrange",this::arrange),btn("removeFlow",this::removeFlow))){
                var item=new MenuItem(b.getText());item.setId(b.getId());item.setOnAction(e->b.fire());extras.getItems().add(item);
            }
            var flowEdit=btn("flowEdit",()->owner.forms.flow(owner.flow()));
            var tools=actions(add,edit,link,duplicate,delete,extras);
            tools.setPrefWrapLength(550);
            footer.setMinWidth(0);footer.setMaxWidth(Double.MAX_VALUE);HBox.setHgrow(footer,Priority.ALWAYS);
            view.getChildren().setAll(row(6,scenarios,btn("flowNew",()->owner.forms.flow(null)),flowEdit,
                            search,btn("findNext",this::find)),tools,viewport,
                    row(5,footer,grid,btn("out",()->zoom(scale-.1)),zoom,btn("in",()->zoom(scale+.1))));
        }
        refresh();
        return view;
    }
    private void zoom(double n){
        scale=Math.max(.25,Math.min(2,n));scaled.setScaleX(scale);scaled.setScaleY(scale);
        zoom.setText(Math.round(100*scale)+" %");ui.layout.put("serverZoom",scale);
    }
    private void key(KeyEvent e){
        if(owner.flow()==null)return;
        if(e.isShortcutDown()){
            switch(e.getCode()){
                case Z->owner.travel(!e.isShiftDown());
                case Y->owner.travel(false);
                case A->{selected.addAll(cards.keySet());style();}
                case C->copy();
                case V->paste();
                case D->{copy();paste();}
                case L->link();
                case F->search.requestFocus();
                default->{return;}
            }
        }else switch(e.getCode()){
            case DELETE->remove();
            case ESCAPE->{source="";selected.clear();style();}
            case ENTER->edit();
            case LEFT,RIGHT,UP,DOWN->{
                int step=e.isShiftDown()?48:12;
                move(e.getCode()==KeyCode.LEFT?-step:e.getCode()==KeyCode.RIGHT?step:0,
                        e.getCode()==KeyCode.UP?-step:e.getCode()==KeyCode.DOWN?step:0);
            }
            default->{return;}
        }
        e.consume();
    }
    private void find(){
        if(owner.flow()==null)return;
        var list=owner.flow().nodes();
        int at=one()==null?-1:list.indexOf(one());
        for(int i=1;i<=list.size();i++){
            Block b=list.get((at+i)%list.size());
            if((summary(b)+" "+t("kind."+b.kind())+" "+b.params()).toLowerCase(Locale.ROOT)
                    .contains(text(search).toLowerCase(Locale.ROOT))){focus(b.id());return;}
        }
        owner.say(t("noMatch"));
    }
    void focus(String id){
        selected.clear();source="";
        if(!id.isBlank())selected.add(id);
        previous=owner.flow()==null?"":owner.flow().id();
        if(built&&view.getScene()!=null)refresh();
        Platform.runLater(()->{
            var b=cards.get(id);
            if(b==null||view.getScene()==null)return;
            double w=viewport.getViewportBounds().getWidth(),h=viewport.getViewportBounds().getHeight();
            viewport.setHvalue(Math.clamp(((b.getLayoutX()+W/2)*scale-w/2)/Math.max(1,canvas.getPrefWidth()*scale-w),0,1));
            viewport.setVvalue(Math.clamp(((b.getLayoutY()+H/2)*scale-h/2)/Math.max(1,canvas.getPrefHeight()*scale-h),0,1));
        });
    }
    void errors(List<Problem> problems){
        invalid.clear();
        for(Problem p:problems)if(p.severity().equals("ERROR"))invalid.add(p.flow()+"/"+p.node());
        style();
    }
    private Block one(){
        if(owner.flow()==null||selected.size()!=1)return null;
        return owner.flow().nodes().stream().filter(n->selected.contains(n.id())).findFirst().orElse(null);
    }
    private void style(){
        if(!built)return;
        cards.forEach((id,card)->{
            card.getStyleClass().removeAll("sv-selected","sv-invalid");
            if(selected.contains(id))card.getStyleClass().add("sv-selected");
            if(invalid.contains(previous+"/"+id))card.getStyleClass().add("sv-invalid");
        });
        single.forEach(b->b.setDisable(selected.size()!=1));
        multiple.forEach(b->b.setDisable(selected.isEmpty()));
        footer.setText(source.isEmpty()?(selected.isEmpty()?t("graphHelp"):selected.size()+"  ·  "+t("selection")):
                source+"  ·  "+t(port)+"  →  "+t("destination"));
        footer.setTooltip(new Tooltip(footer.getText()));
    }
    void refresh(){
        if(!built)return;
        var f=owner.flow();
        updating=true;scenarios.getItems().setAll(owner.server().flows());scenarios.setValue(f);updating=false;
        add.setDisable(f==null);
        cards.clear();canvas.getChildren().clear();
        canvas.getStyleClass().setAll(grid.isSelected()?"sv-grid":"sv-plain");
        if(f==null){selected.clear();source="";style();return;}
        if(!previous.equals(f.id())){selected.clear();previous=f.id();source="";viewport.setHvalue(0);viewport.setVvalue(0);}
        double width=800,height=400;
        for(var b:f.nodes()){
            var v=card(b);
            cards.put(b.id(),v);
            width=Math.max(width,v.getLayoutX()+W+100);height=Math.max(height,v.getLayoutY()+H+100);
        }
        selected.retainAll(cards.keySet());
        canvas.setPrefSize(width,height);
        for(Edge e:f.edges()){
            var a=cards.get(e.from());var b=cards.get(e.to());
            if(a==null||b==null)continue;
            double x=a.getLayoutX()+W,y=a.getLayoutY()+("YES".equals(e.port())?22:"NO".equals(e.port())?56:38);
            double u=b.getLayoutX(),v=b.getLayoutY()+H/2;
            double bend=Math.min(120,Math.max(30,Math.abs(u-x)/2));
            var line=new CubicCurve(x,y,x+bend,y,u-bend,v,u,v);
            line.getStyleClass().add("sv-edge");
            var arrow=new Polygon(u,v,u-10,v-5,u-10,v+5);
            arrow.getStyleClass().add("sv-arrow");
            canvas.getChildren().addAll(line,arrow);
            if(!e.port().equals("NEXT")){
                var name=label(t(e.port()),"sv-branch");name.relocate(x+3,y-17);canvas.getChildren().add(name);
            }
        }
        canvas.getChildren().addAll(cards.values());
        style();
    }
    private VBox card(Block b){
        String kind=t("kind."+b.kind());
        String body=b.params().entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(p->clip(p.getValue(),35)).reduce((a,c)->clip(a+" · "+c,60)).orElse("");
        var name=label(kind,"sv-kind");
        var node=new VBox(2,name,label(summary(b)),label(body,"muted"));
        node.setId("sv-node-"+b.id());
        node.getStyleClass().addAll("sv-node",EVENTS.contains(b.kind())?"sv-event":"sv-action");
        node.setPrefSize(W,H);node.setMinSize(W,H);node.setMaxSize(W,H);node.relocate(Math.clamp(b.x(),0,131072),Math.clamp(b.y(),0,131072));
        node.setAccessibleText(kind+"  "+summary(b)+"  "+body);
        Tooltip.install(node,new Tooltip(node.getAccessibleText()));
        node.setOnMousePressed(e->{
            if(e.getButton()!=MouseButton.PRIMARY)return;
            viewport.requestFocus();start=null;
            if(!source.isBlank()){
                try{connect(source,port,b.id());}
                catch(IllegalArgumentException ex){owner.say(diagnostic(ex));}
                source="";style();e.consume();return;
            }
            if(e.isShiftDown()||e.isShortcutDown()){
                if(!selected.add(b.id()))selected.remove(b.id());
            }else if(!selected.contains(b.id())){selected.clear();selected.add(b.id());}
            if(selected.contains(b.id()))start=canvas.sceneToLocal(e.getSceneX(),e.getSceneY());
            style();e.consume();
        });
        node.setOnMouseDragged(e->{
            if(start==null)return;
            var delta=canvas.sceneToLocal(e.getSceneX(),e.getSceneY()).subtract(start);
            for(String key:selected)if(cards.get(key)!=null){
                cards.get(key).setTranslateX(delta.getX());cards.get(key).setTranslateY(delta.getY());
            }
            e.consume();
        });
        node.setOnMouseReleased(e->{
            if(start==null)return;
            if(!e.isStillSincePress())move((int)node.getTranslateX(),(int)node.getTranslateY());
            else if(e.getClickCount()==2)edit();
            else if(!e.isShiftDown()&&!e.isShortcutDown()){selected.clear();selected.add(b.id());style();}
            start=null;e.consume();
        });
        return node;
    }

    private static List<String> ports(Block b){
        return switch(b.kind()){
            case "STOP","FAIL","CLOSE","COMMENT"->List.of();
            case "IF"->List.of("YES","NO");
            default->List.of("NEXT");
        };
    }
    private void connect(String from,String exit,String to){
        var f=owner.flow();
        var edges=new ArrayList<>(f.edges().stream().filter(e->!e.from().equals(from)||!e.port().equals(exit)).toList());
        if(!to.isEmpty()){
            Block dest=f.nodes().stream().filter(b->b.id().equals(to)).findFirst().orElseThrow();
            if(EVENTS.contains(dest.kind())||dest.kind().equals("COMMENT"))throw new IllegalArgumentException("badTarget");
            var reach=new HashSet<>(Set.of(to));
            boolean changed;
            do{
                changed=false;
                for(var e:edges)if(reach.contains(e.from()))changed|=reach.add(e.to());
            }while(changed);
            if(reach.contains(from))throw new IllegalArgumentException("cycle");
            edges.add(new Edge(from,exit,to));
        }
        owner.replaceFlow(f,blocks(f,f.nodes(),edges));
    }
    private void link(){
        var b=one();
        if(b==null)return;
        var ports=ports(b);
        if(ports.isEmpty()){owner.say(t("terminalBlock"));return;}
        var f=owner.flow();
        var exit=options("portName",ports,ports.getFirst(),this::t);
        var choices=new ArrayList<>(List.of("@",""));
        Map<String,String> labels=new HashMap<>(Map.of("@",t("clickTarget"),"",t("unlink")));
        for(var n:f.nodes()){
            if(n.equals(b)||EVENTS.contains(n.kind())||n.kind().equals("COMMENT"))continue;
            labels.put(n.id(),summary(n));choices.add(n.id());
        }
        var target=options("destination",choices,"@",labels::get);
        var current=note("");
        Runnable describe=()->current.setText(t("current")+"  "+f.edges().stream()
                .filter(e->e.from().equals(b.id())&&e.port().equals(exit.getValue())).map(Edge::to).findFirst().orElse("—"));
        exit.setOnAction(e->describe.run());describe.run();
        form("link",()->{
            if("@".equals(target.getValue())){source=b.id();port=exit.getValue();style();viewport.requestFocus();}
            else connect(b.id(),exit.getValue(),target.getValue());
        },label(summary(b),"section"),named("portName",exit),current,named("destination",target),note(t("linkHelp")));
    }
    private void add(String kind){
        var f=owner.flow();
        if(f.nodes().size()>=512){owner.say(t("issue.LIMIT"));return;}
        var id=id("n",f.nodes().stream().map(Block::id).toList());
        var b=one();
        int x=b==null?24:b.x()+240,y=b==null?24:b.y();
        while(occupied(f,x,y))y+=108;
        var block=new Block(id,kind,"",x,y,Map.of());
        editor.edit(f,block,true,()->focus(id));
    }
    private boolean occupied(Flow f,int x,int y){
        return f.nodes().stream().anyMatch(n->Math.abs(n.x()-x)<W&&Math.abs(n.y()-y)<H);
    }
    private void edit(){if(one()!=null)editor.edit(owner.flow(),one(),false,()->{});}
    private Block position(Block b,String id,int x,int y){
        return new Block(id,b.kind(),b.title(),coordinate(x),coordinate(y),b.params());
    }
    private int coordinate(int v){
        int n=Math.clamp(v,0,131072);
        return grid.isSelected()?Math.round(n/12f)*12:n;
    }
    private void move(int dx,int dy){
        var f=owner.flow();
        if(f==null||selected.isEmpty())return;
        var nodes=f.nodes().stream().map(b->selected.contains(b.id())?position(b,b.id(),b.x()+dx,b.y()+dy):b).toList();
        if(f.nodes().equals(nodes))refresh();else owner.replaceFlow(f,blocks(f,nodes,f.edges()));
    }
    private void align(){
        var f=owner.flow();
        if(selected.size()<2){owner.say(t("selectTwo"));return;}
        int x=f.nodes().stream().filter(b->selected.contains(b.id())).mapToInt(Block::x).min().orElse(0);
        int y=f.nodes().stream().filter(b->selected.contains(b.id())).mapToInt(Block::y).min().orElse(0);
        var nodes=new ArrayList<Block>();
        for(var b:f.nodes()){
            if(selected.contains(b.id())){nodes.add(position(b,b.id(),x,y));y+=108;}
            else nodes.add(b);
        }
        owner.replaceFlow(f,blocks(f,nodes,f.edges()));
    }
    private void arrange(){
        Flow f=owner.flow();if(f==null)return;
        var layer=new HashMap<String,Integer>();
        var levels=new HashMap<Integer,Integer>();
        var todo=new ArrayList<>(f.nodes());
        while(!todo.isEmpty()){
            boolean changed=todo.removeIf(n->{
                int level=0;
                for(var e:f.edges())if(n.id().equals(e.to())){
                    if(!layer.containsKey(e.from()))return false;
                    level=Math.max(level,layer.get(e.from())+1);
                }
                layer.put(n.id(),level);return true;
            });
            if(!changed)break;
        }
        var nodes=new ArrayList<Block>();
        for(var n:f.nodes()){
            int col=layer.getOrDefault(n.id(),0);
            int i=levels.merge(col,1,Integer::sum);
            nodes.add(position(n,n.id(),24+240*col,24+108*(i-1)));
        }
        owner.replaceFlow(f,blocks(f,nodes,f.edges()));
    }
    private void copy(){
        if(selected.isEmpty()){owner.say(t("selectFirst"));clipboard=null;return;}
        var f=owner.flow();
        clipboard=blocks(f,f.nodes().stream().filter(n->selected.contains(n.id())).toList(),
                f.edges().stream().filter(e->selected.contains(e.from())&&selected.contains(e.to())).toList());
        owner.say(t("copied"));
    }
    private void paste(){
        var f=owner.flow();
        if(f==null||clipboard==null)return;
        if(f.nodes().size()+clipboard.nodes().size()>512){owner.say(t("issue.LIMIT"));return;}
        var nodes=new ArrayList<>(f.nodes());
        var edges=new ArrayList<>(f.edges());
        var ids=new HashMap<String,String>();
        selected.clear();
        for(var b:clipboard.nodes()){
            var key=id("n",nodes.stream().map(Block::id).toList());
            ids.put(b.id(),key);selected.add(key);
            int y=b.y()+108;
            while(occupied(f,b.x(),y))y+=108;
            nodes.add(position(b,key,b.x(),y));
        }
        for(var e:clipboard.edges())edges.add(new Edge(ids.get(e.from()),e.port(),ids.get(e.to())));
        owner.replaceFlow(f,blocks(f,nodes,edges));
    }
    private void remove(){
        if(selected.isEmpty())return;
        var f=owner.flow();
        source="";
        owner.replaceFlow(f,blocks(f,f.nodes().stream().filter(n->!selected.contains(n.id())).toList(),
                f.edges().stream().filter(e->!selected.contains(e.from())&&!selected.contains(e.to())).toList()));
    }
    private void removeFlow(){
        var f=owner.flow();
        if(f!=null&&confirm(ui,t("removeFlow"),f.name(),true))owner.replaceFlow(f,null);
    }
}
