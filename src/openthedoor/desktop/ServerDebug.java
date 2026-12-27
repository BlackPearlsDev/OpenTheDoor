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

import javafx.animation.PauseTransition;
import javafx.util.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import static java.nio.charset.StandardCharsets.UTF_8;

final class ServerDebug extends ServerSupport {
    final ServerTools owner;
    final Server s;
    final Node page;
    final PacketForm packet;
    private final ComboBox<String> initial;
    private final TextArea overrides=area("",2,true),output=area("",4,false);
    private final Label status=label("","sv-title");
    private final TableView<Trace> steps=grid("timeline","debugTip");
    private final PauseTransition timer=new PauseTransition(Duration.millis(230));
    private final Button play=btn("play",()->advance(true),"primary"),step=btn("step",()->advance(false));
    private ScenarioEngine.Session session;
    private ScenarioEngine.Execution run;
    private AtomicBoolean cancel=new AtomicBoolean();
    private boolean auto,busy,http;
    private int sequence;
    ServerDebug(ServerTools tools){
        super(tools.ui);owner=tools;s=owner.current.get();
        initial=options("initial",s.states(),s.initial(),Function.identity());
        packet=new PacketForm(s);
        var samples=new LinkedHashMap<String,Input>();
        for(var fixture:s.tests()){
            int index=0;
            for(var input:fixture.events())samples.put(fixture.name()+" / "+(++index)+" · "+input.event(),input);
        }
        var choose=options("vectors",List.copyOf(samples.keySet()),null,Function.identity());
        choose.setOnAction(e->{if(choose.getValue()!=null)packet.load(samples.get(choose.getValue()));});
        samples.entrySet().stream().filter(e->!e.getValue().event().equals("CONNECT")).findFirst().ifPresent(e->{
            choose.setValue(e.getKey());packet.load(e.getValue());
        });
        timer.setOnFinished(e->{if(auto&&pageActive())advance(true);else auto=false;});
        status.setId("sv-debug-state");status.setText(t("debugTip"));
        output.setId("sv-debug-reply");
        column(steps,"ms",90,Trace::at);column(steps,t("flow"),110,Trace::flow);
        column(steps,t("node"),68,Trace::node);column(steps,t("action"),105,x->t("kind."+x.kind()));
        column(steps,t("sessionState"),105,Trace::state);column(steps,t("details"),210,Trace::note);
        steps.setRowFactory(v->{
            var row=new TableRow<Trace>();
            row.setOnMouseClicked(e->{if(!row.isEmpty()&&e.getClickCount()==2){
                var x=row.getItem();ui.servers.showGraph(x.flow(),x.node());
            }});
            return row;
        });
        var hint=note(t("wireInfo"));hint.setMinHeight(Region.USE_PREF_SIZE);
        var left=stack(hint,choose,packet.controls,named("initial",initial),named("overrides",overrides));
        var right=stack(status,steps,named("previewValues",output));
        var split=new SplitPane(scroll(left),right);split.setDividerPositions(.41);VBox.setVgrow(split,Priority.ALWAYS);
        page=stack(actions(play,step,btn("pause",()->{auto=false;timer.stop();}),btn("reset",this::stop)),split);
    }
    private boolean pageActive(){return page.getScene()!=null&&owner.current.get()==s&&owner.debug==this;}
    void stop(){
        cancel.set(true);cancel=new AtomicBoolean();timer.stop();auto=false;busy=false;
        session=null;run=null;steps.getItems().clear();output.clear();status.setText(t("debugTip"));
        toggle(false);initial.setDisable(false);overrides.setDisable(false);
    }
    private void toggle(boolean value){play.setDisable(value);step.setDisable(value);}
    private record Step(ScenarioEngine.Session session,ScenarioEngine.Execution run,Output output){}
    private void advance(boolean continuous){
        if(busy)return;
        auto=continuous;timer.stop();
        var ticket=cancel;var oldSession=session;var oldRun=run;
        Input input;Map<String,String> values;
        try{
            input=oldRun==null?packet.packetValue():null;
            values=oldSession==null?pairs(overrides.getText()):Map.of();
        }catch(IllegalArgumentException ex){status.setText(t("badPacket"));return;}
        var state=initial.getValue();
        busy=true;toggle(true);
        if(input!=null){sequence++;http=input.event().equals("HTTP");}
        ui.async(()->{
            var sess=oldSession==null?ScenarioEngine.compile(s).session(state,values):oldSession;
            var cursor=oldRun==null?sess.begin(input,ticket::get):oldRun;
            if(!cursor.done())cursor.step();
            return new Step(sess,cursor,cursor.snapshot());
        },result->{
            if(ticket.get())return;
            busy=false;toggle(false);
            if(owner.current.get()!=s){stop();return;}
            session=result.session();run=result.run();
            var out=result.output();Trace last=out.trace().isEmpty()?null:out.trace().getLast();
            initial.setDisable(true);overrides.setDisable(true);
            String current=run.done()&&last!=null?last.node():run.current();
            if(!current.isEmpty()&&!run.flow().isEmpty())owner.focus.accept(run.flow(),current);
            status.setText("#"+sequence+"  ·  "+out.status()+"  "+out.state()+"   "+run.flow()+" / "+current
                +"   "+out.message()+"  "+out.error()+"  +"+out.delay()+" ms");
            steps.getItems().setAll(out.trace());
            if(last!=null){steps.getSelectionModel().selectLast();steps.scrollTo(last);}
            var text=new StringBuilder(pairs(out.values()));
            for(var reply:out.replies()){
                var data=reply.body();int n=Math.min(data.length,1024);
                text.append("\n→ ").append(data.length).append(" B  ").append(http?reply.contentType()+" "+reply.status():"").append("  +").append(reply.delay()).append(" ms\n")
                    .append(HexFormat.ofDelimiter(" ").formatHex(data,0,n)).append(n<data.length?" …":"");
                if(!reply.binary())text.append("\n").append(new String(data,0,n,UTF_8));
            }
            output.setText(text.toString());
            if(run.done()){
                run=null;auto=false;
                if(out.close()){session=null;initial.setDisable(false);overrides.setDisable(false);}
            }else if(auto)timer.playFromStart();
        },()->{if(!ticket.get()){busy=false;toggle(false);status.setText(t("debugError"));}});
    }
}
