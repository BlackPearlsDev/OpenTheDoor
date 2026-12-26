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
    private Thread worker;
    private boolean loading, stopping;
    private Options options = Options.DEFAULT;
    private Run run;
    private String error;
    private String section = "summary", filter = "", evidenceText = "", evidencePath = "";

    AnalyzerPane(Workspace ui) { this.ui = ui; }

    private String t(String key) { return ui.t(key); }
    private Research research() { return new Research(ui.store(), ui.project()); }
    boolean hasResults() { return task == null && run != null; }
    boolean busy() { return task != null || loading; }

    void reset() {
        options = Options.DEFAULT;
        show(null, null);
    }

    private void show(Run result, String evidence) {
        run = result;
        error = null;
        filter = "";
        evidencePath = "";
        evidenceText = evidence == null ? "" : evidence;
        section = evidence == null ? "summary" : "evidence";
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
        } else {
            var mark = icon("upload");
            mark.getStyleClass().add("upload");
            var browse = button(t("browse"), this::browse, "primary");
            browse.setId("browse");
            var second = run == null ? button(t("sample"), () -> start(null))
                    : button(t("results"), () -> ui.navigate("analysis"));
            second.setId(run == null ? "sample" : "results");
            var actions = row(10, browse, second, expert());
            actions.setAlignment(Pos.CENTER);
            actions.setPadding(new Insets(8, 0, 0, 0));
            zone.getChildren().addAll(mark, label(t("drop"), "section"), note(t("formatsHint")), actions);
            if (error != null) zone.getChildren().add(label(t(error), "warning"));
            if (run != null) zone.getChildren().add(label(counts(run.data()), "muted"));
            acceptDrop(zone);
        }
        return zone;
    }

    private void acceptDrop(Node area) {
        area.setOnDragOver(e -> {
            if (!busy() && e.getDragboard().getFiles().size() == 1) e.acceptTransferModes(TransferMode.COPY);
            e.consume();
        });
        area.setOnDragDropped(e -> {
            var files = e.getDragboard().getFiles();
            boolean accepted = !busy() && files.size() == 1;
            e.setDropCompleted(accepted);
            if (accepted) start(files.getFirst().toPath());
            e.consume();
        });
    }

    private void browse() {
        var open = new FileChooser();
        open.setTitle(t("browse"));
        open.getExtensionFilters().addAll(new FileChooser.ExtensionFilter(t("allFiles"), "*.*"),
                new FileChooser.ExtensionFilter(t("archive"), "*.zip", "*.apk", "*.xapk", "*.apks", "*.apkm",
                        "*.aab", "*.jar", "*.obb", "*.air"));
        File file = open.showOpenDialog(ui.stage);
        if (file != null) start(file.toPath());
    }

    void start(Path file) {
        if (busy()) return;
        error = null;
        stopping = false;
        var source = research();
        var settings = options;
        task = new Task<>() {
            @Override protected Run call() throws Exception {
                return source.analyze(file, settings, bytes -> updateMessage(ProjectsPane.size(bytes)));
            }
        };
        task.setOnSucceeded(e -> {
            show(task.getValue(), null);
            task = null;
            worker = null;
            ui.log(t("analysisSaved"));
            ui.log(counts(run.data()));
            if (run.data().limited()) ui.log(t("limited"));
            ui.refreshAnalysis();
        });
        task.setOnFailed(e -> {
            var failure = task.getException();
            task = null;
            worker = null;
            if (stopping) ui.log(t("cancelled"));
            else {
                String detail = String.valueOf(failure.getMessage()).toLowerCase(Locale.ROOT);
                error = detail.contains("limit") ? "limitError" : "archiveError";
                ui.log(t(error) + " (" + failure.getClass().getSimpleName() + ")");
            }
            ui.refreshAnalysis();
        });
        ui.log(t("scanning"));
        ui.navigate("analysis");
        worker = Thread.ofPlatform().daemon().name("openthedoor-scan").start(task);
    }

    private void stop() {
        if (worker == null) return;
        // Keep the project locked until the scanner has closed its streams and left any transaction.
        stopping = true;
        worker.interrupt();
        ui.render();
    }

    void close() {
        if (worker != null) worker.interrupt();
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
        var heading = row(8, historyBox(), expert(), button(t("another"), this::browse, "compact"), save);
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
        var box = new VBox(8, heading);
        if (error != null) box.getChildren().add(label(t(error), "warning"));
        if (run.data().limited()) box.getChildren().add(label(t("limited"), "warning"));
        box.getChildren().add(tabs);
        acceptDrop(box);
        return box;
    }

    private Node content(Run snapshot) {
        return switch (section) {
            case "artifacts" -> new ArtifactPane(ui, snapshot.data(), path -> {
                evidencePath = path;
                evidenceText = "";
                section = "evidence";
                ui.render();
            }).view();
            case "technologies", "strings", "evidence" -> new EvidencePane(ui, snapshot.id(), snapshot.data(), section,
                    section.equals("evidence") ? evidenceText : "", section.equals("evidence") ? evidencePath : "",
                    query -> export(snapshot, query)).view();
            default -> summary(snapshot);
        };
    }

    private String counts(Analysis data) {
        return data.artifacts().size() + " " + t("files").toLowerCase(Locale.ROOT) + "   ·   "
                + data.endpoints().size() + " " + t("endpoints").toLowerCase(Locale.ROOT) + "   ·   "
                + data.durationMs() + " ms";
    }

    private Node summary(Run snapshot) {
        var data = snapshot.data();
        var title = row(10, label(format(ui, data.format()), "metric"), label(counts(data), "muted"), space());
        if (snapshot.cached()) title.getChildren().add(label(t("cacheHit"), "success"));
        var engines = data.facts().stream().filter(f -> "ENGINE".equals(f.kind()) && !"Unknown".equals(f.key())).map(Fact::key)
                .distinct().limit(4).collect(Collectors.joining(" · "));
        var weak = data.endpoints().stream().filter(e -> e.reason().equals("SHORT_LITERAL"))
                .map(Analysis.Endpoint::value).collect(Collectors.toSet());
        var include = new CheckBox(t("shortLiterals") + " (" + weak.size() + ")");
        include.setId("shortLiterals");
        include.setTooltip(new Tooltip(t("reason.SHORT_LITERAL")));
        String guidance = data.endpoints().isEmpty() ? "noAddresses" :
                weak.size()==data.endpoints().size() ? "onlyShort" : "addressHint";
        var help = note((engines.isBlank() ? t("noEngine") : t("engineHint") + " " + engines)
                + "  " + t(guidance));
        help.setMinHeight(Region.USE_PREF_SIZE);
        var intro = new VBox(5, title, help);
        if (!weak.isEmpty()) intro.getChildren().add(include);
        intro.setMinHeight(Region.USE_PREF_SIZE);
        intro.getStyleClass().add("metrics");

        var search = new TextField(filter);
        search.setPromptText(t("filter"));
        search.setId("filter");
        search.setAccessibleText(t("filter"));
        HBox.setHgrow(search, Priority.ALWAYS);
        var grid = new ExplorerControls<Fact>(ui, "findings", "noRows");
        var table = grid.table;
        grid.column("kind", t("kind"), 92, f -> f.key().equals("DOMAIN") ? t("domain") : f.key());
        grid.column("value", t("value"), 320, Fact::value);
        grid.column("source", t("source"), 222, f -> displayPath(ui, f.path()));
        table.setPlaceholder(note(t("empty")));
        var addresses = new java.util.LinkedHashMap<String, Fact>();
        for (var fact : data.facts()) if ("ENDPOINT".equals(fact.kind())) addresses.putIfAbsent(fact.value(), fact);
        var matches = new FilteredList<>(FXCollections.observableArrayList(addresses.values()));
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
        var inspect = button(t("inspect"), () -> open(snapshot.id(), grid.selected().value()), "compact");
        inspect.setId("findingInspect");
        copy.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());
        inspect.disableProperty().bind(copy.disableProperty());
        grid.openWith(f -> open(snapshot.id(), f.value()));
        var hash = label("SHA-256    " + data.sha256(), "muted", "mono");
        hash.setTooltip(new Tooltip(hash.getText()));
        return new VBox(8, intro, row(8, search, copy, inspect), table,
                row(8, hash, space(), button(t("investigation"), () -> ui.navigate("investigation"), "compact")));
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
