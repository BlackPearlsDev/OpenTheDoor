package openthedoor.desktop;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
import openthedoor.storage.AutoMessages.Row;
import static openthedoor.desktop.GuideUi.*;
import static openthedoor.desktop.Controls.row;
import static openthedoor.desktop.Controls.space;

/** Bounded, selectable derived messages. The inspector remains the complete raw view. */
final class SimpleMessages {
    private static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());
    private final SimpleWorkspace workspace;
    private final GuidedPane guide;
    private final GuideMonitor monitor;
    private List<Row> rows=List.of();
    private Row selected;
    private String filter="ALL";
    private boolean discoveries;
    private TableView<Row> table;
    private TextArea content;
    private Button copy, inspect;
    private Label explanation,count;
    private VBox findings;
    private double divider=.54;
    private boolean changing;

    SimpleMessages(SimpleWorkspace workspace,GuidedPane guide){
        this.workspace=workspace;this.guide=guide;monitor=guide.monitor;
    }
    private String t(String key){return workspace.t(key);}
    void reset(){filter="ALL";discoveries=false;discard();}
    void discard(){
        rows=List.of();selected=null;
        if(table!=null){table.getItems().clear();show(null);}
    }
    void rows(List<Row> next){rows=next;apply();}
    private boolean visible(Row r){
        return switch(filter){
            case "ALL" -> true;
            case "SENT","RECEIVED","FORWARD","REVERSE" -> filter.equals(r.direction());
            case "UNKNOWN" -> filter.equals(r.category()) || filter.equals(r.format());
            default -> filter.equals(r.category());
        };
    }
    private void apply(){
        if(table==null)return;
        var list=rows.stream().filter(this::visible).toList();
        var prior=selected;
        int previous=table.getSelectionModel().getSelectedIndex();
        changing=true;
        table.getItems().setAll(list);
        table.getSelectionModel().clearSelection();
        int index=prior==null?-1:list.indexOf(prior);
        if(index<0 && prior!=null){
            for(int i=0;i<list.size();i++){
                var r=list.get(i);
                if(r.seq()==prior.seq() && r.flow()==prior.flow() && r.direction().equals(prior.direction())){
                    index=i;break;
                }
            }
        }
        if(index>=0)table.getSelectionModel().select(index);
        if(!list.isEmpty() && (index<0 || previous<0))table.scrollTo(index>=0?index:list.size()-1);
        changing=false;
        show(index<0?null:list.get(index));
        count.setText(list.size()==rows.size()?""+list.size():list.size()+" / "+rows.size());
        if(discoveries)discover();
    }
    String format(Row r){
        return r.format().replace("UNKNOWN",t("unknown")).replace("PROFILE",t("profile"));
    }
    private String note(Row r){return t("note."+r.note());}
    private void show(Row item){
        if(changing)return;
        selected=item;
        String display=item==null?"":item.content().isBlank()?note(item):item.content();
        if(!content.getText().equals(display)){
            content.setText(display);content.positionCaret(0);
        }
        content.setPromptText(t("select"));
        explanation.setText(item==null?t("content"):format(item)+"   ·   "+note(item));
        explanation.setTooltip(new Tooltip(explanation.getText()));
        copy.setDisable(item==null || item.content().isBlank());
        inspect.setDisable(item==null);
    }
    private void copy(){
        if(selected==null || selected.content().isBlank())return;
        var clip=new ClipboardContent();
        clip.putString(selected.content());
        if(Clipboard.getSystemClipboard().setContent(clip))workspace.event("ok",t("copied"));
    }
    private void discover(){
        if(findings==null)return;
        var formats=rows.stream().map(this::format).distinct().limit(12).toList();
        var endpoints=rows.stream().map(Row::destination).filter(s->!s.isBlank()).distinct().limit(12).toList();
        var clues=monitor.test?List.<String>of():guide.clues();
        var s=monitor.test?null:guide.summary;
        var parts=findings.getChildren();
        parts.setAll(section(t("findings")),caption(guide.t("engine")),
                text(s==null?"—":String.join(", ",s.engines())+"  "+String.join(", ",s.architectures())),
                caption(guide.t("static")),text(clues.isEmpty()?guide.t("none"):String.join("\n",clues)),
                caption(t("observed")),text(endpoints.isEmpty()?"—":String.join("\n",endpoints)),
                text(String.join(" · ",formats)),caption(guide.t("link")),text(monitor.relation()),
                caption(guide.t("hypothesis")),caption(t("limits")));
        if(s!=null && s.limited())parts.add(warning(guide.t("limited")));
        if(guide.hasSource())parts.add(caption(t("technical")+"  "+monitor.source().id()));
    }

    private void diagnostic(){
        var view=monitor.diagnostic();
        // Keep the live controls and session on the same workspace while the explanation is open.
        if(view instanceof VBox box && box.getChildren().getLast() instanceof FlowPane)box.getChildren().removeLast();
        var dialog=NetworkControls.dialog(guide.ui,guide.t("diagnostic"),"simple-diagnosis",view,630);
        dialog.getDialogPane().getButtonTypes().add(new ButtonType(t("close"),ButtonBar.ButtonData.CANCEL_CLOSE));
        dialog.show();
    }

    VBox view(boolean busy){
        table=new TableView<>();
        table.setId("simple-messages");table.setAccessibleText(t("messages"));
        table.setMinHeight(78);table.setMinWidth(0);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        NetworkControls.column(table,guide.t("time"),90,r->r.time()==null?"—":CLOCK.format(Instant.ofEpochMilli(r.time())));
        NetworkControls.column(table,t("direction"),103,r->t("dir."+r.direction()));
        NetworkControls.column(table,guide.t("destination"),202,Row::destination);
        NetworkControls.column(table,t("format"),151,this::format);
        NetworkControls.column(table,guide.t("bytes"),76,Row::size);
        NetworkControls.column(table,t("preview"),330,r->r.preview().isBlank()?note(r):r.preview());
        for(var c:table.getColumns())c.setSortable(false);
        var empty=caption(t(guide.active()?"quiet":guide.hasSource()?"noMatches":"placeholder"));
        empty.setAlignment(Pos.CENTER);
        table.setPlaceholder(empty);
        table.getColumns().get(0).setMinWidth(83);
        table.getColumns().get(4).setMinWidth(72);
        table.getSelectionModel().selectedItemProperty().addListener((o,b,a)->show(a));
        var filters=new ComboBox<String>();
        filters.setId("simple-filter");filters.setAccessibleText(t("filter"));
        filters.setConverter(NetworkControls.display(key->t("filter."+key)));
        filters.getItems().setAll("ALL","SENT","RECEIVED","READABLE","BINARY","ENCRYPTED","UNKNOWN");
        if(!monitor.capture.isBlank())filters.getItems().addAll("FORWARD","REVERSE");
        filters.setValue(filter);
        filters.setOnAction(e->{filter=filters.getValue();apply();});
        filters.setTooltip(new Tooltip(t("directionHelp")));
        count=Controls.label("","simple-count");
        var raw=link("simple-raw",t("raw"),()->monitor.inspectSource(0,0));
        raw.setDisable(!guide.hasSource());
        var diagnostic=link("simple-diagnostic",t("diagnostic"),this::diagnostic);
        diagnostic.setDisable(!guide.hasSource() && monitor.error().isBlank());
        var export=secondary("simple-export",t("export"),()->workspace.export(rows,selected));
        export.setDisable(busy || !guide.hasRun() && !guide.hasSource());
        var more=link("simple-findings","",()->{});
        more.setDisable(!guide.hasRun() && !guide.hasSource());
        var bar=row(7,section(t("messages")),count,filters,space(),raw,diagnostic,more,export);
        for(Node action:List.of(raw,diagnostic,more,export)){
            action.visibleProperty().bind(action.disableProperty().not());
            action.managedProperty().bind(action.visibleProperty());
        }
        var grid=new VBox(5,table);grid.setMinHeight(75);grid.setMinWidth(0);
        VBox.setVgrow(table,Priority.ALWAYS);
        content=new TextArea();content.setEditable(false);content.setWrapText(true);
        content.setId("simple-content");content.setAccessibleText(t("content"));
        content.getStyleClass().add("simple-content");content.setMinHeight(42);content.setPrefRowCount(5);
        explanation=Controls.label("","simple-detail");explanation.setMinWidth(0);
        copy=link("simple-copy",t("copy"),this::copy);
        inspect=secondary("simple-detail",t("inspect"),()->{
            if(selected!=null)monitor.inspectSource(selected.flow(),selected.seq());
        });
        var sensitive=new CheckBox(t("sensitive"));sensitive.setId("simple-private");
        sensitive.setTooltip(new Tooltip(t("sensitiveHelp")));sensitive.setSelected(workspace.sensitive());
        sensitive.setDisable(!guide.hasSource());
        sensitive.setOnAction(e->{
            if(sensitive.isSelected() && !NetworkControls.confirm(guide.ui,t("sensitive"),t("sensitiveHelp"),false)){
                sensitive.setSelected(false);return;
            }
            workspace.reveal(sensitive.isSelected());
        });
        var lower=new VBox(4,row(6,explanation,space(),sensitive,copy,inspect),content);
        for(Node action:List.of(sensitive,copy,inspect)){
            action.setVisible(guide.hasSource());action.setManaged(action.isVisible());
        }
        lower.setMinHeight(86);lower.setMinWidth(0);
        VBox.setVgrow(content,Priority.ALWAYS);
        var split=new SplitPane(grid,lower);split.setId("simple-split");
        split.setMinHeight(0);split.setMinWidth(0);
        split.setOrientation(Orientation.VERTICAL);
        split.setDividerPositions(divider);
        split.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_RELEASED,e->divider=split.getDividerPositions()[0]);
        findings=new VBox(8);findings.setPadding(new Insets(4,8,8,12));
        var side=new ScrollPane(findings);side.setFitToWidth(true);side.setPrefWidth(260);side.setMinWidth(0);
        var core=new BorderPane(split);core.setMinHeight(0);core.setMinWidth(0);
        Runnable toggle=()->{
            more.setText((discoveries?"▾  ":"▸  ")+t("findings"));
            core.setRight(discoveries?side:null);
            if(discoveries)discover();
        };
        more.setOnAction(e->{discoveries=!discoveries;toggle.run();});toggle.run();
        var body=new VBox(5,bar,core);body.setMinHeight(0);body.setMinWidth(0);
        VBox.setVgrow(core,Priority.ALWAYS);
        apply();
        return body;
    }
}
