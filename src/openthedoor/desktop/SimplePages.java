package openthedoor.desktop;

import java.util.ArrayDeque;
import java.util.List;
import java.util.function.Consumer;
import javafx.scene.control.Button;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import openthedoor.storage.AutoMessages.Page;
import openthedoor.storage.AutoMessages.Row;
import static openthedoor.desktop.GuideUi.link;

/** Keep at most the live page and the one being viewed. Other pages are only cursors. */
final class SimplePages {
    private final SimpleWorkspace workspace;
    private final Consumer<List<Row>> display;
    private final ArrayDeque<Long> newerBounds=new ArrayDeque<>();
    private Page last,showing;
    private boolean frozen,busy,active;
    private long revision;
    private Button older,newer,latest,pause;

    SimplePages(SimpleWorkspace workspace,Consumer<List<Row>> display){
        this.workspace=workspace;
        this.display=display;
    }
    private String t(String key){return workspace.t(key);}

    void reset(){
        revision++;
        busy=frozen=false;
        newerBounds.clear();
        last=showing=null;
    }

    Page displayed(){return showing;}
    void update(Page page){
        last=page;
        if(!frozen)show(page);
    }
    private void show(Page page){
        showing=page;
        display.accept(page.rows());
        state();
    }
    private void live(){
        revision++;
        workspace.cancelPage();
        busy=frozen=false;
        newerBounds.clear();
        if(last!=null)show(last);
        else state();
    }
    private void step(boolean back){
        if(busy || showing==null || back && !showing.earlier() || !back && newerBounds.isEmpty())return;
        long before=back?showing.oldest():newerBounds.getLast();
        if(before<=0 || showing.newest()==Long.MAX_VALUE)return;
        long cursor=showing.newest()+1;
        boolean wasFrozen=frozen;
        frozen=busy=true;
        state();
        load(before,page->{
            if(page==null){
                frozen=wasFrozen;
                if(!frozen && last!=null)show(last);
                return;
            }
            if(back)newerBounds.addLast(cursor);
            else newerBounds.removeLast();
            show(page);
        });
    }
    private void load(long before,Consumer<Page> result){
        long ticket=++revision;
        workspace.olderPage(before,page->{
            if(revision!=ticket)return;
            busy=false;
            if(page==null)workspace.event("attention",t("decodeError"));
            result.accept(page);
            state();
        });
    }
    void privacyChanged(){
        revision++;
        busy=false;
        last=null;
        if(!frozen || showing==null || showing.newest()==Long.MAX_VALUE){reset();return;}
        long cursor=showing.newest()+1;
        showing=null;
        busy=true;
        state();
        load(cursor,page->{if(page!=null)show(page);else live();});
    }
    private void state(){
        if(older==null)return;
        boolean history=showing!=null && showing.earlier();
        older.setVisible(history || !newerBounds.isEmpty());
        older.setDisable(busy || !history);
        newer.setVisible(!newerBounds.isEmpty());
        newer.setDisable(busy);
        pause.setVisible(active && !frozen);
        pause.setDisable(showing==null);
        latest.setVisible(frozen);
        latest.setText(t(active?"resume":"latest"));
        latest.setTooltip(new Tooltip(t(active?"resumeHelp":"latestHelp")));
    }
    HBox controls(boolean recording){
        active=recording;
        older=link("simple-older",t("older"),()->step(true));
        newer=link("simple-newer",t("newer"),()->step(false));
        latest=link("simple-latest","",this::live);
        pause=link("simple-pause",t("pause"),()->{frozen=true;state();});
        pause.setTooltip(new Tooltip(t("pauseHelp")));
        older.setTooltip(new Tooltip(t("olderHelp")));
        newer.setTooltip(new Tooltip(t("newerHelp")));
        for(var button:List.of(older,newer,pause,latest))button.managedProperty().bind(button.visibleProperty());
        latest.getStyleClass().add("simple-resume");
        state();
        return Controls.row(2,older,newer,pause,latest);
    }
}
