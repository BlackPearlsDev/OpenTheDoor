package openthedoor.desktop;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.*;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.util.Duration;
import openthedoor.core.Workbench;
import openthedoor.diagnostic.LocalChecks;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;

import static openthedoor.desktop.Controls.*;

final class Workspace implements AutoCloseable {
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");
    final Stage stage;
    final AnalyzerPane analyzer = new AnalyzerPane(this);
    final ListenerPane listener = new ListenerPane(this);
    private final Preferences preferences;
    private final BorderPane root = new BorderPane();
    private final BorderPane main = new BorderPane();
    private final TextArea console = new TextArea();
    private final Image icon = new Image(getClass().getResource("/openthedoor/ui/app-icon.png").toExternalForm());
    private final Timeline timer = new Timeline(new KeyFrame(Duration.seconds(1), e -> listener.refresh()));
    private ResourceBundle messages;
    private String page = "overview";
    private LocalChecks.Environment env;
    private final Label badge = new Label();
    private final Label activity = new Label();
    private final Button clear = new Button();
    private final Map<String, Button> navigation = new LinkedHashMap<>();

    Workspace(Stage stage, Preferences preferences) {
        this.stage = stage;
        this.preferences = preferences;
    }

    void show() {
        var bounds = Screen.getPrimary().getVisualBounds();
        stage.setTitle("OpenTheDoor  /  " + Workbench.VERSION);
        stage.getIcons().add(icon);
        stage.setMinWidth(Math.min(920, bounds.getWidth()));
        stage.setMinHeight(Math.min(640, bounds.getHeight()));
        var scene = new Scene(root, Math.min(1150, bounds.getWidth() - 24), Math.min(780, bounds.getHeight() - 66));
        scene.getStylesheets().add(getClass().getResource("workspace.css").toExternalForm());
        stage.setScene(scene);
        console.setEditable(false);
        console.setWrapText(true);
        console.setId("console");
        console.setMinHeight(26);
        console.getStyleClass().add("console");
        clear.getStyleClass().add("link");
        clear.disableProperty().bind(console.textProperty().isEmpty());
        clear.setOnAction(e -> console.clear());
        activity.getStyleClass().add("eyebrow");
        var tools = row(10, activity, space(), clear);
        tools.setPadding(new Insets(2, 16, 0, 24));
        var logs = new VBox(tools, console);
        logs.setMinHeight(72);
        logs.getStyleClass().add("logs");
        VBox.setVgrow(console, Priority.ALWAYS);
        main.setPadding(new Insets(22, 26, 22, 26));
        main.setMinHeight(400);
        var split = new SplitPane(main, logs);
        split.setOrientation(Orientation.VERTICAL);
        split.setDividerPositions(0.82);
        root.setCenter(split);
        rebuild();
        stage.show();
        timer.setCycleCount(Timeline.INDEFINITE);
        timer.play();
        log(t("ready"));
        if (!preferences.readable()) log(t("prefError"));
        CompletableFuture.supplyAsync(LocalChecks::environment).thenAccept(result -> Platform.runLater(() -> {
            env = result;
            if (page.equals("overview") || page.equals("doctor")) render();
        }));
    }

    String t(String key) { return messages.getString(key); }

    void log(String text) {
        if (console.getLength() > 16000) console.deleteText(0, 4000);
        console.appendText(LocalTime.now().format(CLOCK) + "    " + text.replaceAll("[\\r\\n]", " ") + "\n");
    }

    private void change(boolean french, boolean light) {
        boolean saved = preferences.change(french, light);
        rebuild();
        if (!saved) log(t("prefError"));
    }

    private void rebuild() {
        messages = ResourceBundle.getBundle("openthedoor.desktop.messages",
                preferences.french() ? Locale.FRENCH : Locale.ROOT, ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
        root.getStyleClass().setAll("root", "workspace", preferences.light() ? "light" : "dark");
        var logo = new ImageView(icon);
        logo.setFitWidth(34);
        logo.setFitHeight(34);
        var brand = row(8, logo, label("OpenTheDoor", "brand"));
        brand.setPadding(new Insets(6, 0, 26, 3));
        var nav = new VBox(7, brand, label(t("workspace"), "eyebrow"));
        nav.getStyleClass().add("sidebar");
        nav.setPrefWidth(218);
        nav.setMinWidth(218);
        navigation.clear();
        for (String id : List.of("overview", "analysis", "listener", "doctor")) {
            Button b = navButton(id, () -> navigate(id));
            navigation.put(id, b);
            nav.getChildren().add(b);
        }
        var filler = new Region();
        VBox.setVgrow(filler, Priority.ALWAYS);
        var legacy = navButton("legacy", this::legacy);
        legacy.setTooltip(new Tooltip(t("legacyTip")));
        var language = button(preferences.french() ? "English" : "Français",
                () -> change(!preferences.french(), preferences.light()), "compact");
        language.setId("language");
        var theme = button(t(preferences.light() ? "dark" : "light"),
                () -> change(preferences.french(), !preferences.light()), "compact");
        theme.setId("theme");
        theme.setGraphic(icon(preferences.light() ? "dark" : "light"));
        var bottom = new VBox(14, row(6, language, theme), label("v" + Workbench.VERSION + "   /   Black Pearl", "version"));
        bottom.setPadding(new Insets(10, 0, 6, 2));
        nav.getChildren().addAll(filler, legacy, new Separator(), bottom);
        root.setLeft(nav);
        clear.setText(t("clear"));
        activity.setText(t("activity"));
        navigate(page);
    }

    private Button navButton(String id, Runnable action) {
        Button b = button(t(id), action, "nav");
        b.setId("nav-" + id);
        b.setGraphic(icon(id));
        b.setMaxWidth(Double.MAX_VALUE);
        b.setAlignment(Pos.CENTER_LEFT);
        return b;
    }

    void navigate(String id) {
        page = id;
        navigation.forEach((name, btn) -> {
            btn.getStyleClass().remove("selected");
            if (id.equals(name)) btn.getStyleClass().add("selected");
        });
        render();
    }

    void render() {
        var header = new VBox(5, row(10, label(t(page), "title"), space(), badge), note(t(page + "Hint")));
        header.setPadding(new Insets(0, 0, 20, 0));
        main.setTop(header);
        Node content = switch (page) {
            case "analysis" -> analyzer.view();
            case "listener" -> listener.view();
            case "doctor" -> listener.diagnostics(environment());
            default -> overview();
        };
        if (page.equals("analysis") && analyzer.hasResults()) {
            main.setCenter(content);
        } else {
            var scroll = new ScrollPane(content);
            scroll.setFitToWidth(true);
            scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
            main.setCenter(scroll);
        }
        listener.refresh();
    }

    void status(boolean active, String text) {
        badge.getStyleClass().setAll("label", "badge", active ? "online" : "offline");
        badge.setText("●   " + text);
    }

    private Node overview() {
        var fill = new Region();
        VBox.setVgrow(fill, Priority.ALWAYS);
        var local = panel(12, row(12, icon("listener"), label(t("listener"), "section")),
                listener.summary(), note(t("listenerBrief")), fill, button(t("configure"), () -> navigate("listener")));
        var system = panel(12, row(12, icon("doctor"), label(t("environment"), "section")),
                environment(), button(t("runChecks"), () -> navigate("doctor")));
        var grid = new GridPane();
        grid.setHgap(16);
        for (int i = 0; i < 2; i++) {
            var column = new ColumnConstraints();
            column.setPercentWidth(50);
            grid.getColumnConstraints().add(column);
        }
        grid.addRow(0, local, system);
        return new VBox(18, analyzer.welcome(), grid);
    }

    private VBox environment() {
        if (env == null) return new VBox(label(t("checking"), "muted"));
        return new VBox(8, environmentLine("Java", env.javaVersion(), true),
                environmentLine("Android ADB", t(env.adb() ? "found" : "absent"), env.adb()),
                environmentLine("Npcap", t(env.npcap() ? "found" : "absent"), env.npcap()));
    }

    private HBox environmentLine(String name, String value, boolean ok) {
        return row(8, label(name), space(), label(value, ok ? "success" : "muted"));
    }

    private void legacy() {
        try {
            String image = System.getProperty("jpackage.app-path");
            ProcessBuilder pb = image != null ? new ProcessBuilder(image, "--ui")
                    : new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "-cp", System.getProperty("java.class.path"), "openthedoor.Main", "--ui");
            pb.redirectError(ProcessBuilder.Redirect.DISCARD).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            log(t("legacyTip"));
        } catch (IOException e) {
            log(t("legacyError"));
        }
    }

    @Override public void close() {
        timer.stop();
        analyzer.close();
        listener.close();
    }
}
