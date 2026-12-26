package openthedoor.desktop;

import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.DirectoryChooser;
import openthedoor.config.ServerConfig;
import openthedoor.core.Workbench;
import openthedoor.diagnostic.LocalChecks;
import openthedoor.net.ListenerHandle;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static openthedoor.desktop.Controls.*;

final class ListenerPane {
    private final Workspace ui;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().name("openthedoor-listener").factory());
    private volatile ListenerHandle handle;
    private String port = "8080";
    private boolean http;
    private String directory = defaultMocks();
    private boolean changing;
    private boolean checking;
    private String checkPort = "8080";
    private String check;
    private String problem;
    private Label summary;
    private Label events, bytes, missed;
    private long reads, volume, dropped;
    private long announced;

    ListenerPane(Workspace ui) { this.ui = ui; }

    private static String defaultMocks() {
        String exe = System.getProperty("jpackage.app-path");
        return (exe == null ? Path.of("mocks").toAbsolutePath() : Path.of(exe).resolveSibling("mocks")).toString();
    }

    private String t(String key) { return ui.t(key); }

    Label summary() {
        summary = label("", "mono");
        return summary;
    }

    private String address() { return (http ? "HTTP" : "TCP") + "   127.0.0.1:" + port; }

    void refresh() {
        var current = handle;
        boolean active = current != null;
        ui.status(active, changing ? t("working") : active ? address() : t("offline"));
        if (summary != null) summary.setText(address());
        if (active) {
            reads = current.events();
            volume = current.bytes();
            dropped = current.droppedEvents();
            if (reads > announced) {
                ui.log(address() + "   ·   " + t("events") + " " + reads + "   /   " + t("bytes") + " " + volume);
                announced = reads;
            }
        }
        if (events != null) {
            events.setText(Long.toString(reads));
            bytes.setText(Long.toString(volume));
            missed.setText(Long.toString(dropped));
        }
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
        var form = new VBox(14, row(14, label(t("transport")), mode,
                label("127.0.0.1", "mono", "muted"), label("Port"), field));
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
        for (Node node : form.getChildren()) {
            if (node instanceof HBox group) {
                for (Node control : group.getChildren()) {
                    if (!(control instanceof Label)) control.setDisable(active || changing);
                }
            }
        }
        var action = button(t(active ? "stop" : "start"), active ? this::stop : this::start, active ? "danger" : "primary");
        action.setId("toggle");
        action.setDisable(changing);
        var config = panel(16, label(t("configuration"), "section"), form, row(12, action, note(t("private"))));
        if (problem != null) config.getChildren().add(label(t(problem), "warning"));
        events = label("", "count");
        bytes = label("", "count");
        missed = label("", "count");
        events.setId("events");
        bytes.setId("bytes");
        var metrics = panel(14, label(t("totals"), "section"),
                row(18, counter("events", events), space(), counter("bytes", bytes), space(), counter("missed", missed), space()),
                note(t("countHint")));
        return new VBox(16, config, metrics);
    }

    private VBox counter(String title, Label value) {
        return new VBox(4, value, label(t(title), "muted"));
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

    private void start() {
        ServerConfig config;
        try {
            var p = new Properties();
            p.setProperty("mode", http ? "http-listen" : "tcp-listen");
            p.setProperty("port", Integer.toString(parse(port)));
            p.setProperty("mockDir", directory);
            config = ServerConfig.from(p);
        } catch (IllegalArgumentException e) {
            problem = "invalidPort";
            ui.render();
            return;
        }
        announced = 0;
        changing = true;
        problem = null;
        check = null;
        ui.render();
        worker.execute(() -> {
            try {
                if (config.getMode().equals("http-listen") && !Files.isDirectory(Path.of(config.getMockDir()))) {
                    done("folderError");
                    return;
                }
                handle = Workbench.listen(config);
                done(null);
            } catch (Exception e) {
                done("bindError");
            }
        });
    }

    private void done(String error) {
        Platform.runLater(() -> {
            changing = false;
            problem = error;
            ui.log(error == null ? t(handle == null ? "stopped" : "started") + "   " + address() : t(error));
            ui.render();
        });
    }

    private void stop() {
        changing = true;
        check = null;
        ui.render();
        worker.execute(() -> {
            ListenerHandle previous = handle;
            previous.close();
            handle = null;
            Platform.runLater(() -> {
                reads = previous.events();
                volume = previous.bytes();
                dropped = previous.droppedEvents();
            });
            done(null);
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
        CompletableFuture.supplyAsync(() -> LocalChecks.testPort(n)).whenComplete((outcome, failure) ->
                Platform.runLater(() -> {
                    checking = false;
                    check = failure == null ? outcome.name() : "UNAVAILABLE";
                    ui.log("127.0.0.1:" + n + "   " + t(check));
                    ui.render();
                }));
    }

    void close() {
        // Queue after any in-flight bind. A non-daemon worker drains and closes before JVM exit.
        worker.execute(() -> {
            if (handle != null) handle.close();
            handle = null;
        });
        worker.shutdown();
    }
}
