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
import openthedoor.storage.AutoMessages.Page;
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
    private final SimplePages pages;
    private final SimpleMessageDetails details;
    private List<Row> rows=List.of();
    private Row selected;
    private String filter="ALL",application="ALL",protocol="ALL",query="";
    private boolean discoveries,explicit,raw;
    private TableView<Row> table;
    private SimpleMessageBody content;
    private Button copy,inspect,info,bytes,unknown;
    private ComboBox<String> apps,formats,filters;
    private TextField search;
    private Label explanation,count,empty;
    private VBox findings;
    private double divider=.54;
    private boolean changing;

    SimpleMessages(SimpleWorkspace workspace,GuidedPane guide){
        this.workspace=workspace;this.guide=guide;monitor=guide.monitor;
        pages=new SimplePages(workspace,this::display);
        details=new SimpleMessageDetails(workspace);
    }
    private String t(String key){return workspace.t(key);}
    String format(Row r){return details.format(r);}
    void reset(){
        pages.reset();
        filter=application=protocol="ALL";
        query="";
        discoveries=explicit=false;
        discard();
    }
    void privacyChanged(){
        if(!workspace.sensitive())discard();
        pages.privacyChanged();
    }
    private void discard(){
        rows=List.of();selected=null;raw=false;
        if(table!=null){table.getItems().clear();show(null);apply();}
    }
    void latest(Page page){pages.update(page);}
    private void display(List<Row> next){
        if(rows.equals(next))return;
        rows=next;
        if(!explicit){
            application=rows.stream().anyMatch(r->r.identity().group().equals("GAME") &&
                    r.identity().confidence().equals("HIGH"))?"GAME":"ALL";
        }
        apply();
    }

    private boolean visible(Row r,String lower){
        if(!application.equals("ALL") && !application.equals(r.identity().group()))return false;
        if(!protocol.equals("ALL") && !protocol.equals(r.format()))return false;
        boolean matches=switch(filter){
            case "ALL" -> true;
            case "SENT","RECEIVED","FORWARD","REVERSE" -> filter.equals(r.direction());
            case "UNKNOWN" -> filter.equals(r.category()) || filter.equals(r.format());
            default -> filter.equals(r.category());
        };
        return matches && (lower.isEmpty() || contains(details.application(r),lower) || contains(r.destination(),lower)
                || contains(format(r),lower) || contains(details.preview(r),lower)
                || r.category().equals("READABLE") && contains(r.content(),lower));
    }
    private static boolean contains(String s,String lower){
        return s.toLowerCase(Locale.ROOT).contains(lower);
    }

    private void apply(){
        if(table==null || changing)return;
        var lower=query.strip().toLowerCase(Locale.ROOT);
        var list=rows.stream().filter(r->visible(r,lower)).toList();
        var prior=selected;
        var selection=table.getSelectionModel();
        var saved=new HashSet<>(selection.getSelectedItems());
        changing=true;
        try{
            refreshFilters();
            table.getItems().setAll(list);
            selection.clearSelection();
            int index=prior==null?-1:list.indexOf(prior);
            if(index<0 && prior!=null && saved.size()<=1){
                // A late TCP read can complete a row. Do not select among ambiguous contributions.
                for(int i=0;i<list.size();i++){
                    var r=list.get(i);
                    if(r.seq()==prior.seq() && r.flow()==prior.flow() && r.direction().equals(prior.direction())){
                        if(index>=0){index=-1;break;}
                        index=i;
                    }
                }
            }
            if(saved.size()>1){
                for(int i=0;i<list.size();i++)if(i!=index && saved.contains(list.get(i)))selection.select(i);
            }
            if(index>=0)selection.select(index);
            if(!list.isEmpty() && selection.isEmpty())table.scrollTo(list.size()-1);
        }finally{changing=false;}
        show(selection.getSelectedItem());
        count.setText(list.size()==rows.size()?""+list.size():list.size()+" / "+rows.size());
        empty.setText(t(!rows.isEmpty()?"noMatches":guide.active()?"quiet":guide.hasSource()?"noMessages":"placeholder"));
        if(discoveries)discover();
    }

    private void refreshFilters(){
        var values=new ArrayList<String>();
        values.add("ALL");
        rows.stream().map(Row::format).distinct().sorted().forEach(values::add);
        if(!values.contains(protocol))values.add(protocol);
        if(!formats.getItems().equals(values)){
            formats.getItems().setAll(values);
            formats.setValue(protocol);
        }
        apps.setValue(application);
        filters.setValue(filter);
        if(!search.getText().equals(query))search.setText(query);
        long number=rows.stream().filter(r->r.identity().group().equals("UNKNOWN")).count();
        unknown.setVisible(number>0);
        unknown.setText(t("unverifiedCount").formatted(number));
    }

    private void revealUnknown(){
        explicit=true;
        application=application.equals("UNKNOWN")?"ALL":"UNKNOWN";
        filter=protocol="ALL";
        query="";
        apply();
    }
    private HBox filters(){
        filters=new ComboBox<>();
        filters.setId("simple-filter");filters.setAccessibleText(t("filter"));
        filters.setConverter(NetworkControls.display(key->t("filter."+key)));
        filters.getItems().setAll("ALL","SENT","RECEIVED","READABLE","BINARY","ENCRYPTED","UNKNOWN");
        if(!monitor.capture.isBlank())filters.getItems().addAll("FORWARD","REVERSE");
        filters.setOnAction(e->{if(!changing && filters.getValue()!=null){filter=filters.getValue();apply();}});
        filters.setTooltip(new Tooltip(t("directionHelp")));
        filters.setPrefWidth(155);filters.setMinWidth(107);
        apps=new ComboBox<>();
        apps.setId("simple-application");apps.setAccessibleText(t("application"));
        apps.setConverter(NetworkControls.display(key->t("app."+key)));
        apps.getItems().setAll("ALL","GAME","OTHER","SYSTEM","UNKNOWN");
        apps.setTooltip(new Tooltip(t("filterHelp")));
        apps.setPrefWidth(218);apps.setMinWidth(132);
        apps.setOnAction(e->{if(!changing && apps.getValue()!=null){
            explicit=true;application=apps.getValue();apply();
        }});
        formats=new ComboBox<>();
        formats.setId("simple-format");formats.setAccessibleText(t("format"));
        formats.setConverter(NetworkControls.display(code->code.equals("ALL")?t("allFormats"):details.format(code)));
        formats.setPrefWidth(162);formats.setMinWidth(114);
        formats.setOnAction(e->{if(!changing && formats.getValue()!=null){protocol=formats.getValue();apply();}});
        search=new TextField(query);
        search.setTextFormatter(new TextFormatter<String>(c->c.getControlNewText().length()<=256?c:null));
        search.setId("simple-search");search.setAccessibleText(t("search"));
        search.setPromptText(t("search"));search.setTooltip(new Tooltip(t("searchHelp")));
        search.setMinWidth(80);search.setPrefWidth(183);search.setMaxWidth(480);
        HBox.setHgrow(search,Priority.ALWAYS);
        search.textProperty().addListener((o,b,a)->{if(!changing){query=a;apply();}});
        var bar=row(6,apps,filters,formats,search,pages.controls(guide.active()));
        bar.getStyleClass().add("simple-filters");
        bar.setVisible(guide.hasSource());bar.setManaged(guide.hasSource());
        return bar;
    }

    private void show(Row item){
        if(changing)return;
        if(!Objects.equals(item,selected))raw=false;
        selected=item;
        boolean canReveal=item!=null && details.binary(item);
        boolean readable=item!=null && item.category().equals("READABLE") && !item.content().isBlank();
        String display=item==null?"":details.detail(item,raw);
        content.display(display,readable?item.format():"");
        bytes.setManaged(canReveal);bytes.setVisible(canReveal);
        bytes.setText(t(raw?"hideData":"showData"));
        explanation.setText(item==null?t("content"):details.title(item));
        explanation.setTooltip(new Tooltip(explanation.getText()));
        copy.setDisable(!readable && !(raw && canReveal));
        inspect.setDisable(item==null);
        info.setDisable(item==null);
    }
    private void copy(){
        if(selected==null || content.displayed().isBlank())return;
        var clip=new ClipboardContent();
        clip.putString(content.displayed());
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
        if(view instanceof VBox box && !monitor.capture.isEmpty()){
            var pipeline=new SimplePipeline(workspace,guide);
            box.getChildren().add(Math.min(1,box.getChildren().size()),pipeline.view(pages.displayed(),List.copyOf(table.getItems())));
        }
        var dialog=NetworkControls.dialog(guide.ui,guide.t("diagnostic"),"simple-diagnosis",view,630);
        if(!monitor.capture.isEmpty() && dialog.getDialogPane().getContent() instanceof ScrollPane scroll)
            scroll.setPrefViewportHeight(Math.max(280,Math.min(550,guide.ui.stage.getHeight()-210)));
        dialog.getDialogPane().getButtonTypes().add(new ButtonType(t("close"),ButtonBar.ButtonData.CANCEL_CLOSE));
        dialog.show();
    }

    VBox view(boolean busy){
        table=new TableView<>();
        table.setId("simple-messages");table.setAccessibleText(t("messages"));
        table.setMinHeight(78);table.setMinWidth(0);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        NetworkControls.column(table,guide.t("time"),85,r->r.time()==null?"—":CLOCK.format(Instant.ofEpochMilli(r.time())));
        NetworkControls.column(table,t("application"),189,details::application);
        NetworkControls.column(table,t("direction"),103,r->t("dir."+r.direction()));
        NetworkControls.column(table,t("server"),195,details::server);
        NetworkControls.column(table,t("format"),128,this::format);
        NetworkControls.column(table,guide.t("bytes"),73,Row::size);
        NetworkControls.column(table,t("preview"),225,details::preview);
        int[] widths={74,106,65,112,68,64,74};
        for(int i=0;i<widths.length;i++){
            var c=table.getColumns().get(i);
            c.setSortable(false);c.setMinWidth(widths[i]);
        }
        empty=caption("");
        empty.setAlignment(Pos.CENTER);
        table.setPlaceholder(empty);
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        table.getSelectionModel().selectedItemProperty().addListener((o,b,a)->show(a));
        unknown=link("simple-unknown","",this::revealUnknown);
        unknown.getStyleClass().add("simple-unverified");
        unknown.managedProperty().bind(unknown.visibleProperty());
        unknown.setTooltip(new Tooltip(t("unverified")+" "+t("showUnverified")));
        count=Controls.label("","simple-count");
        var raw=link("simple-raw",t("raw"),()->monitor.inspectSource(0,0));
        raw.setDisable(!guide.hasSource());
        var diagnostic=link("simple-diagnostic",t("diagnostic"),this::diagnostic);
        diagnostic.setDisable(!guide.hasSource() && monitor.error().isBlank());
        var export=secondary("simple-export",t("export"),()->workspace.export(rows,List.copyOf(table.getSelectionModel().getSelectedItems())));
        export.setDisable(busy || !guide.hasRun() && !guide.hasSource());
        var more=link("simple-findings","",()->{});
        more.setDisable(!guide.hasRun() && !guide.hasSource());
        var bar=row(7,section(t("messages")),count,unknown,space(),raw,diagnostic,more,export);
        for(Node action:List.of(raw,diagnostic,more,export)){
            action.visibleProperty().bind(action.disableProperty().not());
            action.managedProperty().bind(action.visibleProperty());
        }
        var grid=new VBox(5,table);grid.setMinHeight(75);grid.setMinWidth(0);
        VBox.setVgrow(table,Priority.ALWAYS);
        content=new SimpleMessageBody(workspace);
        info=link("simple-info",t("infoButton"),()->{if(selected!=null)details.open(guide.ui,selected);});
        bytes=link("simple-data","",()->{this.raw=!this.raw;show(selected);});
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
        var lower=new VBox(4,row(6,explanation,space(),bytes,content.toggle,info,sensitive,copy,inspect),content);
        for(Node action:List.of(info,sensitive,copy,inspect)){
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
        var body=new VBox(4,bar,filters(),core);body.setMinHeight(0);body.setMinWidth(0);
        VBox.setVgrow(core,Priority.ALWAYS);
        apply();
        return body;
    }
}
