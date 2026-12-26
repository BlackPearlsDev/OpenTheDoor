package openthedoor.desktop;

import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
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
import openthedoor.core.SampleArchive;
import openthedoor.core.Workbench;
import openthedoor.scan.ScanResult;
import openthedoor.scan.ScanResult.Finding;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

import static openthedoor.desktop.Controls.*;

final class AnalyzerPane {
    private final Workspace ui;
    private Task<ScanResult> task;
    private ScanResult result;
    private Path source;
    private String filter = "";
    private String error;
    private boolean exporting;

    AnalyzerPane(Workspace ui) { this.ui = ui; }

    private String t(String key) { return ui.t(key); }
    boolean hasResults() { return task == null && result != null; }
    boolean busy() { return task != null || exporting; }
    void reset() {
        result = null;
        source = null;
        filter = "";
        error = null;
    }

    Node welcome() {
        var zone = panel(10);
        zone.getStyleClass().add("drop-zone");
        zone.setAlignment(Pos.CENTER);
        zone.setMinHeight(194);
        if (task != null) {
            var bar = new ProgressBar();
            bar.setPrefWidth(300);
            zone.getChildren().addAll(label(t("scanning"), "section"), bar,
                    button(t("cancel"), () -> task.cancel(true)));
        } else {
            var mark = icon("upload");
            mark.getStyleClass().add("upload");
            var browse = button(t("browse"), this::browse, "primary");
            browse.setId("browse");
            var second = result == null ? button(t("sample"), () -> start(null))
                    : button(t("results"), () -> ui.navigate("analysis"));
            second.setId(result == null ? "sample" : "results");
            var actions = row(10, browse, second);
            actions.setAlignment(Pos.CENTER);
            actions.setPadding(new Insets(8, 0, 0, 0));
            zone.getChildren().addAll(mark, label(t("drop"), "section"),
                    label("APK   /   XAPK   /   APKS   /   APKM   /   AAB   /   ZIP   /   JAR", "mono", "muted"), actions);
            if (error != null) zone.getChildren().add(label(t(error), "warning"));
            if (result != null) zone.getChildren().add(label(name() + "   ·   " + counts(), "muted"));
            acceptDrop(zone);
        }
        return zone;
    }

    private void acceptDrop(Node area) {
        area.setOnDragOver(e -> {
            if (e.getDragboard().getFiles().size() == 1) e.acceptTransferModes(TransferMode.COPY);
            e.consume();
        });
        area.setOnDragDropped(e -> {
            var files = e.getDragboard().getFiles();
            e.setDropCompleted(files.size() == 1);
            if (files.size() == 1) start(files.getFirst().toPath());
            e.consume();
        });
    }

    private void browse() {
        var open = new FileChooser();
        open.setTitle(t("browse"));
        open.getExtensionFilters().add(new FileChooser.ExtensionFilter(t("archive"),
                "*.zip", "*.apk", "*.xapk", "*.apks", "*.apkm", "*.aab", "*.jar"));
        File file = open.showOpenDialog(ui.stage);
        if (file != null) start(file.toPath());
    }

    void start(Path file) {
        if (task != null) return;
        error = null;
        task = new Task<>() {
            @Override protected ScanResult call() throws IOException {
                return file == null ? SampleArchive.analyze() : Workbench.analyze(file);
            }
        };
        task.setOnSucceeded(e -> {
            result = task.getValue();
            source = file;
            filter = "";
            task = null;
            var snapshot = result;
            var project = ui.project();
            var store = ui.store();
            ui.async(() -> store.recordScan(project, file, snapshot), run -> {
                ui.log(t("analysisSaved"));
                ui.refreshOverview();
            }, () -> ui.log(t("analysisUnsaved")));
            ui.log(name() + "   ·   " + counts());
            if (result.limited()) ui.log(t("limited"));
            ui.render();
        });
        task.setOnFailed(e -> {
            Throwable failure = task.getException();
            String detail = String.valueOf(failure.getMessage()).toLowerCase(Locale.ROOT);
            error = detail.contains("limit") ? "limitError" : "archiveError";
            task = null;
            ui.log(t(error));
            ui.render();
        });
        task.setOnCancelled(e -> {
            task = null;
            ui.log(t("cancelled"));
            ui.render();
        });
        ui.log(t("scanning"));
        ui.navigate("analysis");
        Thread.ofPlatform().daemon().name("openthedoor-scan").start(task);
    }

    private String name() { return source == null ? t("sampleName") : source.getFileName().toString(); }

    private String counts() {
        return result.entryCount() + " " + t("entries") + "    /    " + result.urls().size() + " URL    /    "
                + result.domains().size() + " " + t("domains");
    }

    Node view() {
        if (!hasResults()) return welcome();
        var title = label(name(), "section");
        title.setTooltip(new Tooltip(name()));
        var save = button(t("export"), this::export, "primary");
        save.setDisable(exporting);
        save.setId("export");
        var heading = row(10, title, space(), button(t("another"), this::browse), save);
        var search = new TextField(filter);
        search.setPromptText(t("filter"));
        search.setId("filter");
        search.setAccessibleText(t("filter"));
        HBox.setHgrow(search, Priority.ALWAYS);
        var table = new TableView<Finding>();
        table.setId("findings");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.getColumns().add(column(t("kind"), f -> f.kind().equals("DOMAIN") ? t("domain") : "URL", 100));
        table.getColumns().add(column(t("value"), Finding::value, 355));
        table.getColumns().add(column(t("source"), Finding::source, 260));
        table.setPlaceholder(note(t("empty")));
        var matches = new FilteredList<>(FXCollections.observableArrayList(result.findings()));
        var sorted = new SortedList<>(matches);
        sorted.comparatorProperty().bind(table.comparatorProperty());
        table.setItems(sorted);
        Runnable refine = () -> {
            filter = search.getText();
            String term = filter.strip().toLowerCase(Locale.ROOT);
            matches.setPredicate(f -> f.value().toLowerCase(Locale.ROOT).contains(term)
                    || f.source().toLowerCase(Locale.ROOT).contains(term));
        };
        search.textProperty().addListener((o, a, b) -> refine.run());
        refine.run();
        var copy = button(t("copy"), () -> {
            var item = new ClipboardContent();
            item.putString(table.getSelectionModel().getSelectedItem().value());
            Clipboard.getSystemClipboard().setContent(item);
            ui.log(t("copied"));
        });
        copy.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());
        VBox.setVgrow(table, Priority.ALWAYS);
        var box = new VBox(10, heading, label(counts(), "muted"), row(10, search, copy), table);
        if (error != null) box.getChildren().add(label(t(error), "warning"));
        if (result.limited()) box.getChildren().add(label(t("limited"), "warning"));
        box.getChildren().add(label("SHA-256    " + result.sha256(), "muted", "mono"));
        acceptDrop(box);
        return box;
    }

    private TableColumn<Finding, String> column(String name, Function<Finding, String> text, int width) {
        var col = new TableColumn<Finding, String>(name);
        col.setPrefWidth(width);
        col.setCellValueFactory(row -> new ReadOnlyStringWrapper(text.apply(row.getValue())));
        col.setCellFactory(c -> new TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                setTooltip(empty ? null : new Tooltip(item));
            }
        });
        return col;
    }

    private void export() {
        var chooser = new FileChooser();
        chooser.setTitle(t("export"));
        chooser.setInitialFileName("OpenTheDoor.md");
        var initial = ui.store().root().resolve("reports").toFile();
        if (initial.isDirectory()) chooser.setInitialDirectory(initial);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Markdown", "*.md"));
        File dest = chooser.showSaveDialog(ui.stage);
        if (dest == null) return;
        ScanResult snapshot = result;
        exporting = true;
        ui.render();
        CompletableFuture.runAsync(() -> {
            try {
                snapshot.writeMarkdown(dest.toString());
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }).whenComplete((v, err) -> Platform.runLater(() -> {
            exporting = false;
            ui.log(t(err == null ? "saved" : "saveError"));
            ui.render();
        }));
    }

    void close() {
        if (task != null) task.cancel(true);
    }
}
