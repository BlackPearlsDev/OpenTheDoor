package openthedoor.desktop;

import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import openthedoor.scan.Analysis.Fact;
import openthedoor.storage.*;
import openthedoor.storage.Inquiries.*;
import java.util.*;
import java.util.function.Function;
import java.util.stream.IntStream;

import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.ResearchControls.*;
import static openthedoor.desktop.ExplorerControls.date;

final class InvestigationPane {
    private final Workspace ui;
    private final Research research;
    private final Inquiries book;
    private final Sessions sessions;
    private final ListView<Inquiry> cases=new ListView<>();
    private final ListView<Link> links=new ListView<>();
    private Map<String,String> eventLabels=Map.of();
    private final ListView<Integer> facts=new ListView<>();
    private final TextField title=new TextField(), search=new TextField();
    private final TextArea notes=new TextArea();
    private final CheckBox pinned=new CheckBox();
    private final ComboBox<String> status;
    private final TabPane tabs=new TabPane();
    private final Label target=label("","section");
    private List<Fact> observations=List.of();
    private long run, selected;
    private int page,revisionPage,request;
    private final Label pageCount=label("","muted");
    private final Button next=button("→",()->{ page++; filter(); }), prev=button("←",()->{ page--; filter(); });
    private final ListView<Revision> changes=new ListView<>();
    private final Button later=button("←",()->{revisionPage--;timeline();}),earlier=button("→",()->{revisionPage++;timeline();});

    InvestigationPane(Workspace ui) {
        this.ui=ui;
        book=new Inquiries(ui.store(),ui.project());
        research=new Research(ui.store(),ui.project());
        sessions=new Sessions(ui.project());
        status=choices(ui,"inquiryStatus","inqState",Inquiries.STATES,k->t("status."+k));
        status.getItems().remove("");
        status.setValue("UNKNOWN");
        pinned.setText(t("inqPinned"));
    }
    private String t(String key) { return ui.t(key); }
    private static <T> ListCell<T> cell(Function<T,String> text) {
        return new ListCell<>() {
            @Override protected void updateItem(T value,boolean empty) {
                super.updateItem(value,empty);
                String s=empty||value==null ? null : text.apply(value);
                setText(s==null?null:s.replaceAll("[\\p{Cntrl}\\p{Cf}]"," "));
                setTooltip(s==null?null:new Tooltip(s));
            }
        };
    }
    private Tab tab(String id,String key,Node view) {
        Tab tab=new Tab(t(key),view);
        tab.setId(id);
        tab.setClosable(false);
        return tab;
    }
    Node view() {
        tabs.setId("inquiryTabs");
        tabs.getTabs().setAll(tab("inquiryEditor","inqCases",editor()),tab("inquirySources","inqSources",sources()),
                tab("inquiryTimeline","inqHistory",historyView()));
        tabs.getTabs().get(1).setDisable(true);
        tabs.getSelectionModel().selectedIndexProperty().addListener((o,old,i)->{
            if (i.intValue()==2) { revisionPage=0; timeline(); }
        });
        refresh(0);
        return tabs;
    }

    private Node editor() {
        cases.setId("inquiryList");
        cases.setPlaceholder(note(t("inqEmpty")));
        cases.setCellFactory(v->cell(q->(q.pinned()?"★  ":"")+q.title()+"  ·  "+state(q.status())));
        cases.getSelectionModel().selectedItemProperty().addListener((o,a,b)->select(b));
        VBox.setVgrow(cases,Priority.ALWAYS);
        var add=button(t("inqNew"),()->{
            cases.getSelectionModel().clearSelection();
            select(null);
            title.requestFocus();
        });
        var left=new VBox(9,add,cases);
        left.setPrefWidth(245);
        left.setMinWidth(150);
        title.setId("inquiryTitle");
        title.setPromptText(t("inqTitle"));
        title.setAccessibleText(t("inqTitle"));
        notes.setId("inquiryNote");
        notes.setPromptText(t("inqNotes"));
        notes.setWrapText(true);
        notes.setPrefRowCount(3);
        notes.setMinHeight(48);
        pinned.setId("inquiryPinned");
        var save=button(t("inqSave"),this::save,"primary");
        save.setId("inquirySave");
        save.disableProperty().bind(title.textProperty().isEmpty().or(title.lengthProperty().greaterThan(120))
                .or(notes.lengthProperty().greaterThan(10000)));
        links.setId("inquiryLinks");
        links.setMinHeight(54);
        links.setCellFactory(v->cell(l->l.run()==0 ? t("sessions")+" · "+eventLabels.getOrDefault(l.session(),"")+l.value()+" · "+l.session() :
                "#"+l.run()+" · "+displayPath(ui,l.path())+(l.offset()>=0?" @"+l.offset():"")+" · "+l.value()));
        links.setPlaceholder(note(t("inqNoLinks")));
        VBox.setVgrow(links,Priority.ALWAYS);
        var addLink=button(t("inqAdd"),()->tabs.getSelectionModel().select(1));
        addLink.disableProperty().bind(cases.getSelectionModel().selectedItemProperty().isNull());
        var remove=button(t("inqRemove"),()->{
            var link=links.getSelectionModel().getSelectedItem();
            long id=selected;
            ui.async(()->{book.detach(id,link);return id;},this::loadLinks);
        });
        remove.disableProperty().bind(links.getSelectionModel().selectedItemProperty().isNull());
        var open=button(t("inqOpen"),()->{
            var link=links.getSelectionModel().getSelectedItem();
            if (link.run()==0) ui.network.inspect(link.session(),0);
            else ui.inspect(link.run(),link.value());
        });
        open.disableProperty().bind(links.getSelectionModel().selectedItemProperty().isNull());
        var right=panel(9,label(t("inqQuestion"),"section"),title,notes,row(9,status,pinned,space(),save),
                new Separator(),row(7,label(t("inqProofs"),"section"),space(),addLink,open,remove),links);
        right.setMinWidth(395);
        HBox.setHgrow(right,Priority.ALWAYS);
        var body=new HBox(12,left,right);
        body.setPadding(new Insets(12,0,0,0));
        return body;
    }

    private void refresh(long id) {
        ui.async(book::list,list->{
            cases.getItems().setAll(list);
            var active=list.stream().filter(q->q.id()==id).findFirst().orElse(list.isEmpty()?null:list.getFirst());
            if (active==null) select(null);
            else cases.getSelectionModel().select(active);
        });
    }
    private void select(Inquiry q) {
        selected=q==null?0:q.id();
        title.setText(q==null?"":q.title());
        notes.setText(q==null?"":q.note());
        pinned.setSelected(q!=null&&q.pinned());
        status.setValue(q==null?"UNKNOWN":q.status());
        target.setText(q==null?t("inqFirst"):q.title());
        links.getItems().clear();
        if (selected!=0) loadLinks(selected);
        tabs.getTabs().get(1).setDisable(selected==0);
    }
    private void loadLinks(long id) {
        record Combined(List<Link> rows,Map<String,String> events) {}
        var network=ui.network.service();
        ui.async(()->{
            var labels=new LinkedHashMap<String,String>();
            for(var event:network.links(id)) labels.merge(event.session(),"#"+event.seq()+" ",String::concat);
            return new Combined(book.links(id),labels);
        },result->{
            if (selected!=id) return;
            eventLabels=result.events();
            links.getItems().setAll(result.rows());
            links.refresh();
        });
    }
    private void save() {
        String name=title.getText(),note=notes.getText(),verdict=status.getValue();
        boolean pin=pinned.isSelected();
        long id=selected;
        tabs.setDisable(true);
        ui.async(()->book.save(id,name,note,verdict,pin),key->{
            tabs.setDisable(false);
            refresh(key);
            ui.log(t("inqSaved"));
        },()->tabs.setDisable(false));
    }

    private Node sources() {
        var scans=history(ui,"inquiryRuns","inqScan");
        facts.setId("inquiryFacts");
        facts.setPlaceholder(note(t("inqNothing")));
        facts.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        facts.setCellFactory(v->cell(i->{
            if (i>=observations.size()) return "";
            Fact f=observations.get(i);
            return t("kind."+f.kind())+"   ·   "+f.key()+"   ·   "+f.value()+"    —    "+displayPath(ui,f.path())
                    +(f.offset()<0?"":" @"+f.offset());
        }));
        facts.setMinHeight(56);
        VBox.setVgrow(facts,Priority.ALWAYS);
        var attach=button(t("inqLink"),this::attach,"primary");
        attach.setId("inquiryLink");
        attach.disableProperty().bind(facts.getSelectionModel().selectedItemProperty().isNull());
        search.setPromptText(t("inqFilter"));
        HBox.setHgrow(search,Priority.ALWAYS);
        search.textProperty().addListener((o,a,b)->{page=0;filter();});
        scans.valueProperty().addListener((o,a,b)->{
            if (b==null) return;
            long id=b.id();
            facts.getItems().clear();
            run=id;
            observations=List.of();
            page=0;
            filter();
            ui.async(()->research.evidence(id),data->{if (run==id) { observations=data; filter(); }});
        });
        ui.async(research::runs,list->{
            scans.getItems().setAll(list);
            scans.getSelectionModel().selectFirst();
        });
        var sessionSearch=new TextField();
        sessionSearch.setPromptText(t("inqSessionSearch"));
        var recordings=new ComboBox<Sessions.Summary>();
        recordings.setPromptText(t("inqSession"));
        recordings.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(recordings,Priority.ALWAYS);
        Function<Sessions.Summary,String> sessionLabel=s->date(s.started())+" · "+s.name()+" · "+s.mode();
        recordings.setCellFactory(v->cell(sessionLabel));
        recordings.setButtonCell(cell(sessionLabel));
        var linkSession=button(t("inqSessionLink"),()->{
            long id=selected;
            String session=recordings.getValue().id();
            ui.async(()->{book.session(id,session);return id;},this::linked);
        });
        linkSession.disableProperty().bind(recordings.valueProperty().isNull());
        Runnable find=()->{
            String term=sessionSearch.getText();
            ui.async(()->sessions.list(term,"","started",true,0,100),p->{
                if (term.equals(sessionSearch.getText())) recordings.getItems().setAll(p.rows());
            });
        };
        sessionSearch.setOnAction(e->find.run());
        find.run();
        return panel(9,target,note(t("inqHow")),row(9,scans,search),facts,row(7,prev,pageCount,next,space(),attach),
                new Separator(),note(t("inqCaution")),row(7,sessionSearch,button(t("inqFind"),find),recordings,linkSession));
    }

    private void filter() {
        int token=++request;
        var source=observations;
        String term=search.getText().strip().toLowerCase(Locale.ROOT);
        int start=page*100;
        ui.async(()->IntStream.range(0,source.size()).filter(i->{
            var f=source.get(i);
            return matches(term,f.path(),f.kind(),f.key(),f.value());
        }).boxed().toList(),values->{
            if (token!=request) return;
            int end=Math.min(start+100,values.size());
            facts.getItems().setAll(values.subList(Math.min(start,end),end));
            pageCount.setText((end==0?0:start+1)+" – "+end+" / "+values.size());
            prev.setDisable(start<=0);
            next.setDisable(end==values.size());
        });
    }
    private void attach() {
        long id=selected,scan=run;
        var indexes=List.copyOf(facts.getSelectionModel().getSelectedItems());
        ui.async(()->{book.attach(id,scan,indexes);return id;},this::linked);
    }
    private void linked(long id) {
        if (id!=selected) return;
        loadLinks(id);
        tabs.getSelectionModel().select(0);
    }
    private String state(String value) { return Inquiries.STATES.contains(value)?t("status."+value):value; }
    private String summary(Revision r) {
        String change= r.previous().isBlank() ? "" : state(r.previous())+" → ";
        return date(r.at())+"   ·   "+t("revision."+r.kind())+" #"+r.ref()+"   ·   "+r.subject()+"   "+change+state(r.current());
    }
    private Node historyView() {
        var detail=detail(ui,"inqHistory");
        detail.setPrefRowCount(4);
        changes.setCellFactory(v->cell(this::summary));
        changes.setPlaceholder(note(t("inqNoHistory")));
        changes.getSelectionModel().selectedItemProperty().addListener((o,a,b)->
                detail.setText(b==null?"":summary(b)+"\n"+b.detail()));
        VBox.setVgrow(changes,Priority.ALWAYS);
        return panel(9,row(8,label(t("inqHistory"),"section"),space(),later,earlier),changes,detail);
    }
    private void timeline() {
        int page=revisionPage;
        later.setDisable(true);
        earlier.setDisable(true);
        ui.async(()->book.history(page*100),list->{
            if (page!=revisionPage) return;
            changes.getItems().setAll(list);
            later.setDisable(page<=0);
            earlier.setDisable(list.size()<100);
        });
    }
}
