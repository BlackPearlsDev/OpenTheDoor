package openthedoor.desktop;

import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
import openthedoor.storage.Project;
import openthedoor.storage.ProjectStore;
import openthedoor.storage.ProjectStore.Endpoint;
import openthedoor.storage.ProjectStore.Source;

import java.util.ArrayList;
import java.util.List;

import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.ExplorerControls.*;

/** A project's deduplicated endpoint list and per-analysis provenance. */
final class EndpointPane {
    private static final List<String> CATEGORIES = List.of("UNKNOWN", "LOCAL", "API", "CONFIG", "CDN",
            "THIRD_PARTY", "REFERENCE", "DYNAMIC", "LOGIN", "BACKEND", "SIMULATION", "UPDATE",
            "TELEMETRY", "ANALYTICS", "ADS", "CONTENT", "UNITY", "ANDROID_SDK", "CRASH", "SYSTEM");
    private final Workspace ui;

    EndpointPane(Workspace ui) { this.ui = ui; }

    private String t(String key) { return ui.t(key); }

    Node view() {
        var project = ui.project();
        return project == null ? note(t("explorerNeedsProject")) : new Browser(project, ui.store()).view();
    }

    private final class Browser {
        private final Project project;
        private final ProjectStore store;
        private final StackPane body = new StackPane();
        private final ExplorerControls<Endpoint> grid = new ExplorerControls<>(ui, "endpointsTable", "endpointEmpty");
        private String sort = "discovered", search = "", category = "";
        private boolean ascending;

        Browser(Project project, ProjectStore store) {
            this.project = project;
            this.store = store;
        }

        Node view() {
            var field = grid.search(search, "endpointSearch", text -> search = text);
            var filter = new ComboBox<String>();
            filter.setId("endpointFilter");
            filter.setAccessibleText(t("endpointClass"));
            filter.getItems().add(t("endpointAll"));
            filter.getSelectionModel().selectFirst();
            var codes = new ArrayList<>(CATEGORIES);
            CATEGORIES.forEach(code -> filter.getItems().add(categoryLabel(code)));
            ui.async(() -> store.categories(project), extra -> {
                for (String code : extra) if (!codes.contains(code)) {
                    codes.add(code);
                    filter.getItems().add(code);
                }
            });
            filter.setOnAction(e -> {
                int index = filter.getSelectionModel().getSelectedIndex();
                category = index > 0 ? codes.get(index - 1) : "";
                grid.reset();
            });
            var levels = List.of("", "LOW", "MEDIUM", "HIGH");
            var level = new ComboBox<String>();
            level.setId("confidenceFilter");
            level.setAccessibleText(t("endpointConfidence"));
            level.getItems().add(t("confidenceAll"));
            levels.stream().skip(1).map(EndpointPane.this::confidence).forEach(level.getItems()::add);
            level.getSelectionModel().selectFirst();
            level.setOnAction(e -> grid.reset());
            var refresh = button(t("explorerRefresh"), grid::refresh);
            var filters = row(8, field, filter, level, refresh);
            grid.column("value", t("value"), 320, Endpoint::value);
            grid.column("transport", t("transport"), 99, EndpointPane.this::transport);
            grid.column("port", "Port", 66, Endpoint::port);
            grid.column("category", t("endpointClass"), 137, e -> categoryLabel(e.category()));
            grid.column("confidence", t("endpointConfidence"), 107, e -> confidence(e.confidence()));
            grid.column("occurrences", t("endpointSources"), 100, Endpoint::occurrences);
            grid.sortBy(sort, ascending, (key, asc) -> { sort = key; ascending = asc; });
            var open = button(t("endpointOpen"), () -> open(grid.selected()), "primary");
            open.setId("endpointOpen");
            var copy = button(t("copy"), () -> copy(grid.selected().value()));
            open.disableProperty().bind(grid.table.getSelectionModel().selectedItemProperty().isNull());
            copy.disableProperty().bind(open.disableProperty());
            grid.openWith(this::open);
            var matches = ui.discovery.matchesButton(() -> grid.selected().id());
            matches.disableProperty().bind(open.disableProperty());
            var actions = row(10, label(project.name(), "muted"), space(), matches, copy, open);
            var list = new VBox(9, filters, grid.table, grid.pager, actions);
            grid.load(() -> {
                int offset = grid.offset();
                String q = search.strip(), cat = category, key = sort;
                boolean asc = ascending;
                String confidence = levels.get(Math.max(0, level.getSelectionModel().getSelectedIndex()));
                grid.request(() -> new Rows<>(store.endpoints(project, q, cat, confidence, key, asc, offset, SIZE),
                        store.endpointCount(project, q, cat, confidence)));
            });
            body.getChildren().setAll(list);
            return body;
        }

        private void back() {
            body.getChildren().removeLast();
            body.getChildren().getFirst().setManaged(true);
            body.getChildren().getFirst().setVisible(true);
            grid.refresh();
        }

        private void open(Endpoint endpoint) {
            var back = button(t("explorerBack"), this::back);
            back.setId("endpointBack");
            var value = new TextField(endpoint.value());
            value.setEditable(false);
            value.setAccessibleText(t("value"));
            HBox.setHgrow(value, Priority.ALWAYS);
            var prepare = button(t("netPrepare"), () -> ui.network.prepare(endpoint), "compact");
            prepare.setId("netPrepare");
            prepare.setTooltip(new Tooltip(t("netLocalOnly")));
            var top = row(10, back, value, button(t("copy"), () -> copy(endpoint.value())), prepare);
            var evidence = label(endpoint.domain() + "   ·   " + t("endpointInferred") + " " + transport(endpoint)
                    + "   ·   Port " + (endpoint.port() == null ? "—" : endpoint.port()) + "   ·   "
                    + date(endpoint.discovered()), "muted");
            evidence.setTooltip(new Tooltip(evidence.getText()));
            var explanation = note(t("endpointConfidence") + " " + confidence(endpoint.confidence())
                    + "   /   " + reason(endpoint.reason()));
            explanation.setTooltip(new Tooltip(explanation.getText()));
            var codes = new ArrayList<>(CATEGORIES);
            if (!codes.contains(endpoint.category())) codes.add(endpoint.category());
            var category = new ComboBox<String>();
            category.setId("endpointCategory");
            category.setMinWidth(Region.USE_PREF_SIZE);
            category.setAccessibleText(t("endpointClass"));
            codes.forEach(code -> category.getItems().add(categoryLabel(code)));
            category.getSelectionModel().select(codes.indexOf(endpoint.category()));
            var annotation = new TextArea(endpoint.annotation());
            annotation.setId("endpointAnnotation");
            annotation.setPromptText(t("endpointNote"));
            annotation.setAccessibleText(t("endpointNote"));
            annotation.setPrefRowCount(2);
            annotation.setPrefColumnCount(18);
            annotation.setMinHeight(48);
            annotation.setWrapText(true);
            HBox.setHgrow(annotation, Priority.ALWAYS);
            var save = button(t("explorerSave"), () -> {
                String code = codes.get(category.getSelectionModel().getSelectedIndex());
                String text = annotation.getText();
                if (text.length() > 10_000) {
                    ui.log(t("endpointNoteLimit"));
                    return;
                }
                body.setDisable(true);
                ui.async(() -> {
                    store.annotate(project, endpoint.id(), code, text);
                    return true;
                }, ignored -> {
                    body.setDisable(false);
                    ui.log(t("endpointSaved"));
                    back();
                }, () -> body.setDisable(false));
            }, "primary");
            save.setId("endpointSave");
            var edit = row(10, category, annotation, save);
            annotation.setPromptText(t("humanNote"));
            category.setTooltip(new Tooltip(t("humanRole")));
            var detail = new ExplorerControls<Source>(ui, "endpointSources", "endpointEmpty");
            detail.column(null, t("endpointRun"), 88, Source::runId);
            detail.column(null, t("sessionDate"), 174, s -> date(s.discovered()));
            detail.column(null, t("endpointClient"), 157, s -> s.client().isBlank() ? t("sampleName") : s.client());
            detail.column(null, t("endpointFile"), 267, Source::source);
            detail.column(null, t("endpointContext"), 108, s -> "DOMAIN".equals(s.context()) ? t("domain") : s.context());
            detail.openWith(s -> ui.inspect(s.runId(), endpoint.value()));
            var inspect = button(t("inspect"), () -> ui.inspect(detail.selected().runId(), endpoint.value()), "compact");
            inspect.setId("endpointInspect");
            inspect.disableProperty().bind(detail.table.getSelectionModel().selectedItemProperty().isNull());
            var attach = button(t("netPropose"), () -> associate(endpoint, detail.selected()), "compact");
            attach.setId("netPropose");
            attach.disableProperty().bind(inspect.disableProperty());
            detail.pager.getChildren().addAll(inspect,attach);
            detail.load(() -> {
                int offset = detail.offset();
                detail.request(() -> new Rows<>(store.sources(project, endpoint.id(), offset, SIZE), endpoint.occurrences()));
            });
            var box = new VBox(9, top, new VBox(3, evidence, explanation),
                    new VBox(4, label(t("humanRole"), "muted"), edit), detail.table, detail.pager);
            body.getChildren().getFirst().setVisible(false);
            body.getChildren().getFirst().setManaged(false);
            body.getChildren().add(box);
        }
    }

    // A proposed association never changes the confidence or status of a finding.
    private void associate(Endpoint endpoint, Source source) {
        var research=new openthedoor.storage.Research(ui.store(),ui.project());
        var book=new openthedoor.storage.Inquiries(ui.store(),ui.project());
        var sessions=new openthedoor.storage.Sessions(ui.project());
        record Context(int position,List<openthedoor.storage.Sessions.Summary> runs) {}
        ui.async(()->{
            var facts=research.evidence(source.runId());
            int at=-1;
            for(int i=0;i<facts.size();i++){
                var fact=facts.get(i);
                if(fact.kind().equals("ENDPOINT") && fact.value().equals(endpoint.value())){
                    at=i;
                    if(source.source().equals(fact.path()))break;
                }
            }
            return new Context(at,sessions.list("","","started",true,0,100).rows());
        },ctx->{
            if(ctx.position()<0){ui.log(t("netNeedProof"));return;}
            var links=new ComboBox<openthedoor.storage.Sessions.Summary>();
            links.setId("netEvidenceSession");
            links.setConverter(NetworkControls.display(s->date(s.started())+"    ·    "+s.mode()+"    ·    "+s.name()));
            links.getItems().setAll(ctx.runs());
            links.setMaxWidth(Double.MAX_VALUE);
            links.getSelectionModel().selectFirst();
            String suggested=t("kind.ENDPOINT")+"   #"+source.runId()+" · "+(ctx.position()+1);
            var title=NetworkControls.field("netEvidenceTitle",suggested,t("inqQuestion"));
            var body=new VBox(10,note(t("netProposeHint")),NetworkControls.labeled(t("inqQuestion"),title),
                    NetworkControls.labeled(t("netRecentSessions"),links),note(ctx.runs().isEmpty()?t("sessionEmpty"):t("netProofNext")));
            var dialog=NetworkControls.dialog(ui,t("netPropose"),"netEvidenceDialog",body,505);
            var save=new ButtonType(t("explorerSave"),ButtonBar.ButtonData.OK_DONE);
            var pane=dialog.getDialogPane();
            pane.getButtonTypes().setAll(save,new ButtonType(t("cancel"),ButtonBar.ButtonData.CANCEL_CLOSE));
            pane.lookupButton(save).setId("netEvidenceSave");
            pane.lookupButton(save).disableProperty().bind(links.valueProperty().isNull().or(title.textProperty().isEmpty()));
            if(dialog.showAndWait().orElse(null)!=save)return;
            String name=title.getText().strip(),session=links.getValue().id();
            ui.async(()->{
                long inquiry=book.pin(source.runId(),ctx.position(),name);
                book.session(inquiry,session);
                return inquiry;
            },id->ui.navigate("investigation"));
        },()->ui.log(t("netNeedProof")));
    }

    private void copy(String value) {
        var content = new ClipboardContent();
        content.putString(value);
        if (Clipboard.getSystemClipboard().setContent(content)) ui.log(t("copied"));
    }

    private String categoryLabel(String code) {
        return CATEGORIES.contains(code) ? t("endpointClass." + code) : code;
    }

    private String confidence(String code) {
        return switch (code) {
            case "LOW", "MEDIUM", "HIGH" -> t("endpointConfidence." + code);
            default -> code;
        };
    }

    private String transport(Endpoint e) {
        return "UNKNOWN".equals(e.transport()) ? "—" : e.transport();
    }

    String reason(String text) {
        return switch (text) {
            case "reference or documentation" -> t("endpointReason.reference");
            case "possible third-party service or telemetry" -> t("endpointReason.thirdParty");
            case "possible CDN or resource host" -> t("endpointReason.cdn");
            case "local or private address" -> t("endpointReason.local");
            case "possible API or service route" -> t("endpointReason.api");
            case "configuration or resource file" -> t("endpointReason.config");
            case "dynamic HTTP route" -> t("endpointReason.dynamic");
            case "URL literal" -> t("endpointReason.url");
            case "domain literal" -> t("endpointReason.domain");
            default -> java.util.Arrays.stream(text.split(" ")).map(code -> switch (code) {
                case "HOST", "ROUTE", "CONFIG_FILE", "FIELD", "LOCAL", "SIGNATURE", "OVERRIDE",
                        "MULTIPLE_SOURCES", "LIBRARY", "LITERAL", "PORT", "HYPOTHESIS", "SHORT_LITERAL", "STRUCTURE", "WEAK_CONTEXT" -> t("reason." + code);
                default -> code;
            }).collect(java.util.stream.Collectors.joining(" · "));
        };
    }
}
