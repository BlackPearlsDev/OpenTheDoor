package openthedoor.desktop;

import java.util.concurrent.Executor;
import javafx.animation.PauseTransition;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.util.Duration;

/** Keep display options only. Never persist search terms, packet text or the raw-data opt-in. */
final class DesktopLayout {
    private final Preferences preferences;
    private final PauseTransition timer=new PauseTransition(Duration.millis(450));
    private final Executor io;
    private final Runnable warning;
    private boolean dirty;

    DesktopLayout(Preferences preferences, Executor io, Runnable warning) {
        this.preferences=preferences;
        this.io=io;
        this.warning=warning;
        timer.setOnFinished(e->flush());
    }
    boolean closed;
    void close() { closed=true; flush(); }
    void flush() {
        timer.stop();
        if(!dirty)return;
        dirty=false;
        io.execute(()->{
            if(!preferences.save())javafx.application.Platform.runLater(warning);
        });
    }
    boolean flag(String key,boolean fallback){return preferences.flag(key,fallback);}
    double dimension(String key,double fallback,double min,double max){return preferences.dimension(key,fallback,min,max);}
    void put(String key,Object value) {
        if(closed)return;
        preferences.layout(key,value);
        dirty=true;
        timer.playFromStart();
    }
    void split(SplitPane pane,String key,double initial) {
        pane.setId("pi-"+key);
        pane.setDividerPositions(dimension(key,initial,.08,.92));
        pane.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_RELEASED,
                e->{
                    if(e.getTarget() instanceof javafx.scene.Node n&&n.getParent()==pane
                            &&n.getStyleClass().contains("split-pane-divider"))
                        put(key,pane.getDividerPositions()[0]);
                });
    }

    // Only the width of unconstrained columns represents a user's choice.
    void column(TableView<?> table,String group,String key,boolean visible) {
        setup(table,table.getColumns().getLast(),group+"."+key,visible);
    }
    private void setup(TableView<?> table,TableColumn<?,?> col,String id,boolean visible){
        table.setTableMenuButtonVisible(true);
        col.setId(id.replace('.','-'));
        double minimum=table.getId()!=null&&table.getId().equals("dc-table")?60:36;
        col.setPrefWidth(dimension(id,col.getPrefWidth(),minimum,1600));
        col.setMinWidth(minimum);
        col.setMaxWidth(1600);
        col.setVisible(flag(id+".visible",visible));
        col.visibleProperty().addListener((o,b,v)->put(id+".visible",v));
        col.widthProperty().addListener((o,b,v)->{
            if(table.getScene()!=null && col.isVisible() && v.doubleValue()>=minimum &&
                    table.getColumnResizePolicy()==TableView.UNCONSTRAINED_RESIZE_POLICY)
                put(id,Math.round(v.doubleValue()));
        });
    }

    void columns(TableView<?> table) {
        int n=0;
        for(var col:table.getColumns())setup(table,col,table.getId()+"."+n++,true);
    }
}
