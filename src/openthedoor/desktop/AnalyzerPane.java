package openthedoor.desktop;

import javafx.collections.FXCollections;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import openthedoor.scan.Analysis;
import openthedoor.scan.Analysis.Fact;
import openthedoor.scan.Analysis.Options;
import openthedoor.scan.Coverage;
import openthedoor.scan.ExternalAnalyzers;
import openthedoor.storage.Research;
import openthedoor.storage.Research.Run;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.ResearchControls.*;

final class AnalyzerPane {
    private static final List<String> SECTIONS = List.of("summary", "artifacts", "technologies", "strings", "evidence");
    private final Workspace ui;
    private Task<Run> task;
    private boolean guided;

    void guided(Path file) {
        if (!acceptsInput() || stopping) return;
        guided=true;
        launch(file,false);
    }

    void restore(Run result) { if (!busy()) show(result,null); }
    Label progress() {
        var count=GuideUi.caption("");
        if(task!=null) count.textProperty().bind(task.messageProperty());
        return count;
    }
    boolean stopping() { return stopping; }
    private volatile Thread worker;
    private boolean loading, stopping, closed;
    private record Restart(Path input) {}
    private Restart pending;
    private Options options = Options.DEFAULT;
    private Run run;
    private ExternalAnalyzers.Tool approved;
    private String evidenceKind = "", focusedFile = "";
    private String error;
    private String section = "summary", filter = "", evidenceText = "", evidencePath = "";

    AnalyzerPane(Workspace ui) { this.ui = ui; }

    private String t(String key) { return ui.t(key); }
    private Research research() { return new Research(ui.store(), ui.project()); }
    Run result() { return run; }
    boolean hasResults() { return task == null && run != null; }
    boolean busy() { return task != null || loading; }

    void reset() {
        options = Options.DEFAULT;
        approved = null;
        show(null, null);
    }

    private void show(Run result, String evidence) {
        run = result;
        error = null;
        filter = "";
        evidencePath = "";
        evidenceKind = "";
        focusedFile = "";
        evidenceText = evidence == null ? "" : evidence;
        section = evidence == null ? "summary" : "evidence";
    }

    private Button external() {
        var tools = button(t("externalButton") + (approved == null ? "" : " •"),
                () -> new ExternalPane(ui).edit(approved, value -> {
                    approved = value;
                    ui.render();
                }), "compact");
        tools.setId("external");
        if (approved != null) tools.setTooltip(new Tooltip(t("oneScan")));
        return tools;
    }

    private Button expert() {
        var settings = button(t("expert") + (options.equals(Options.DEFAULT) ? "" : " •"),
                () -> new AnalysisSettings(ui).edit(options, value -> {
                    options = value;
                    ui.log(t("settingsApplied"));
                    ui.render();
                }), "compact");
        settings.setId("expert");
        return settings;
    }

    Node welcome() {
        var zone = panel(10);
        zone.getStyleClass().add("drop-zone");
        zone.setAlignment(Pos.CENTER);
        zone.setMinHeight(194);
        if (task != null) {
            var bar = new ProgressBar();
            bar.setPrefWidth(300);
            var count = label("", "mono", "muted");
            count.textProperty().bind(task.messageProperty());
            var cancel = button(t(stopping ? "stoppingScan" : "cancel"), this::stop);
            cancel.setId("cancelScan");
            cancel.setDisable(stopping);
            zone.getChildren().addAll(label(t("scanning"), "section"), bar, count, cancel);
            if (stopping && pending == null) acceptDrop(zone);
        } else {
            var mark = icon("upload");
            mark.getStyleClass().add("upload");
            var browse = button(t("browse"), this::browse, "primary");
            browse.setId("browse");
            var second = run == null ? button(t("sample"), () -> start(null))
                    : button(t("results"), () -> ui.navigate("analysis"));
            second.setId(run == null ? "sample" : "results");
            var actions = new FlowPane(8, 6, browse, second, expert(), external());
            actions.setAlignment(Pos.CENTER);
            actions.setPadding(new Insets(8, 0, 0, 0));
            var formats = note(t("formatsHint"));
            formats.setAlignment(Pos.CENTER);
            zone.getChildren().addAll(mark, label(t("drop"), "section"), formats, actions);
            if (error != null) zone.getChildren().add(label(t(error), "warning"));
            if (run != null) zone.getChildren().add(label(counts(run.data()), "muted"));
            acceptDrop(zone);
        }
        return zone;
    }

    private boolean acceptsInput() {
        return !closed && (!busy() || (stopping && pending == null));
    }

    private void acceptDrop(Node area) {
        area.setOnDragOver(e -> {
            if (acceptsInput() && e.getDragboard().getFiles().size() == 1) e.acceptTransferModes(TransferMode.COPY);
            e.consume();
        });
        area.setOnDragDropped(e -> {
            var files = e.getDragboard().getFiles();
            boolean accepted = acceptsInput() && files.size() == 1;
            e.setDropCompleted(accepted);
            if (accepted) start(files.getFirst().toPath());
            e.consume();
        });
    }

    private void browse() {
        var open = new FileChooser();
        open.setTitle(t("browse"));
        open.getExtensionFilters().addAll(new FileChooser.ExtensionFilter(t("allFiles"), "*.*"),
                new FileChooser.ExtensionFilter("EXE / APK", "*.exe","*.apk","*.xapk","*.apks","*.apkm"),
                new FileChooser.ExtensionFilter(t("archive"), "*.zip", "*.apk", "*.xapk", "*.apks", "*.apkm",
                        "*.aab", "*.jar", "*.obb", "*.air"));
        File file = open.showOpenDialog(ui.stage);
        if (file != null) start(file.toPath());
    }

    void start(Path file) {
        if (closed) return;
        if (!acceptsInput()) {
            ui.log(t("finishWork"));
            return;
        }
        if (stopping) {
            // Exactly one explicit replacement. Do not interrupt cleanup or reuse the old approval.
            pending = new Restart(file);
            return;
        }
        launch(file, true);
    }

    private void launch(Path file, boolean navigate) {
        error = null;
        stopping = false;
        var source = research();
        var settings = guided ? Options.DEFAULT : options;
        var tool = guided ? null : approved;
        approved = null;
        var next = new Task<Run>() {
            @Override protected Run call() throws Exception {
                return source.analyze(file, settings, bytes -> updateMessage(ProjectsPane.size(bytes)), tool);
            }
        };
        task = next;
        next.setOnSucceeded(e -> {
            show(next.getValue(), null);
            ui.log(t("analysisSaved"));
            ui.log(counts(run.data()));
            if (run.data().limited()) ui.log(t("limited"));
            finished();
        });
        next.setOnFailed(e -> {
            var failure = next.getException();
            if (stopping && (failure instanceof java.io.InterruptedIOException
                    || failure instanceof java.nio.channels.ClosedByInterruptException
                    || failure instanceof java.util.concurrent.CancellationException)) ui.log(t("cancelled"));
            else {
                String detail = String.valueOf(failure.getMessage()).toLowerCase(Locale.ROOT);
                error = detail.contains("limit") ? "limitError" : "archiveError";
                ui.log(t(error) + " (" + failure.getClass().getSimpleName() + ")");
            }
            finished();
        });
        ui.log(t("scanning"));
        if (navigate) ui.navigate("analysis");
        else ui.refreshAnalysis();
        worker = Thread.ofPlatform().daemon().name("openthedoor-scan").start(next);
    }

    private void finished() {
        boolean automatic=guided;
        var completed=task.getValue();
        guided=false;
        worker = null;
        task = null;
        stopping = false;
        var restart = pending;
        pending = null;
        if (closed) return;
        if (automatic) ui.guide.finished(completed,error);
        if (restart == null) ui.refreshAnalysis();
        else launch(restart.input(), false);
    }

    void stop() {
        if (worker == null) return;
        // Keep the project locked until the scanner has closed its streams and left any transaction.
        stopping = true;
        worker.interrupt();
        ui.render();
    }

    void close() {
        closed = true;
        pending = null;
        if (worker != null) worker.interrupt();
    }

    void closeAndAwait(){
        var running=worker;
        if(running==null)return;
        boolean interrupted=false;
        while(running.isAlive())try{running.join();}catch(InterruptedException ex){interrupted=true;}
        if(interrupted)Thread.currentThread().interrupt();
    }

    void open(long id, String evidence) {
        if (busy()) {
            ui.log(t("finishWork"));
            return;
        }
        if (run != null && id == run.id()) {
            show(run, evidence);
            ui.navigate("analysis");
            return;
        }
        var source = research();
        loading = true;
        ui.navigate("analysis");
        ui.async(() -> source.load(id), result -> {
            loading = false;
            show(result, evidence);
            ui.refreshAnalysis();
        }, () -> {
            loading = false;
            error = "explorerReadError";
            ui.refreshAnalysis();
        });
    }

    private ComboBox<Research.Summary> historyBox() {
        var history = history(ui, "analysisHistory", "previousScans");
        history.setDisable(true);
        var source = research();
        long selected = run == null ? -1 : run.id();
        ui.async(source::runs, runs -> {
            history.getItems().setAll(runs);
            runs.stream().filter(r -> r.id() == selected).findFirst().ifPresent(history::setValue);
            if (runs.isEmpty()) history.setPromptText(t("noneYet"));
            history.setDisable(runs.isEmpty());
            history.setOnAction(e -> {
                if (history.getValue() != null && history.getValue().id() != selected) open(history.getValue().id(), null);
            });
        });
        return history;
    }

    Node view() {
        if (loading) return note(t("workingLocal"));
        if (task != null) return welcome();
        if (run == null) return new VBox(16, welcome(), row(12, label(t("previousScans"), "muted"), historyBox()));
        var snapshot = run;
        var save = button(t("export"), () -> export(snapshot, null), "primary");
        save.setId("export");
        var heading = row(8, historyBox(), external(), expert(), button(t("another"), this::browse, "compact"), save);
        var tabs = new TabPane();
        tabs.getStyleClass().add("research");
        tabs.setId("analysisTabs");
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        for (String id : SECTIONS) {
            var tab = new Tab(t(id));
            tab.setId(id);
            tabs.getTabs().add(tab);
        }
        tabs.getSelectionModel().select(SECTIONS.indexOf(section));
        tabs.getSelectionModel().selectedItemProperty().addListener((o, old, target) -> {
            if (target != null) {
                section = target.getId();
                if (target.getContent() == null) target.setContent(content(snapshot));
            }
        });
        tabs.getSelectionModel().getSelectedItem().setContent(content(snapshot));
        VBox.setVgrow(tabs, Priority.ALWAYS);
        var recommendation = ObservePanel.recommendation(ui,snapshot);
        var box = new VBox(8, heading, recommendation);
        if (error != null) box.getChildren().add(label(t(error), "warning"));
        if (run.data().limited()) box.getChildren().add(label(t("limited"), "warning"));
        box.getChildren().add(tabs);
        acceptDrop(box);
        Runnable adapt = () -> {
            var selected = tabs.getSelectionModel().getSelectedItem();
            // The workspace supplies the single outer scroller for short windows.
            if (selected != null && "summary".equals(selected.getId())) {
                var content = (Region) selected.getContent();
                box.setMinHeight(Math.max(510, content.prefHeight(Math.max(535, tabs.getWidth())) + 142)
                        + Math.max(90, recommendation.prefHeight(Math.max(535, tabs.getWidth())))
                        + (snapshot.data().limited() ? 28 : 0) + (error != null ? 28 : 0));
            } else box.setMinHeight(495 + recommendation.prefHeight(Math.max(535, tabs.getWidth())));
        };
        tabs.widthProperty().addListener((o, a, b) -> adapt.run());
        recommendation.layoutBoundsProperty().addListener((o, a, b) -> adapt.run());
        tabs.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> adapt.run());
        adapt.run();
        return box;
    }

    private Node content(Run snapshot) {
        return switch (section) {
            case "artifacts" -> new ArtifactPane(ui, snapshot.data(), path -> inspect(path, "", "")).view(focusedFile);
            case "technologies", "strings", "evidence" -> new EvidencePane(ui, snapshot, section,
                    section.equals("evidence") ? evidenceText : "", section.equals("evidence") ? evidencePath : "",
                    section.equals("evidence") ? evidenceKind : "", query -> export(snapshot, query), this::locate).view();
            default -> summary(snapshot);
        };
    }

    private void inspect(String path, String value, String kind) {
        evidencePath = path;
        evidenceText = value;
        evidenceKind = kind;
        section = "evidence";
        ui.render();
    }

    private void locate(String path) {
        focusedFile = path;
        section = "artifacts";
        ui.render();
    }

    private String counts(Analysis data) {
        return t("fileCount") + "  " + data.artifacts().size() + "   ·   "
                + t("endpoints") + "  " + data.endpoints().size() + "   ·   "
                + data.durationMs() + " ms";
    }

    private Node summary(Run snapshot) {
        var data = snapshot.data();
        var roles = new java.util.LinkedHashMap<String, Analysis.Endpoint>();
        data.endpoints().forEach(e -> roles.put(e.value(), e));
        var weak = data.endpoints().stream().filter(e -> e.reason().equals("SHORT_LITERAL"))
                .map(Analysis.Endpoint::value).collect(Collectors.toSet());
        var include = new CheckBox(t("shortLiterals") + " (" + weak.size() + ")");
        include.setId("shortLiterals");
        include.setTooltip(new Tooltip(t("reason.SHORT_LITERAL")));
        var guide = new SummaryGuide(ui, snapshot, this::locate, kind -> inspect("", "", kind));
        var intro = guide.header(counts(data));
        if (!weak.isEmpty()) intro.getChildren().add(include);

        var search = new TextField(filter);
        search.setPromptText(t("filter"));
        search.setId("filter");
        search.setAccessibleText(t("filter"));
        HBox.setHgrow(search, Priority.ALWAYS);
        var grid = new ExplorerControls<Fact>(ui, "findings", "noRows");
        var table = grid.table;
        grid.column("kind", t("kind"), 92, f -> f.key().equals("DOMAIN") ? t("domain") : f.key());
        table.getColumns().getFirst().setMinWidth(90);
        grid.column("value", t("value"), 300, Fact::value);
        grid.column("role", t("suggestedRole"), 138, f -> {
            var e = roles.get(f.value());
            return e == null ? "—" : ui.translated("endpointClass.", e.category());
        });
        table.getColumns().getLast().setMinWidth(118);
        grid.column("source", t("source"), 222, f -> displayPath(ui, f.path()));
        table.setPlaceholder(note(t("empty")));
        var addresses = new java.util.LinkedHashMap<String, Fact>();
        for (var fact : data.facts()) if ("ENDPOINT".equals(fact.kind())) addresses.putIfAbsent(fact.value(), fact);
        var ranked = new java.util.ArrayList<>(addresses.values());
        ranked.sort(java.util.Comparator.comparingInt(f -> {
            var role = roles.get(f.value());
            if (role != null && Coverage.priority(role)) return 0;
            return role == null || "LOW".equals(role.confidence()) ? 2 : 1;
        }));
        var matches = new FilteredList<>(FXCollections.observableArrayList(ranked));
        var sorted = new SortedList<>(matches);
        sorted.comparatorProperty().bind(table.comparatorProperty());
        table.setItems(sorted);
        Runnable refine = () -> {
            filter = search.getText();
            String term = filter.strip().toLowerCase(Locale.ROOT);
            matches.setPredicate(f -> (include.isSelected() || !weak.contains(f.value())) && matches(term, f.value(), f.path()));
        };
        include.setOnAction(e -> refine.run());
        search.textProperty().addListener((o, a, b) -> refine.run());
        refine.run();
        var copy = button(t("copy"), () -> {
            var item = new ClipboardContent();
            item.putString(grid.selected().value());
            Clipboard.getSystemClipboard().setContent(item);
            ui.log(t("copied"));
        }, "compact");
        var inspect = button(t("inspect"), () -> inspect("", grid.selected().value(), "ENDPOINT"), "compact");
        inspect.setId("findingInspect");
        copy.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());
        inspect.disableProperty().bind(copy.disableProperty());
        grid.openWith(f -> inspect("", f.value(), "ENDPOINT"));
        var content = new VBox(8, intro, row(8, search, copy, inspect), table, guide.shortcuts());
        content.setMinHeight(Region.USE_PREF_SIZE);
        table.setPrefHeight(145);
        return content;
    }

    private void export(Run snapshot, EvidencePane.Query query) {
        var chooser = new FileChooser();
        boolean strings = query != null;
        boolean includeValues = false;
        if (strings) {
            var prompt = new Alert(Alert.AlertType.CONFIRMATION);
            ExplorerControls.style(ui, prompt);
            prompt.setTitle(t("exportStrings"));
            prompt.setHeaderText(t("stringPrivacy"));
            var optIn = new CheckBox(t("stringOptIn"));
            optIn.setId("includeValues");
            prompt.getDialogPane().setContent(new VBox(12, note(t("stringPrivacyHint")), optIn));
            var ok = new ButtonType(t("exportStrings"), ButtonBar.ButtonData.OK_DONE);
            prompt.getButtonTypes().setAll(ok, new ButtonType(t("cancel"), ButtonBar.ButtonData.CANCEL_CLOSE));
            if (prompt.showAndWait().orElse(null) != ok) return;
            includeValues = optIn.isSelected();
        }
        chooser.setTitle(t(strings ? "exportStrings" : "export"));
        chooser.setInitialFileName("OpenTheDoor-" + snapshot.id());
        var initial = ui.store().root().resolve("reports").toFile();
        if (initial.isDirectory()) chooser.setInitialDirectory(initial);
        if (!strings) chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("Markdown", "*.md"),
                new FileChooser.ExtensionFilter("JSON", "*.json"),
                new FileChooser.ExtensionFilter("HTML", "*.html"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV", "*.csv"));
        File dest = chooser.showSaveDialog(ui.stage);
        if (dest == null) return;
        var format = chooser.getSelectedExtensionFilter().getExtensions().getFirst().substring(1);
        var path = dest.getName().toLowerCase(Locale.ROOT).endsWith(format)
                ? dest.toPath() : Path.of(dest.getPath() + format);
        var source = research();
        boolean french = ui.french();
        boolean raw = includeValues;
        ui.async(() -> {
            if (strings) source.exportStrings(snapshot.id(), path, query.text(), query.regex(), query.category(), raw);
            else source.export(snapshot.id(), path, french);
            return path;
        }, saved -> ui.log(t("fileSaved") + "  " + saved.getFileName()), () -> ui.log(t("newFileError")));
    }
}
