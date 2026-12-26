package openthedoor.desktop;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.DirectoryChooser;
import openthedoor.capture.CaptureStats;
import openthedoor.capture.CaptureTarget;
import openthedoor.config.ServerConfig;
import openthedoor.core.Workbench;
import openthedoor.diagnostic.LocalChecks;
import openthedoor.net.ListenerHandle;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static openthedoor.desktop.Controls.*;

final class ListenerPane {
    private final Workspace ui;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().name("openthedoor-listener").factory());
    private volatile ListenerHandle handle;
    private String port = "8080";
    private boolean http, raw;
    private String directory = defaultMocks();
    private boolean changing, checking;
    private String checkPort = "8080";
    private String check, problem, lastAlert;
    private Label summary, dashboardTotals, dashboardState;
    private Label events, bytes, missed, recorded, pending, rejected, activeCount, pauses;
    private Label readRate, writeRate, heap, queue, state;
    private long announced;
    private volatile CaptureStats stats;

    SaveProgress.Counts counts() {
        var current = handle;
        return SaveProgress.Counts.of(current == null ? stats : current.stats());
    }

    ListenerPane(Workspace ui) { this.ui = ui; }

    private static String defaultMocks() {
        String exe = System.getProperty("jpackage.app-path");
        return (exe == null ? Path.of("mocks").toAbsolutePath() : Path.of(exe).resolveSibling("mocks")).toString();
    }

    private String t(String key) { return ui.t(key); }

    boolean busy() { return changing || handle != null; }

    void onProjectChanged() {
        var p = ui.project();
        if (busy()) throw new IllegalStateException("Stop the listener before switching projects.");
        port = p == null ? "8080" : Integer.toString(p.port());
        checkPort = port;
        http = p != null && "http-listen".equals(p.mode());
        directory = p == null || p.mockDir().isBlank() ? defaultMocks() : p.mockDir();
        raw = false;
        stats = null;
        announced = 0;
        check = problem = lastAlert = null;
        checking = false;
    }

    Label summary() {
        summary = label("", "mono");
        return summary;
    }

    Node dashboard() {
        dashboardTotals = note("");
        dashboardState = note("");
        return new VBox(6, summary(), dashboardTotals, dashboardState);
    }

    private String address() { return (http ? "HTTP" : "TCP") + "   127.0.0.1:" + port; }

    private String warning() {
        if (stats == null) return null;
        if (stats.error() != null && !stats.error().isBlank()) {
            return switch (stats.error()) {
                case "QUOTA" -> t("captureQuota");
                case "SQLITE_FULL" -> t("captureFull");
                default -> t("captureError") + "  " + stats.error();
            };
        }
        if (stats.rejected() + stats.incomplete() > 0) return t("captureIncomplete");
        if (stats.saturated()) return t("captureSaturated");
        if (stats.pauses() > 0) return t("captureRecovered");
        return null;
    }

    private void updateState(Label l, String warning, boolean active) {
        if (l == null) return;
        l.getStyleClass().removeAll("warning", "success");
        if (warning != null) {
            l.setText(warning);
            l.getStyleClass().add("warning");
        } else if (changing) {
            l.setText(t("working"));
        } else if (stats != null) {
            l.setText(t(active ? (raw ? "captureRawOn" : "captureOn") : "captureComplete"));
            l.getStyleClass().add("success");
        } else {
            l.setText(t("captureIdle"));
        }
    }

    void refresh() {
        var current = handle;
        boolean active = current != null;
        if (current != null) {
            stats = current.stats();
            if (stats.received() > announced) {
                ui.log(address() + "   ·   " + t("events") + " " + stats.received() + "   /   "
                        + t("bytes") + " " + stats.bytes());
                announced = stats.received();
            }
        }
        String alert = warning();
        if (alert != null && !alert.equals(lastAlert)) ui.log(alert);
        lastAlert = alert;
        ui.status(active, alert != null ? t("captureWarning") : changing ? t("working") : active ? address() : t("offline"));
        if (summary != null) summary.setText(address());
        updateState(dashboardState, alert, active);
        updateState(state, alert, active);
        if (dashboardTotals != null) {
            dashboardTotals.setText(t("captureActive") + " " + (active ? stats.activeConnections() : 0)
                    + "    /    " + t("sessionWritten") + " " + (stats == null ? 0 : stats.recorded()));
        }
        if (events == null) return;
        var runtime = Runtime.getRuntime();
        heap.setText(mib(runtime.totalMemory() - runtime.freeMemory()));
        activeCount.setText(active ? Long.toString(stats.activeConnections()) : "0");
        readRate.setText(active ? rate(stats.incomingRate()) : "0");
        writeRate.setText(active ? rate(stats.writeRate()) : "0");
        queue.setText(stats == null ? "0" : mib(stats.pendingBytes()));
        events.setText(stats == null ? "0" : Long.toString(stats.received()));
        bytes.setText(stats == null ? "0" : Long.toString(stats.bytes()));
        recorded.setText(stats == null ? "0" : Long.toString(stats.recorded()));
        pending.setText(stats == null ? "0" : Long.toString(stats.pending()));
        missed.setText(stats == null ? "0" : Long.toString(stats.incomplete()));
        rejected.setText(stats == null ? "0" : Long.toString(stats.rejected()));
        pauses.setText(stats == null ? "0" : Long.toString(stats.pauses()));
    }

    private String rate(double rate) { return String.format(Locale.ROOT, "%.0f", rate); }
    private String mib(long bytes) {
        return String.format(t("captureUnit").equals("Mio") ? Locale.FRENCH : Locale.ENGLISH,
                "%.1f %s", bytes / 1048576d, t("captureUnit"));
    }

    Node view() {
        boolean active = handle != null;
        var mode = new ComboBox<String>();
        mode.getItems().addAll("TCP", "HTTP/1.1");
        mode.getSelectionModel().select(http ? 1 : 0);
        mode.setId("transport");
        mode.setAccessibleText(t("transport"));
        mode.setOnAction(e -> {
            http = mode.getSelectionModel().getSelectedIndex() == 1;
            problem = null;
            ui.render();
        });
        var field = portInput(port);
        field.textProperty().addListener((o, a, b) -> port = b);
        var save = button(t("captureSave"), () -> configure(false));
        save.setId("listenerSave");
        var form = new VBox(9, row(12, label(t("transport")), mode,
                label("127.0.0.1", "mono", "muted"), label("Port"), field, space(), save));
        if (http) {
            var folder = new TextField(directory);
            folder.setEditable(false);
            folder.setAccessibleText(t("mocks"));
            HBox.setHgrow(folder, Priority.ALWAYS);
            var change = button(t("directory"), () -> {
                var choose = new DirectoryChooser();
                choose.setTitle(t("mocks"));
                File dir = choose.showDialog(ui.stage);
                if (dir != null) {
                    directory = dir.toString();
                    folder.setText(directory);
                }
            });
            form.getChildren().addAll(row(10, label(t("mocks")), folder, change), note(t("plain")));
        } else {
            form.getChildren().add(note(t("tcp")));
        }
        var record = new CheckBox(t("captureRaw"));
        record.setId("recordRaw");
        record.setSelected(raw);
        record.setTooltip(new Tooltip(t("captureRawWarning")));
        var notice = note(raw ? t("captureRawWarning") : t("private"));
        if (raw) notice.getStyleClass().add("warning");
        record.selectedProperty().addListener((o, a, b) -> {
            raw = b;
            notice.setText(t(raw ? "captureRawWarning" : "private"));
            notice.getStyleClass().remove("warning");
            if (raw) notice.getStyleClass().add("warning");
        });
        form.getChildren().add(row(14, record, notice));
        for (Node node : form.getChildren()) {
            if (node instanceof HBox group) {
                for (Node control : group.getChildren()) {
                    if (!(control instanceof Label)) control.setDisable(busy() || ui.project() == null);
                }
            }
        }
        var action = button(t(active ? "stop" : "start"), active ? this::stop : () -> configure(true), active ? "danger" : "primary");
        action.setId("toggle");
        action.setDisable(changing || ui.project() == null);
        state = note("");
        state.setId("captureState");
        var config = panel(10, form, row(14, action, state));
        config.setPadding(new Insets(14, 18, 14, 18));
        if (problem != null) config.getChildren().add(label(t(problem), "warning"));
        var figures = new GridPane();
        figures.setHgap(12);
        figures.setVgap(8);
        for (int i = 0; i < 4; i++) {
            var col = new ColumnConstraints();
            col.setPercentWidth(25);
            figures.getColumnConstraints().add(col);
        }
        figures.addRow(0, counter("captureReceived", events = metric("events")),
                counter("sessionWritten", recorded = metric("recorded")),
                counter("capturePending", pending = metric("pending")),
                counter("bytes", bytes = metric("bytes")));
        figures.addRow(1, counter("captureActive", activeCount = metric("activeCount")),
                counter("capturePauses", pauses = metric("pauses")),
                counter("captureMissing", missed = metric("incomplete")),
                counter("captureRejected", rejected = metric("rejected")));
        figures.addRow(2, counter("captureReadRate", readRate = metric("readRate")),
                counter("captureWriteRate", writeRate = metric("writeRate")),
                counter("captureHeap", heap = metric("heap")),
                counter("captureQueue", queue = metric("queue")));
        var metrics = panel(10, figures, note(t("countHint")));
        metrics.setPadding(new Insets(14, 18, 14, 18));
        return new VBox(12, config, metrics);
    }

    private Label metric(String id) {
        var value = label("", "section");
        value.setId(id);
        return value;
    }

    private VBox counter(String title, Label value) {
        return new VBox(1, label(t(title), "muted"), value);
    }

    private TextField portInput(String value) {
        var portField = new TextField(value);
        portField.setId("port");
        portField.setAccessibleText("Port");
        portField.setPrefColumnCount(6);
        return portField;
    }

    private int parse(String value) {
        int n = Integer.parseInt(value);
        if (n < 1 || n > 65535) throw new IllegalArgumentException();
        return n;
    }

    private void configure(boolean start) {
        var project = ui.project();
        if (project == null || busy()) return;
        var store = ui.store();
        ServerConfig config;
        try {
            var p = new Properties();
            p.setProperty("mode", http ? "http-listen" : "tcp-listen");
            p.setProperty("port", Integer.toString(parse(port)));
            p.setProperty("mockDir", directory);
            p.setProperty("savePackets", Boolean.toString(start && raw));
            config = ServerConfig.from(p);
            config.setCapture(new CaptureTarget(project.database(), project.id(), project.quotaBytes()));
        } catch (IllegalArgumentException e) {
            problem = "invalidPort";
            ui.render();
            return;
        }
        changing = true;
        problem = null;
        check = null;
        ui.render();
        worker.execute(() -> {
            try {
                String mocks = config.getMockDir();
                if (config.getMode().equals("http-listen") && !Files.isDirectory(Path.of(mocks))) {
                    finish("folderError", null);
                    return;
                }
                var updated = store.listener(project, config.getMode(), config.getPort(), mocks.equals(defaultMocks()) ? "" : mocks);
                Platform.runLater(() -> ui.setProjectDetails(updated));
                if (start) {
                    handle = Workbench.listen(config);
                    Platform.runLater(() -> announced = 0);
                }
                finish(null, start ? "started" : "captureSaved");
            } catch (Exception e) {
                finish(e instanceof java.net.BindException ? "bindError" : "captureStartError", null);
            }
        });
    }

    private void finish(String error, String success) {
        Platform.runLater(() -> {
            changing = false;
            problem = error;
            if ("stopped".equals(success)) ui.saving.done(this, error != null);
            if ("stopped".equals(success) || error != null) raw = false;
            ui.log(error == null ? t(success) + "   " + address() : t(error));
            ui.render();
        });
    }

    private void stop() {
        ui.saving.watch(this, this::counts);
        changing = true;
        check = null;
        ui.render();
        worker.execute(() -> {
            ListenerHandle previous = handle;
            String error = null;
            try {
                previous.close();
            } catch (RuntimeException e) {
                error = "captureError";
            } finally {
                stats = previous.stats();
                handle = null;
            }
            finish(error, "stopped");
        });
    }

    Node diagnostics(Node environment) {
        var field = portInput(checkPort);
        var result = note(check == null ? t("notTested") : t(check));
        if (check != null) result.getStyleClass().add(check.equals("AVAILABLE") ? "success" : "warning");
        var test = button(t("check"), () -> probe(field.getText()), "primary");
        test.setId("probe");
        field.textProperty().addListener((o, a, b) -> {
            checkPort = b;
            check = null;
            result.getStyleClass().removeAll("success", "warning");
            result.setText(t("notTested"));
        });
        var actions = row(10, label("127.0.0.1", "mono"), label("Port"), field, test);
        actions.setDisable(checking);
        return new VBox(16, panel(14, label(t("availability"), "section"), actions,
                checking ? note(t("checking")) : result, note(t("pointInTime"))),
                panel(14, label(t("environment"), "section"), environment, note(t("optional"))));
    }

    private void probe(String value) {
        int n;
        try {
            n = parse(value);
        } catch (IllegalArgumentException e) {
            check = "invalidPort";
            ui.render();
            return;
        }
        checking = true;
        ui.render();
        var project = ui.project();
        var store = ui.store();
        ui.async(() -> {
            String result = LocalChecks.testPort(n).name();
            if (project != null) store.diagnostic(project, "TCP_PORT", result);
            return result;
        }, result -> {
            if (project != null && !project.database().equals(ui.project().database())) return;
            checking = false;
            check = result;
            ui.log("127.0.0.1:" + n + "   " + t(check));
            ui.render();
        }, () -> {
            checking = false;
            check = "UNAVAILABLE";
            ui.render();
        });
    }

    /** Called off the UI thread, before the workspace lock is released. */
    void closeAndAwait() {
        var finished = worker.submit(() -> {
            var current = handle;
            if (current == null) return;
            try { current.close(); }
            finally {
                stats = current.stats();
                handle = null;
            }
        });
        worker.shutdown();
        boolean interrupted = false;
        while (!worker.isTerminated()) {
            try {
                worker.awaitTermination(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
        if (finished.state() == java.util.concurrent.Future.State.FAILED)
            throw new IllegalStateException("Listener close failed", finished.exceptionNow());
    }
}
