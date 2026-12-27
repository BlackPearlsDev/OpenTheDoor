package openthedoor.desktop;

import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.*;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import openthedoor.lab.*;
import static openthedoor.lab.Protocol.*;
import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.NetworkControls.*;

/** Configurable frame boundaries, bounded decoder chain and local-only fixture generation. */
final class LabTools extends LabUi {
    private final LabPane.Screen screen;
    private final TableView<Guess> ranking=grid("ranking","noGuess");
    private final TableView<Sample> samples=grid("frameCorpus","empty");
    private final TableView<Step> pipeline=grid("steps","noStep");
    private final TableView<Stage> stages=grid("stages","noTrace");
    private final Label rule=note(""),reason=note(""),verification=note("");
    private final ComboBox<Message> types=combo("encodeType",Message::name);
    private final TextArea output=new TextArea();
    private final Button keep=btn("keep",this::keep),export=btn("export",this::export);
    private byte[] fixture;
    LabTools(Workspace ui,LabPane.Screen owner){super(ui);screen=owner;}

    void refresh(){
        var p=screen.profile();
        rule.setText(rule(p.framing()));
        ranking.getItems().clear();reason.setText("");
        pipeline.getItems().setAll(p.pipeline());stages.getItems().clear();
        var last=types.getValue();
        types.getItems().setAll(p.messages());
        if(last!=null&&p.messages().contains(last))types.setValue(last);else types.getSelectionModel().selectFirst();
        invalidate();
    }
    void trace(Derived d){stages.getItems().setAll(d.stages());}
    private String rule(Framing r){
        String args=switch(r.kind()){
            case "FIXED"->" × "+r.size();
            case "DELIMITER"->" "+r.delimiter();
            case "LENGTH","VARINT"->(r.kind().equals("LENGTH")?" "+r.width()*8+" "+r.order():"")+
                    " @"+r.offset()+" · "+t("header")+" "+(r.header()==0?t("auto"):r.header())+(r.inclusive()?" ✓":"");
            default->"";
        };
        return t(r.kind())+args+" · "+r.min()+"…"+r.max()+" B";
    }
    Node framing(){
        samples.setMinHeight(96);
        samples.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        samples.setItems(screen.samples.getItems());
        column(samples,t("samples"),170,Sample::name);
        column(samples,t("group"),125,s->t(s.group()));
        column(samples,t("size"),75,Sample::length);
        column(samples,t("integrity"),130,s->t(s.integrity()));
        samples.getColumns().forEach(c->c.setSortable(false));
        column(ranking,t("rule"),350,g->rule(g.framing()));
        column(ranking,t("matched"),96,Guess::compatible);
        column(ranking,t("mismatch"),94,Guess::incompatible);
        column(ranking,t("unexplained"),115,Guess::unexplained);
        column(ranking,t("full"),96,Guess::complete);
        column(ranking,t("partial"),84,Guess::partial);
        column(ranking,t("counter"),190,g->g.counterexamples().stream().map(n->n+1).toList());
        column(ranking,t("limit"),190,g->t(g.limit()));
        ranking.getSelectionModel().selectedItemProperty().addListener((o,b,g)->{
            if(g!=null)reason.setText(rule(g.framing())+"  ·  "+t(g.limit())+"  ·  "+t("counter")+" "+g.counterexamples().stream().map(n->n+1).toList());
        });
        var content=stack(actions(btn("configure",this::configure,"primary"),rule),note(t("assistantHelp")),
                samples,actions(btn("suggest",this::suggest),btn("all",()->samples.getSelectionModel().selectAll()),
                  btn("none",()->samples.getSelectionModel().clearSelection()),btn("applyRule",()->{
                    var g=pick(ranking);if(g!=null)setRule(g.framing());else screen.say(t("pickRule"));
                })),ranking,reason);
        content.setMinHeight(355);
        return scroll(content);
    }
    private void configure(){
        var f=screen.profile().framing();
        var kind=choose("rule",f.kind(),LabFraming.kinds().toArray(String[]::new));
        var size=input("fixedSize",f.size());var offset=input("offset",f.offset());
        var width=choose("width",""+f.width(),"1","2","4");var order=choose("order",f.order(),"BE","LE");
        var header=input("header",f.header());var inclusive=new CheckBox(t("inclusive"));inclusive.setSelected(f.inclusive());
        var min=input("min",f.min());var max=input("max",f.max());var delimiter=input("delimiter",f.delimiter());
        Runnable update=()->{
            String mode=kind.getValue();
            boolean length=mode.equals("LENGTH"),prefix=length||mode.equals("VARINT");
            width.setDisable(!length);order.setDisable(!length);offset.setDisable(!prefix);
            header.setDisable(!prefix);inclusive.setDisable(!prefix);
            delimiter.setDisable(!mode.equals("DELIMITER"));size.setDisable(!mode.equals("FIXED"));
        };
        kind.setOnAction(e->update.run());update.run();
        form("configure",()->{
            var rule=new Framing(kind.getValue(),number(size),number(offset),Integer.parseInt(width.getValue()),
                order.getValue(),number(header),inclusive.isSelected(),number(min),number(max),text(delimiter));
            LabFraming.validate(rule);setRule(rule);
        },row(6,named("rule",kind),named("fixedSize",size),named("delimiter",delimiter)),
          row(6,named("offset",offset),named("width",width),named("order",order),named("header",header)),
          inclusive,row(6,named("min",min),named("max",max)),note(t("framingHelp")));
    }
    private void setRule(Framing f){
        var p=screen.profile();screen.edit(p.messages(),f,p.pipeline());
    }
    private void suggest(){
        var sources=new ArrayList<>(samples.getSelectionModel().getSelectedItems());
        if(sources.isEmpty()&&screen.sample()!=null)sources.add(screen.sample());
        if(sources.isEmpty()){screen.say(t("empty"));return;}
        var current=screen.profile().framing();
        ranking.getItems().clear();
        screen.job(cancel->{
            var blocks=new ArrayList<byte[]>();
            long bytes=0;
            for(var item:sources){
                if(!inspectable(item))throw new IllegalArgumentException("OPAQUE");
                if((bytes+=item.length())>16777216||blocks.size()>=256)throw new IllegalArgumentException("ASSISTANT_LIMIT");
                blocks.add(screen.lab.bytes(item,cancel));
                if(blocks.size()%8==0)screen.progress(cancel,blocks.size(),sources.size());
            }
            var guesses=new ArrayList<>(LabFraming.suggest(blocks,cancel));
            if(guesses.stream().noneMatch(g->g.framing().equals(current)))guesses.addAll(LabFraming.compare(List.of(current),blocks,cancel));
            return guesses;
        },guesses->{
            ranking.getItems().setAll(guesses);
            reason.setText(guesses.stream().noneMatch(g->g.compatible()>=2&&g.compatible()>g.incompatible()&&
                 !g.framing().kind().equals("SINGLE"))?t("noGuess"):t("maybe"));
        });
    }
    static boolean inspectable(Sample s){
        return Set.of("COMPLETE","PARTIAL","INCOMPLETE","FRAGMENTED","TRUNCATED","UNKNOWN").contains(s.integrity());
    }
    Node pipeline(){
        var kind=choose("step","GZIP",LabPipeline.kinds().toArray(String[]::new));
        var start=input("offset",0);var size=input("size",-1);
        start.disableProperty().bind(kind.valueProperty().isNotEqualTo("RANGE"));
        size.disableProperty().bind(start.disableProperty());
        pipeline.getColumns().clear();
        column(pipeline,t("step"),180,Step::kind);
        column(pipeline,t("offset"),110,Step::offset);
        column(pipeline,t("size"),110,Step::size);
        pipeline.getColumns().forEach(c->c.setSortable(false));
        column(stages,t("step"),110,s->s.step().kind());
        column(stages,t("status"),110,s->t(s.status()));
        column(stages,t("details"),240,s->s.note().startsWith("TOKENS_")?t("tokens")+" "+s.note().substring(7):clip(t(s.note()),250));
        column(stages,t("engine"),150,Stage::version);
        var hint=note(t("pipelineHelp"));hint.setMinHeight(Region.USE_PREF_SIZE);
        var content=stack(hint,
             row(6,named("step",kind),named("offset",start),named("size",size),btn("push",()->{
                try{
                    boolean range="RANGE".equals(kind.getValue());
                    changeSteps(update(screen.profile().pipeline(),-1,
                        new Step(kind.getValue(),range?number(start):0,range?number(size):-1,"")));
                }catch(IllegalArgumentException ex){screen.say(diagnostic(ex));}
             },"primary")),
             pipeline,actions(btn("pop",()->move(0)),btn("earlier",()->move(-1)),btn("later",()->move(1)),
                 btn("try",screen::preview),btn("inspectFormats",this::inspect)),stages,
             actions(btn("before",()->view(false)),btn("after",()->view(true)),note(t("traceHelp"))));
        content.setMinHeight(380);
        return scroll(content);
    }
    private void changeSteps(List<Step> next){
        var p=screen.profile();LabPipeline.validate(next);screen.edit(p.messages(),p.framing(),next);
    }
    private void move(int delta){
        int n=pipeline.getSelectionModel().getSelectedIndex();
        if(n<0){screen.say(t("pickStep"));return;}
        var items=new ArrayList<>(pipeline.getItems());
        if(n+delta<0||n+delta>=items.size())return;
        if(delta==0)items.remove(n);else Collections.swap(items,n,n+delta);
        changeSteps(items);
        pipeline.getSelectionModel().select(n+delta);
    }
    private void inspect(){
        if(screen.source==null){screen.say(t("empty"));return;}
        if(!inspectable(screen.sample())){screen.say(t("OPAQUE"));return;}
        byte[] source=screen.source;
        screen.job(token->LabPipeline.inspect(source,token),results->{
            stages.getItems().setAll(results);screen.say(t("sourceOnly"));
        });
    }
    private void view(boolean after){
        var selected=pick(stages);
        if(selected==null){screen.say(t("pickStep"));return;}
        var data=after?selected.output():selected.input();
        String title=screen.sample().name()+" · "+selected.step().kind()+" · "+t(after?"after":"before")+" · "+selected.version();
        class Viewer {
            final InspectorHex hex=new InspectorHex(new InspectorText(ui),this::page,()->{});
            void page(long offset,int count){
                int end=(int)Math.min(data.length,offset+Math.max(count,InspectorHex.WINDOW));
                hex.show(Arrays.copyOfRange(data,(int)offset,end),offset,data.length,end,false,count);
            }
        }
        var viewer=new Viewer();viewer.hex.setPrefHeight(320);viewer.page(0,0);
        var dialog=dialog(ui,title,"lab-stageDialog",stack(note(title),note(t("derivedHelp")),viewer.hex),780);
        dialog.getDialogPane().getButtonTypes().add(new ButtonType(t("close"),ButtonBar.ButtonData.CANCEL_CLOSE));
        dialog.show();
    }

    private record Entry(String key,String type,String value,boolean blank){}
    private final TableView<Entry> entries=grid("entries","noFields");
    private TextField key,value;
    private final CheckBox explicitEmpty=new CheckBox(t("blank"));
    private Message snapshot;
    Node encode(){
        key=input("key","");value=input("value","");
        column(entries,t("fieldName"),200,Entry::key);
        column(entries,t("type"),100,Entry::type);
        column(entries,t("value"),200,e->e.blank()?"∅":clip(e.value(),120));
        entries.getColumns().forEach(c->c.setSortable(false));
        entries.getSelectionModel().selectedItemProperty().addListener((o,b,e)->{
            if(e!=null){key.setText(e.key());value.setText(e.value());explicitEmpty.setSelected(e.blank());}
        });
        types.setOnAction(e->template());
        value.setOnAction(e->enter());
        output.setId("lab-output");output.setEditable(false);output.setWrapText(true);
        output.setPrefRowCount(3);output.getStyleClass().add("mono");
        verification.setId("lab-check");
        var content=stack(note(t("encodeHelp")),row(6,label(t("types")),types,btn("reset",()->{snapshot=null;template();})),
                entries,row(5,named("key",key),named("value",value),explicitEmpty,btn("enter",this::enter)),note(t("encodeHint")),
                actions(btn("generate",this::generate,"primary"),keep,export),verification,output);
        content.setMinHeight(425);
        return scroll(content);
    }
    private void template(){
        Message current=types.getValue();
        if(current==null||current.equals(snapshot))return;
        snapshot=current;
        invalidate();entries.getItems().clear();
        for(Field f:current.fields()){
            String initial=f.constant();
            if(current.name().equals("Beacon")&&current.id().equals("1")){
                if(f.name().equals("name"))initial="Nova";
                if(f.name().equals("level"))initial="17";
            }
            if(current.name().equals("Orbit")&&f.name().equals("radius"))initial="42";
            entries.getItems().add(new Entry(f.name(),f.type(),initial,false));
        }
        entries.getSelectionModel().selectFirst();
    }
    private void enter(){
        if(text(key).isEmpty())return;
        var list=entries.getItems();
        for(int i=0;i<list.size();i++)if(list.get(i).key().equals(text(key))){
            list.set(i,new Entry(text(key),list.get(i).type(),value.getText(),value.getText().isEmpty()&&explicitEmpty.isSelected()));
            entries.getSelectionModel().select(i);invalidate();return;
        }
        if(list.size()>=4096){screen.say(t("COUNT"));return;}
        list.add(new Entry(text(key),"",value.getText(),value.getText().isEmpty()&&explicitEmpty.isSelected()));invalidate();entries.getSelectionModel().selectLast();
    }
    private void invalidate(){
        fixture=null;keep.setDisable(true);export.setDisable(true);
        verification.setText("");output.clear();
    }
    private void generate(){
        enter();invalidate();
        Profile profile=screen.profile();
        Message message=types.getValue();
        var values=new LinkedHashMap<String,String>();
        for(var e:entries.getItems())if(!e.value().isEmpty()||e.blank())values.put(e.key(),e.value());
        record Check(byte[] bytes,String preview,boolean same){}
        screen.job(cancel->{
            byte[] data=LabService.encode(profile,message.name(),values,cancel);
            Trial result=LabService.decode(profile,message.name(),message.direction(),data,"COMPLETE",cancel);
            if(!result.status().equals("SUCCESS")||result.remaining()!=0||result.messages().size()!=1)
                throw new IllegalArgumentException("ROUND_TRIP");
            var decoded=LabCodec.values(result.messages().getFirst().decoded());
            var again=LabService.encode(profile,message.name(),decoded,cancel);
            return new Check(data,HexFormat.ofDelimiter(" ").formatHex(data,0,Math.min(data.length,4096)),Arrays.equals(data,again));
        },check->{
            fixture=check.bytes();
            output.setText(check.preview()+(fixture.length>4096?" …":""));
            verification.setText(t("generated")+" "+fixture.length+" B · "+t(check.same()?"identical":"different"));
            keep.setDisable(false);export.setDisable(false);
        });
    }
    private void keep(){
        var s=new Sample(0,t("generated")+" "+types.getValue().name(),"DEVELOPMENT","","BOTH",
                System.currentTimeMillis(),"COMPLETE",null,fixture);
        screen.load(s);screen.select(1);
    }
    private void export(){
        var chooser=new FileChooser();
        chooser.setInitialFileName("OpenTheDoor-synthetic-"+System.currentTimeMillis()+".bin");
        var file=chooser.showSaveDialog(ui.stage);
        var bytes=fixture;
        if(file!=null){
            screen.job(token->Files.write(file.toPath(),bytes,StandardOpenOption.CREATE_NEW),ignored->screen.say(t("savedFile")));
            screen.cancel.setDisable(true);
        }
    }
}
