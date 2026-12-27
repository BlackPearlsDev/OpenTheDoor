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

import openthedoor.lab.LabFraming;
import openthedoor.storage.LabStore;

/** Guided and advanced forms all submit ordinary immutable Scenario records. */
final class ServerForms extends ServerUi {
    private final ServerPane owner;
    private static final String[] TRANSPORTS={"TCP","UDP","HTTP","HTTPS","WS","WSS"};
    ServerForms(Workspace ui,ServerPane owner){super(ui);this.owner=owner;}

    Node wizard(){
        var templates=options("templates",ScenarioKit.templates(),"PING_PONG",this::t);
        var name=input("name",t("myServer"));
        var transport=choose("transport","TCP",TRANSPORTS);
        var port=input("port",0);
        var format=choose("format","TEXT","TEXT","JSON","XML","HEX","ECHO");
        var request=input("request","PING");
        var response=input("response","PONG");
        var warning=note("");warning.getStyleClass().add("warning");
        var help=note(t("tcpHelp"));
        transport.setOnAction(e->{
            boolean http=transport.getValue().startsWith("HTTP");
            if(http&&!request.getText().startsWith("/"))request.setText("/ping");
            if(!http&&request.getText().equals("/ping"))request.setText("PING");
            help.setText(t(http?"httpHelp":transport.getValue().equals("TCP")?"tcpHelp":"packetHelp"));
        });
        format.setOnAction(e->response.setDisable("ECHO".equals(format.getValue())));
        var create=btn("make",()->{
            try{
                if(number(port)<0||number(port)>65535)throw new IllegalArgumentException("issue.PORT");
                Server next=ScenarioKit.simple(require(text(name)),transport.getValue(),number(port),require(request.getText()),
                        response.getText(),format.getValue());
                if(owner.discard())owner.create(next,true);
            }catch(RuntimeException ex){warning.setText(ex instanceof IllegalArgumentException?diagnostic(ex):t("invalid"));}
        },"primary");
        var profiles=new Profiles(null);
        var profileForm=new TitledPane(t("profileMode"),stack(profiles.view,
                actions(btn("fromProfile",()->{
                    var profile=profiles.get();
                    if(profile!=null)owner.fromProfile(profile);else warning.setText(t("missing"));
                }),btn("lab",()->ui.navigate("lab"))),note(t("profileHint"))));
        profileForm.setExpanded(false);
        var demo=btn("demo",()->template("DEMO"));
        var intro=row(7,label(t("templates"),"section"),templates,btn("use",()->template(templates.getValue())),demo);
        return scroll(stack(intro,panel(9,label(t("guide"),"section"),
                row(9,named("one",name),named("two",transport),named("port",port)),
                row(9,named("three",format),named("four",request),named("five",response)),
                help,row(8,create,note(t("next"))),warning),profileForm));
    }
    private void template(String key){
        if(owner.discard())owner.create(ScenarioKit.template(key),false);
    }
    Node settings(){
        var s=owner.server();
        var listeners=this.<Endpoint>grid("listeners","empty");
        column(listeners,t("name"),138,Endpoint::name);
        column(listeners,t("transport"),98,Endpoint::transport);
        column(listeners,t("port"),74,Endpoint::port);
        column(listeners,t("framing"),105,e->e.framing().kind());
        column(listeners,t("profile"),230,e->s.profiles().stream().filter(p->matches(p,e))
                .map(p->p.name()+"  ·  v"+p.version()).findFirst().orElse(e.profile().isBlank()?"—":"?"));
        listeners.getItems().setAll(s.listeners());listeners.getSelectionModel().selectFirst();
        return scroll(stack(row(6,label(clip(s.name(),45),"section"),space(),btn("metadata",this::metadata),
                        btn("clone",()->owner.create(s.identity(UUID.randomUUID().toString(),clip(s.name(),100)+" "+t("copyName")),false))),
                note(clip(s.description(),260)),row(7,label(t("listeners"),"section"),space(),
                        btn("addListener",()->listener(null)),btn("editListener",()->{if(pick(listeners)!=null)listener(pick(listeners));}),
                        btn("removeListener",()->{
                            var e=pick(listeners);
                            if(e!=null&&confirm(ui,t("removeListener"),t("references")+"  "+e.name(),true))changeListener(e,null,null);
                        })),listeners,note(t("localOnly"))));
    }
    private void metadata(){
        var s=owner.server();
        var l=s.limits();
        var name=input("name",s.name());var author=input("author",s.author());
        var description=new TextArea(s.description());description.setPrefRowCount(2);description.setWrapText(true);
        var steps=input("steps",l.steps());var replies=input("replies",l.replies());var size=input("bytes",l.bytes());
        var delay=input("delay",l.delay());var sessions=input("sessions",l.sessions());
        form("metadata",()->owner.edit(new Server(s.format(),s.id(),require(text(name)),description.getText(),text(author),
                s.version(),s.listeners(),s.profiles(),s.flows(),s.variables(),s.states(),s.initial(),s.terminal(),s.tests(),
                new Limits(number(steps),number(replies),number(size),number(delay),number(sessions)))),
                row(8,named("name",name),named("author",author)),named("description",description),label(t("limits"),"section"),
                row(8,named("steps",steps),named("replies",replies),named("bytes",size)),
                row(8,named("delay",delay),named("sessions",sessions)));
    }
    private static boolean matches(Profile p,Endpoint e){
        return p.id().equals(e.profile())&&p.version()==e.revision();
    }
    private final class Profiles {
        final VBox view;
        final ComboBox<String> profile,version;
        final Map<String,Profile> embedded=new LinkedHashMap<>();
        final Map<String,String> names=new LinkedHashMap<>();
        final Label hint=note("");
        final LabStore store=new LabStore(ui.store(),ui.project());
        final Map<String,Profile> values=new LinkedHashMap<>();
        Profiles(Endpoint e){
            var s=owner.server();
            names.put("",t("noProfile"));
            for(Profile p:s.profiles()){
                names.put(p.id(),p.name());embedded.put(p.id()+"/"+p.version(),p);
            }
            String key=e==null?"":e.profile();
            profile=options("profile",List.copyOf(names.keySet()),key,id->names.getOrDefault(id,id));
            version=combo("version",v->"v"+v);
            view=new VBox(5,row(7,named("profile",profile),named("version",version)),hint);
            profile.setOnAction(event->versions(0));version.setOnAction(event->describe());
            versions(e==null?0:e.revision());
            ui.async(()->store.profiles(false),list->{
                for(var p:list)if(names.putIfAbsent(p.id(),p.name())==null)profile.getItems().add(p.id());
            },()->hint.setText(t("failed")));
        }
        void describe(){
            Profile p=get();
            hint.setText(p==null?t("formatHelp"):p.transport()+"  ·  "+p.framing().kind()+"  ·  "+t("unverified"));
        }
        void versions(int revision){
            String id=profile.getValue();version.getItems().clear();version.setValue(null);values.clear();
            version.setDisable(id==null||id.isEmpty());describe();
            if(version.isDisabled())return;
            embedded.values().stream().filter(p->p.id().equals(id)).forEach(p->values.put(""+p.version(),p));
            version.getItems().setAll(values.keySet());
            if(revision>0)version.setValue(""+revision);
            ui.async(()->store.versions(id),list->{
                if(!id.equals(profile.getValue()))return;
                for(var p:list)if(values.putIfAbsent(""+p.version(),p)==null)version.getItems().add(""+p.version());
                if(version.getValue()==null&&!list.isEmpty())version.setValue(""+list.getFirst().version());
                if(version.getValue()==null)version.getSelectionModel().selectFirst();
                describe();
            },()->hint.setText(t("failed")));
        }
        Profile get(){return values.get(version.getValue());}
    }
    private void listener(Endpoint before){
        var s=owner.server();
        var keys=s.listeners().stream().map(Endpoint::id).toList();
        Endpoint e=before!=null?before:new Endpoint(id("local",keys),t("listener"),"TCP",0,"/ws",30,"",0,
                new Framing("CRLF",0,0,2,"BE",0,false,1,65536,""));
        var name=input("name",e.name());var key=input("id",e.id());key.setEditable(before==null);
        var transport=choose("transport",e.transport(),TRANSPORTS);
        var port=input("port",e.port());var path=input("path",e.path());var timeout=input("timeout",e.timeout());
        var profiles=new Profiles(e);
        var f=e.framing();var framing=options("framing",LabFraming.kinds(),f.kind(),k->k);
        var size=input("size",f.size());var offset=input("offset",f.offset());var width=input("width",f.width());
        var order=choose("order",f.order(),"BE","LE");var header=input("header",f.header());
        var inclusive=new CheckBox(t("inclusive"));inclusive.setSelected(f.inclusive());
        var min=input("min",f.min());var max=input("max",f.max());var delimiter=input("delimiter",f.delimiter());
        var advanced=new TitledPane(t("advanced"),stack(row(7,named("size",size),named("delimiter",delimiter)),
                row(7,named("offset",offset),named("width",width),named("order",order)),
                row(7,named("header",header),named("min",min),named("max",max)),inclusive));
        advanced.setExpanded(false);
        var raw=new VBox(5,named("framing",framing),advanced);
        raw.disableProperty().bind(profiles.profile.valueProperty().isNotEqualTo(""));
        transport.setOnAction(event->framing.setValue(transport.getValue().equals("TCP")?"CRLF":"SINGLE"));
        form("editListener",()->{
            if(before==null&&keys.contains(text(key)))throw new IllegalArgumentException("issue.ID");
            Profile p=profiles.get();
            if(!"".equals(profiles.profile.getValue())&&p==null)throw new IllegalArgumentException("issue.VERSION");
            var frame=p!=null?p.framing():new Framing(framing.getValue(),number(size),number(offset),number(width),
                    order.getValue(),number(header),inclusive.isSelected(),number(min),number(max),text(delimiter));
            LabFraming.validate(frame);
            changeListener(before,new Endpoint(validId(text(key)),require(text(name)),transport.getValue(),number(port),
                    text(path),number(timeout),p==null?"":p.id(),p==null?0:p.version(),frame),p);
        },row(8,named("id",key),named("name",name)),row(8,named("transport",transport),named("port",port)),
                row(8,named("path",path),named("timeout",timeout)),profiles.view,raw,note(t("localOnly")));
    }
    private void changeListener(Endpoint before,Endpoint next,Profile profile){
        var s=owner.server();
        var endpoints=update(s.listeners(),before==null?-1:s.listeners().indexOf(before),next);
        var profiles=new ArrayList<>(s.profiles());
        if(profile!=null&&!profiles.contains(profile))profiles.add(profile);
        profiles.removeIf(p->endpoints.stream().noneMatch(e->matches(p,e)));
        owner.edit(new Server(s.format(),s.id(),s.name(),s.description(),s.author(),s.version(),endpoints,
                profiles,s.flows(),s.variables(),s.states(),s.initial(),s.terminal(),s.tests(),s.limits()));
    }

    void flow(Flow before){
        var s=owner.server();
        var used=s.flows().stream().map(Flow::id).toList();
        var endpoints=s.listeners().stream().map(Endpoint::id).toList();
        var f=before!=null?before:new Flow(id("flow",used),t("scenario"),endpoints.isEmpty()?"":endpoints.getFirst(),
                0,List.of(),List.of());
        var key=input("id",f.id());key.setEditable(before==null);
        var name=input("name",f.name());var priority=input("priority",f.priority());
        var endpoint=options("listener",endpoints,f.listener(),i->i);
        form("flowEdit",()->{
            if(before==null&&used.contains(text(key)))throw new IllegalArgumentException("issue.ID");
            owner.replaceFlow(before,new Flow(validId(text(key)),require(text(name)),require(endpoint.getValue()),
                    number(priority),f.nodes(),f.edges()));
        },row(8,named("id",key),named("name",name)),row(8,named("listener",endpoint),named("priority",priority)),
                note(t("priorityHelp")));
    }
    Node stateView(){
        var s=owner.server();
        var vars=this.<Variable>grid("variables","empty");
        column(vars,t("name"),125,Variable::name);
        column(vars,t("scope"),128,v->t("scope."+v.scope()));
        column(vars,t("type"),100,Variable::type);
        column(vars,t("value"),240,Variable::initial);
        vars.getItems().setAll(s.variables());vars.getSelectionModel().selectFirst();
        var state=label(s.initial(),"sv-title");
        var graph=new VBox(5);
        for(var f:s.flows())transitions(f,graph);
        var transitions=new TitledPane(t("transitions"),graph);
        transitions.setExpanded(!graph.getChildren().isEmpty()&&graph.getChildren().size()<=5);
        return scroll(stack(row(7,label(t("initial"),"section"),state,space(),btn("editStates",this::states)),
                note(String.join("   ·   ",s.states())+"    /    "+t("terminal")+"   "+String.join(" · ",s.terminal())),
                transitions,row(7,label(t("variables"),"section"),space(),btn("newVar",()->variable(null)),
                        btn("editVar",()->{if(pick(vars)!=null)variable(pick(vars));}),btn("removeVar",()->{
                            if(pick(vars)!=null)changeVariable(pick(vars),null);
                        })),vars,note(t("stateHelp"))));
    }
    private void transitions(Flow f,VBox graph){
        var nodes=new HashMap<String,Block>();
        var incoming=new HashMap<String,List<String>>();
        for(var b:f.nodes())nodes.put(b.id(),b);
        for(var e:f.edges())incoming.computeIfAbsent(e.to(),key->new ArrayList<>()).add(e.from());
        for(var b:f.nodes())if(b.kind().equals("STATE")){
            var states=new LinkedHashSet<String>();
            var reached=new HashSet<String>();
            var pending=new ArrayDeque<String>();pending.add(b.id());
            while(!pending.isEmpty()){
                var target=pending.pop();
                if(!reached.add(target))continue;
                for(var key:incoming.getOrDefault(target,List.of())){
                    var source=nodes.get(key);
                    if(source==null)continue;
                    if(source.kind().equals("STATE"))states.add(source.params().getOrDefault("name","?"));
                    else if(ServerGraph.EVENTS.contains(source.kind()))states.add(source.params().getOrDefault("state","*"));
                    else pending.add(key);
                }
            }
            var button=button(clip(f.name(),36)+"  /  "+b.id(),()->owner.showGraph(f.id(),b.id()),"compact");
            graph.getChildren().add(row(8,button,label(String.join(", ",states),"sv-state"),label("→"),
                    label(b.params().getOrDefault("name","?"),"sv-state")));
        }
    }
    private static List<String> names(String raw){
        return Arrays.stream(raw.split("[\\s,]+")).filter(v->!v.isBlank()).map(ServerUi::validId).distinct().toList();
    }
    private void states(){
        var s=owner.server();
        var states=input("states",String.join(", ",s.states()));var initial=input("initial",s.initial());
        var terminal=input("terminal",String.join(", ",s.terminal()));
        form("editStates",()->{
            var all=names(text(states));
            if(!all.contains(text(initial))||!all.containsAll(names(text(terminal))))throw new IllegalArgumentException("issue.STATE");
            owner.edit(new Server(s.format(),s.id(),s.name(),s.description(),s.author(),s.version(),s.listeners(),
                    s.profiles(),s.flows(),s.variables(),all,text(initial),names(text(terminal)),s.tests(),s.limits()));
        },named("states",states),named("initial",initial),named("terminal",terminal),note(t("namesHelp")));
    }
    private void variable(Variable before){
        var used=owner.server().variables().stream().map(Variable::name).toList();
        var v=before!=null?before:new Variable(id("count",used),"SESSION","INTEGER","0");
        var name=input("name",v.name());var initial=input("value",v.initial());
        var scope=options("scope",List.of("MESSAGE","SESSION","GLOBAL","PERSISTENT"),v.scope(),k->t("scope."+k));
        var type=choose("type",v.type(),"BOOLEAN","INTEGER","DECIMAL","STRING","BYTES","LIST","STRUCT");
        form("editVar",()->{
            if(!v.name().equals(text(name))&&used.contains(text(name)))throw new IllegalArgumentException("issue.ID");
            changeVariable(before,new Variable(validId(text(name)),scope.getValue(),type.getValue(),initial.getText()));
        },named("name",name),row(8,named("scope",scope),named("type",type)),named("value",initial),note(t("varHelp")));
    }
    private void changeVariable(Variable before,Variable next){
        var s=owner.server();
        owner.edit(new Server(s.format(),s.id(),s.name(),s.description(),s.author(),s.version(),s.listeners(),
                s.profiles(),s.flows(),update(s.variables(),before==null?-1:s.variables().indexOf(before),next),
                s.states(),s.initial(),s.terminal(),s.tests(),s.limits()));
    }
}
