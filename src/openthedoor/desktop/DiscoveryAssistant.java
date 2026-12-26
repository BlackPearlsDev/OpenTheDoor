package openthedoor.desktop;

import javafx.animation.*;
import javafx.util.Duration;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import openthedoor.storage.CaptureJob;
import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.NetworkControls.*;
import static openthedoor.desktop.DiscoveryTools.t;

final class DiscoveryAssistant {
    private final Workspace ui;
    private final Runnable[] actions;
    private final VBox body=new VBox(12);
    private final ToggleGroup sources=new ToggleGroup();
    private final Dialog<ButtonType> window;
    private final CheckBox consent;
    private final Button next;
    private final Button back;
    private final Timeline timer=new Timeline(new KeyFrame(Duration.millis(350),e->update()));
    private CaptureJob job;
    private CaptureJob waitingFor;
    private final Label stats=note("");
    private int step,source;

    static void open(Workspace ui,Runnable chooseFile,Runnable openLive,Runnable demo){
        new DiscoveryAssistant(ui,demo,chooseFile,openLive).display();
    }
    private DiscoveryAssistant(Workspace ui,Runnable... actions){
        this.ui=ui;this.actions=actions;
        consent=new CheckBox(t(ui,"consent"));consent.setId("scopeOk");consent.setWrapText(true);
        var choices=new String[]{"demo","import","live"};
        for(int i=0;i<choices.length;i++){
            var option=new RadioButton(t(ui,choices[i]));
            option.setUserData(i);option.setToggleGroup(sources);
            option.setSelected(i==0);
        }
        next=button("",this::advance,"primary");
        back=button(t(ui,"back"),()->{step--;display();});
        body.setPrefHeight(300);
        window=dialog(ui,t(ui,"guide"),"dc-assistantDialog",body,568);
        window.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        ((Button)window.getDialogPane().lookupButton(ButtonType.CLOSE)).setText(t(ui,"close"));
        window.setOnHidden(e->timer.stop());
        timer.setCycleCount(Animation.INDEFINITE);
    }

    private CaptureJob current(){
        var service=ui.discovery.service();
        return source==2?service.liveJob():service.fileJob();
    }
    private void advance(){
        if(step==0){source=(int)sources.getSelectedToggle().getUserData();consent.setSelected(false);}
        if(step==2){
            var old=current();
            actions[source].run();
            if(source==2){
                waitingFor=old;
                timer.play();
                return;
            }
            job=current();
            if(job==null || old==job){stats.setText(t(ui,"noStart"));return;}
        }
        if(step==4){window.close();return;}
        step++;display();
    }
    private void update(){
        if(step==2){
            if(current()==null || current()==waitingFor)return;
            job=current();step++;display();return;
        }
        var p=job.progress();
        stats.setText(ui.discovery.t(p.state())+"  ·  "+p.stored()+" "+t(ui,"packets")+"  ·  "+p.flows()+" "+t(ui,"flows")+
                "  ·  "+p.destinations()+" "+t(ui,"destinations")+"  ·  "+p.domains()+" "+t(ui,"names")+
                "\n"+t(ui,"loss")+"  "+(p.dropped()==null?t(ui,"unknown"):p.dropped())+
                "  ·  "+t(ui,"missed")+"  "+(p.rejected()+p.incomplete())+"   "+ui.discovery.t(p.issue()));
        next.setDisable(p.active());
        if(!p.active())timer.stop();
    }
    private void display(){
        timer.stop();
        body.getChildren().setAll(label("0"+(step+1)+"  /  05","eyebrow"),label(t(ui,"step"+step),"section-title"));
        back.setVisible(step==1||step==2);
        next.disableProperty().unbind();
        next.setDisable(false);
        next.setId(step==4?"stepFinish":step==2?"stepStart":"stepNext");
        next.setText(t(ui,step==4?"finish":step==2?"start":"next"));
        switch(step){
            case 0 -> {
                for(var choice:sources.getToggles())body.getChildren().add((RadioButton)choice);
                body.getChildren().add(note(t(ui,"safe")));
            }
            case 1 -> {
                body.getChildren().addAll(note(t(ui,"scope"+source)),consent);
                next.disableProperty().bind(consent.selectedProperty().not());
            }
            case 2 -> {
                stats.setText("");
                body.getChildren().addAll(note(t(ui,"start"+source)),stats);
            }
            case 3 -> {
                var stop=button(t(ui,"stop"),()->job.stop(),"compact");
                body.getChildren().addAll(stats,note(t(ui,"detected")),stop);
                timer.play();update();
            }
            case 4 -> {
                var p=job.progress();
                body.getChildren().addAll(stats,note(t(ui,p.stored()==0?"none":p.source().equals("DEMO")&&p.stored()==10?"example":"result")),
                        note(t(ui,"interpret")));
            }
            default -> throw new IllegalStateException();
        }
        body.getChildren().add(row(12,back,space(),next));
        if(!window.isShowing())window.show();
    }
}
