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

import javafx.stage.FileChooser;

/** Closed list of editable operands supplied by the scenario engine. */
final class ServerBlocks extends ServerUi {
    private final ServerPane owner;
    ServerBlocks(Workspace ui,ServerPane owner){super(ui);this.owner=owner;}

    void edit(Flow flow,Block b,boolean add,Runnable done){
        var s=owner.server();
        var e=s.listeners().stream().filter(x->x.id().equals(flow.listener())).findFirst().orElse(null);
        Profile profile=e==null?null:s.profiles().stream().filter(p->p.id().equals(e.profile())&&p.version()==e.revision())
                .findFirst().orElse(null);
        var title=input("title",b.title());var x=input("x",b.x());var y=input("y",b.y());
        x.setPrefColumnCount(5);y.setPrefColumnCount(5);
        var box=new VBox(7,label(t("kind."+b.kind())+"   /   "+b.id(),"section"),row(7,named("title",title),named("x",x),named("y",y)));
        var suppliers=new LinkedHashMap<String,Supplier<String>>();
        var fields=new LinkedHashMap<String,TextField>();
        var values=b.params();
        var send=b.kind().equals("SEND");
        var format=choose("format",values.getOrDefault("format","TEXT"),"TEXT","JSON","XML","HEX","ECHO","PROFILE");
        var message=options("message",messages(profile,send),values.getOrDefault("message",""),this::blank);
        var value=new TextArea(values.getOrDefault("value",""));value.setId("sv-value");value.setPrefRowCount(3);value.setWrapText(true);
        var fieldsBox=new VBox(6);
        for(String param:ScenarioEngine.parameters(b.kind())){
            if(e!=null&&!e.transport().startsWith("HTTP")&&!values.containsKey(param)
                    &&Set.of("path","method","status","contentType").contains(param))continue;
            String v=values.getOrDefault(param,"");
            switch(param){
                case "message"->{
                    suppliers.put(param,message::getValue);
                    if(!send)box.getChildren().add(named(param,message));
                }
                case "op","name","state"->{
                    var choices=switch(param){
                        case "op"->List.of("EQ","NE","GT","GE","LT","LE","PRESENT","ABSENT","CONTAINS","STARTS","ENDS");
                        case "state"->optional(s.states());
                        default->b.kind().equals("STATE")?s.states():s.variables().stream().map(Variable::name).toList();
                    };
                    var operand=options(param,choices,v.isEmpty()&&!choices.isEmpty()?choices.getFirst():v,
                            param.equals("op")?k->t("op."+k):this::blank);
                    box.getChildren().add(named(param,operand));suppliers.put(param,operand::getValue);
                }
                case "format"->{
                    suppliers.put(param,format::getValue);box.getChildren().add(named(param,format));
                }
                case "value"->{
                    suppliers.put(param,value::getText);box.getChildren().add(named(param,value));
                }
                default->{
                    var text=input(param,v);
                    box.getChildren().add(named(param,text));suppliers.put(param,text::getText);
                }
            }
        }
        Supplier<Block> read=()->{
            var params=new LinkedHashMap<String,String>();
            boolean coded="PROFILE".equals(format.getValue());
            suppliers.forEach((key,get)->{
                if(send&&((coded||"ECHO".equals(format.getValue()))&&key.equals("value")||!coded&&key.equals("message")))return;
                var text=get.get();
                if(text!=null&&(!text.isEmpty()||Set.of("left","right","value").contains(key)))params.put(key,text);
            });
            if(send&&coded)fields.forEach((key,field)->params.put(key,field.getText()));
            if(number(x)<0||number(y)<0||number(x)>131072||number(y)>131072)throw new IllegalArgumentException("issue.LIMIT");
            return new Block(b.id(),b.kind(),text(title),number(x),number(y),params);
        };
        if(send){
            var preview=note("");preview.setId("sv-hexPreview");preview.getStyleClass().add("mono");
            var structures=new VBox(6,named("message",message),fieldsBox,note(t("fieldHelp")));
            Runnable configure=()->{
                boolean structured="PROFILE".equals(format.getValue());
                structures.setVisible(structured);structures.setManaged(structured);
                value.setDisable(structured||"ECHO".equals(format.getValue()));
                fields.clear();fieldsBox.getChildren().clear();
                if(structured&&profile!=null)profile.messages().stream().filter(m->m.name().equals(message.getValue()))
                        .findFirst().ifPresent(m->{
                            for(var field:m.fields()){
                                if(!field.constant().isEmpty()||field.type().equals("STRUCT")||!field.condition().isEmpty()
                                        ||!field.countFrom().isEmpty()||field.count()!=1||
                                        m.fields().stream().anyMatch(xf->field.name().equals(xf.lengthFrom())))continue;
                                String key="field."+field.name();
                                fields.put(key,input(key,values.getOrDefault(key,"")));
                            }
                            if(message.getValue().equals(values.get("message")))values.keySet().stream()
                                    .filter(k->k.startsWith("field.")).forEach(k->fields.putIfAbsent(k,input(k,values.get(k))));
                            fields.forEach((key,field)->fieldsBox.getChildren().add(named(key,field)));
                        });
                preview.setText("");
            };
            format.setOnAction(event->configure.run());message.setOnAction(event->configure.run());configure.run();
            var load=btn("file",()->file(value,format,preview));
            var check=btn("preview",()->{
                try{
                    Block block=read.get();
                    if(e==null||"ECHO".equals(format.getValue())||block.params().values().stream().anyMatch(v->v.contains("${"))){
                        preview.setText(t("simulateHint"));return;
                    }
                    ui.async(()->ScenarioEngine.preview(block,e,profile),bytes->preview.setText(
                            bytes.length+" B    "+(bytes.length>s.limits().bytes()?t("issue.LIMIT")+"  ":"")+
                                    HexFormat.ofDelimiter(" ").withUpperCase().formatHex(bytes,0,Math.min(96,bytes.length))+
                                    (bytes.length>96?" …":"")),()->preview.setText(t("issue.RESPONSE")));
                }catch(IllegalArgumentException ex){preview.setText(diagnostic(ex));}
            });
            box.getChildren().addAll(structures,actions(check,load),preview,note(t("fileHelp")));
        }
        if(!suppliers.isEmpty())box.getChildren().add(note(t("paramsHelp")));
        box.getChildren().add(note(t("ports."+switch(b.kind()){
            case "STOP","FAIL","CLOSE","COMMENT"->"end";
            case "IF"->"if";
            default->"next";
        })));
        form("editBlock",()->{
            Block next=read.get();
            owner.replaceFlow(flow,blocks(flow,update(flow.nodes(),add?-1:flow.nodes().indexOf(b),next),flow.edges()));
            done.run();
        },box);
    }
    private List<String> messages(Profile profile,boolean send){
        if(profile==null)return List.of("");
        return optional(profile.messages().stream().filter(m->m.direction().equals("BOTH")||m.direction().equals(send?"B":"A"))
                .map(Message::name).toList());
    }
    private String blank(String key){return key.isEmpty()?t("any"):key;}
    private static List<String> optional(List<String> values){
        var items=new ArrayList<>(List.of(""));items.addAll(values);return items;
    }
    private void file(TextArea value,ComboBox<String> format,Label preview){
        var chooser=new FileChooser();chooser.setTitle(t("file"));
        var result=chooser.showOpenDialog(value.getScene().getWindow());
        if(result==null)return;
        var path=result.toPath().toAbsolutePath().normalize();
        ui.async(()->HexFormat.of().formatHex(ServerFiles.readFixture(path)),hex->{format.setValue("HEX");value.setText(hex);preview.setText(hex.length()/2+" B");},
                ()->preview.setText(t("fileError")));
    }
}
