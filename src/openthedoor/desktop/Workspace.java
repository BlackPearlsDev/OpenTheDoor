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
import openthedoor.storage.*;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

import static openthedoor.desktop.Controls.*;

final class Workspace implements AutoCloseable {
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");
    final Stage stage;
    final DesktopLayout layout;
    final ServerPane servers;
    final LabPane lab=new LabPane(this);
    final InspectorPane inspector=new InspectorPane(this);
    private final SplitPane mainSplit=new SplitPane();
    private final Button toggleLog = button("",this::toggleConsole,"link");
    private final VBox logs = new VBox();
    private boolean collapsed, expert;
    final GuidedPane guide = new GuidedPane(this);
    final AnalyzerPane analyzer = new AnalyzerPane(this);
    final ListenerPane listener = new ListenerPane(this);
    final DiscoveryPane discovery = new DiscoveryPane(this);
    final NetworkPane network = new NetworkPane(this);
    final ProjectsPane projects = new ProjectsPane(this);
    private final ExecutorService io = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().name("openthedoor-workspace").factory());
    private volatile ProjectStore store;
    private volatile Project project;
    private boolean switching;
    private volatile boolean closed;
    private int operations;
    private final Label busy = new Label();
    private final Button active = button("", () -> menu("projects"), "compact", "project-name");
    private final Button share = button("", () -> projects.codex(), "compact");
    private final Label warning = label("", "warning");
    private VBox overviewStats;
    private final Preferences preferences;
    private final BorderPane root = new BorderPane();
    final SaveProgress saving = new SaveProgress(this, root);
    private final BorderPane main = new BorderPane();
    private final TextArea console = new TextArea();
    private final TextArea simpleLog = new TextArea();
    private TextArea displayedLog;
    void message(String text){
        if(simpleLog.getLength()>12000)simpleLog.deleteText(0,3000);
        simpleLog.appendText(LocalTime.now().format(CLOCK)+"    "+text+"\n");
    }
    private final Image icon = new Image(getClass().getResource("/openthedoor/ui/app-icon.png").toExternalForm());
    private int refreshTicks;
    private final Timeline timer = new Timeline(new KeyFrame(Duration.seconds(1), e -> tick()));

    private void tick() {
        listener.refresh();
        network.refresh();
        discovery.refresh();
        inspector.refresh();
        servers.tools.tick();
        if (!switching && project!=null) guide.tick();
        if (++refreshTicks % 3 == 0 && !switching && (listener.busy() || network.active()) && operations == 0) refreshOverview();
    }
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
        servers=new ServerPane(this);
        layout=new DesktopLayout(preferences,io,()->log(t("prefError")));
        expert=layout.flag("expert",false);
        collapsed=layout.flag("consoleHidden",false);
    }

    void show() {
        var bounds = Screen.getPrimary().getVisualBounds();
        stage.setTitle("OpenTheDoor  /  " + Workbench.VERSION);
        stage.getIcons().add(icon);
        stage.setMinWidth(Math.min(920, bounds.getWidth()));
        stage.setMinHeight(Math.min(640, bounds.getHeight()));
        var scene = new Scene(root, Math.min(1220, bounds.getWidth() - 24), Math.min(845, bounds.getHeight() - 66));
        scene.getStylesheets().add(getClass().getResource("workspace.css").toExternalForm());
        stage.setScene(scene);
        stage.setOnCloseRequest(event -> {
            if (closed || !servers.discard()) { event.consume(); return; }
            if (listener.busy() || network.active() || discovery.active()) {
                event.consume();
                saving.closing();
                shutdown(true);
            }
        });
        console.setEditable(false);
        console.setWrapText(true);
        console.setId("console");
        console.setMinHeight(26);
        console.getStyleClass().add("console");
        clear.getStyleClass().add("link");
        simpleLog.setId("simple-console");
        simpleLog.setEditable(false);
        simpleLog.setWrapText(true);
        simpleLog.setMinHeight(26);
        simpleLog.getStyleClass().add("console");
        VBox.setVgrow(simpleLog,Priority.ALWAYS);
        clear.setOnAction(e -> displayedLog.clear());
        activity.getStyleClass().add("eyebrow");
        busy.getStyleClass().add("muted");
        toggleLog.setId("toggleConsole");
        var tools = row(10, activity, busy, space(), clear, toggleLog);
        tools.setPadding(new Insets(2, 16, 0, 24));
        logs.getChildren().setAll(tools, console, simpleLog);
        logs.getStyleClass().add("logs");
        VBox.setVgrow(console, Priority.ALWAYS);
        main.setPadding(new Insets(22, 26, 22, 26));
        main.setMinHeight(400);
        mainSplit.getItems().setAll(main, logs);
        mainSplit.setId("workspaceSplit");
        mainSplit.setOrientation(Orientation.VERTICAL);
        mainSplit.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_RELEASED,e->{
            if (!collapsed && e.getTarget() instanceof Node n && n.getStyleClass().contains("split-pane-divider")
                    && n.getParent()==mainSplit) layout.put("console",mainSplit.getDividerPositions()[0]);
        });
        root.setCenter(mainSplit);
        active.setId("activeProject");
        active.setMinWidth(0);
        active.setMaxWidth(270);
        share.setId("codex");
        switching = true;
        rebuild();
        stage.show();
        timer.setCycleCount(Timeline.INDEFINITE);
        timer.play();
        log(t("ready"));
        if (!preferences.readable()) log(t("prefError"));
        env = null;
        openFolder(preferences.workspace(), true);
    }

    private void toggleConsole() {
        collapsed=!collapsed;
        layout.put("consoleHidden",collapsed);
        consoleStyle();
    }

    private void consoleStyle() {
        toggleLog.setText(onGuide() && guide.single()?guide.simple.t(collapsed?"expand":"collapse"):t(collapsed?"showConsole":"hideConsole"));
        var area=onGuide() && guide.single()?simpleLog:console;
        if(displayedLog!=area){
            displayedLog=area;
            var other=area==simpleLog?console:simpleLog;
            other.setVisible(false);
            other.setManaged(false);
            clear.disableProperty().unbind();
            clear.disableProperty().bind(area.textProperty().isEmpty());
        }
        area.setVisible(!collapsed);
        area.setManaged(!collapsed);
        logs.setMinHeight(collapsed ? 32 : 72);
        logs.setMaxHeight(collapsed ? 32 : Double.MAX_VALUE);
        mainSplit.setDividerPositions(collapsed ? 1 : layout.dimension("console",.86,.22,.97));
    }

    Project project() { return project; }
    ProjectStore store() { return store; }
    boolean discoveryVisible() { return expert && page.equals("discovery") && !switching && !closed; }
    boolean networkVisible() { return expert && page.equals("listener") && !switching; }
    boolean idle() { return !switching && !analyzer.busy() && !listener.busy() && !network.active() && !discovery.active() && operations == 0; }
    boolean canSwitch() {
        if (!idle()) {
            log(t("finishWork"));
            return false;
        }
        return true;
    }

    <T> void async(Callable<T> operation, Consumer<T> success) {
        async(operation, success, () -> {});
    }

    <T> void async(Callable<T> operation, Consumer<T> success, Runnable failure) {
        if (closed) return;
        operations++;
        busy.setText(t("workingLocal"));
        io.execute(() -> {
            try {
                var result = operation.call();
                Platform.runLater(() -> {
                    if (closed) return;
                    if (--operations == 0) busy.setText("");
                    success.accept(result);
                });
            } catch (Exception | LinkageError error) {
                Platform.runLater(() -> {
                    if (closed) return;
                    if (--operations == 0) busy.setText("");
                    log(t("operationError") + " (" + error.getClass().getSimpleName() + ")");
                    failure.run();
                });
            }
        });
    }

    private record Opened(ProjectStore store, Project project, LocalChecks.Environment env) {}

    private void openFolder(Path path, boolean initial) {
        String fallback = t("defaultProject");
        String preferred = preferences.lastProject(path);
        ProjectStore prior = store;
        async(() -> {
            var next = new ProjectStore(path);
            try {
                var available = next.list().stream().filter(p -> !p.archived()).toList();
                var selected = available.stream().filter(p -> p.id().equals(preferred)).findFirst()
                        .orElseGet(() -> available.isEmpty() ? next.create(fallback,"") : available.getFirst());
                var opened = new Opened(next, selected, LocalChecks.environment());
                if (closed) next.close();
                return opened;
            } catch (Exception e) {
                next.close();
                throw e;
            }
        }, opened -> {
            store = opened.store();
            env = opened.env();
            if (prior != null) prior.close();
            activate(opened.project(), initial ? "overview" : "projects");
            if (store.unavailableProjects() > 0) log(t("unreadableProjects") + " " + store.unavailableProjects());
        }, () -> {
            switching = false;
            log(t("folderUnavailable"));
            render();
        });
    }

    void chooseWorkspace(Path path) {
        if (!canSwitch() || !servers.discard()) return;
        Path folder = path.toAbsolutePath().normalize();
        if (store != null && folder.equals(store.root())) return;
        String launcher = System.getProperty("jpackage.app-path");
        if ((launcher != null && folder.startsWith(Path.of(launcher).getParent()))
                || folder.startsWith(Path.of("target").toAbsolutePath())
                || folder.startsWith(Path.of("build").toAbsolutePath())
                || (store != null && folder.startsWith(store.root().resolve("projects")))) {
            log(t("unsafeFolder"));
            return;
        }
        switching = true;
        render();
        openFolder(folder,false);
    }

    void select(Callable<Project> operation) {
        if (!canSwitch() || !servers.discard()) return;
        switching = true;
        render();
        async(operation, p -> activate(p,"projects"), () -> {
            switching = false;
            render();
        });
    }

    void setProjectDetails(Project updated) {
        project = updated;
        active.setText(updated.name());
        active.setTooltip(new Tooltip(t("projects") + "  /  " + updated.name()));
    }

    private void activate(Project selected, String destination) {
        if (project == null || !project.database().equals(selected.database())) {
            analyzer.reset();
            console.clear();
            simpleLog.clear();
        }
        setProjectDetails(selected);
        listener.onProjectChanged();
        network.activate();
        discovery.activate();
        inspector.reset();
        lab.reset();
        servers.reset();
        switching = false;
        if (!preferences.remember(store.root(),selected.id())) log(t("prefError"));
        log(t("activeProject") + "   " + selected.name());
        guide.activate();
        move(easy() ? "overview" : destination);
    }

    String t(String key) { return messages.getString(key); }
    String translated(String prefix, String code) {
        return messages.containsKey(prefix + code) ? t(prefix + code) : code;
    }
    boolean french() { return preferences.french(); }

    void inspect(long runId, String value) {
        analyzer.open(runId, value);
    }

    void refreshAnalysis() {
        // A background scan must not rebuild another page while the user is writing a note.
        if (!closed && (page.equals("analysis") || page.equals("overview"))) render();
    }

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
        brand.setPadding(new Insets(6, 0, 18, 3));
        var nav = new VBox(3, brand, label(t("workspace"), "eyebrow"));
        nav.getStyleClass().add("sidebar");
        var shortWindow=root.heightProperty().lessThan(680);
        nav.spacingProperty().bind(javafx.beans.binding.Bindings.when(shortWindow).then(0).otherwise(3));
        nav.setPrefWidth(218);
        nav.setMinWidth(218);
        navigation.clear();
        for (String id : List.of("overview", "projects", "analysis", "endpoints", "investigation",
                "comparison", "listener", "discovery", "inspector", "lab", "servers", "sessions", "doctor")) {
            Button b = navButton(id, () -> menu(id));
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
        var version=label("v" + Workbench.VERSION + "   /   Black Pearl", "version");
        version.visibleProperty().bind(shortWindow.not());
        version.managedProperty().bind(version.visibleProperty());
        var bottom = new VBox(14, row(6, language, theme), version);
        bottom.setPadding(new Insets(10, 0, 6, 2));
        nav.getChildren().addAll(filler, legacy, new Separator(), bottom);
        root.setLeft(nav);
        consoleStyle();
        clear.setText(t("clear"));
        share.setText(t("codex"));
        activity.setText(t("activity"));
        move(page);
    }

    private Button navButton(String id, Runnable action) {
        Button b = button(t(id), action, "nav");
        b.setId("nav-" + id);
        b.setGraphic(icon(id));
        b.setMaxWidth(Double.MAX_VALUE);
        b.setAlignment(Pos.CENTER_LEFT);
        return b;
    }

    boolean easy() { return !expert; }
    boolean analysisPage() { return page.equals("analysis"); }
    boolean onGuide() { return easy() && (page.equals("overview") || page.equals("analysis")); }
    void goEasy(String id) { mode(false); menu(id); }
    void expert(String id) { mode(true); move(id); }
    private void mode(boolean value) {
        expert=value;
        layout.put("expert",value);
    }
    private void switchView() {
        mode(!expert);
        if(!expert && guide.single())guide.simple.refreshProfiles();
        if (!expert && guide.single() && (guide.hasSource() || guide.active())) guided();
        else if (!expert && guide.hasSource() && page.equals("inspector")) guide.dashboard();
        else {
            if(easy() && page.equals("analysis"))guide.fromExpert(analyzer.result());
            move(page);
        }
    }
    private void menu(String id) {
        if (easy()) guide.selected(id);
        move(id);
    }
    // Deep links address controls of a particular expert tool. The explicit mode choice
    // remains unchanged on disk until the user actually switches mode.
    void navigate(String id) {
        expert=true;
        move(id);
    }
    void guided() {
        expert=false;
        move("overview");
    }
    private void move(String id) {
        if(!onGuide() || !id.equals("overview") && !id.equals("analysis"))guide.simple.cancelIntent();
        if (page.equals("inspector")) inspector.deactivate();
        if(page.equals("lab")) lab.deactivate(!id.equals("lab"));
        page = id;
        navigation.forEach((name, btn) -> {
            btn.getStyleClass().remove("selected");
            if (id.equals(name)) btn.getStyleClass().add("selected");
        });
        render();
    }

    void render() {
        if (closed) return;
        boolean ready = !switching && project != null;
        navigation.values().forEach(b -> b.setDisable(!ready));
        active.setDisable(!ready);
        share.setDisable(!ready);
        String hint = page.equals("analysis") && analyzer.hasResults() ? "resultsHint" : page + "Hint";
        var heading = label(t(page), "title");
        if (page.equals("listener") || page.equals("discovery") || page.equals("inspector") || page.equals("lab") || page.equals("servers")) {
            heading.styleProperty().bind(javafx.beans.binding.Bindings.when(main.widthProperty().lessThan(840))
                    .then("-fx-font-size: 19px;").otherwise(""));
            heading.setMinWidth(Region.USE_PREF_SIZE);
        }
        var mode=button(guide.t(expert?"simple":"expert"), this::switchView,"compact");
        mode.setId("guide-mode");
        mode.setTooltip(new Tooltip(guide.t(expert?"simpleHelp":"expertHelp")));
        String guideLabel=guide.t(guide.active()?"live":"return");
        var back=button(guide.single()?guide.simple.t("back"):guideLabel,guide::resume,"compact","project-name");
        back.setId("guide-return");
        boolean simple=onGuide() && guide.single();
        if((displayedLog==simpleLog)!=simple)consoleStyle();
        activity.setText(simple?guide.simple.t("console"):t("activity"));
        var tools=row(9,heading,space());
        if(ready && onGuide()){
            if(simple) tools.getChildren().add(guide.simple.sessions());
            var toggle=button(guide.simple.t(simple?"tutorial":"back"),guide::toggleTutorial,"link","compact");
            toggle.setId("simple-tutorial");
            toggle.setDisable(guide.active() || analyzer.busy());
            toggle.visibleProperty().bind(main.widthProperty().greaterThan(820));
            toggle.managedProperty().bind(toggle.visibleProperty());
            tools.getChildren().add(toggle);
        }
        if (ready && !onGuide() && (guide.active() || expert && guide.hasSource())) tools.getChildren().add(back);
        tools.getChildren().add(active);
        if (expert) {
            var compact=main.widthProperty().lessThan(890);
            if(tools.getChildren().contains(back)){
                badge.visibleProperty().bind(compact.not());
                badge.managedProperty().bind(badge.visibleProperty());
            } else {
                badge.visibleProperty().unbind();
                badge.setVisible(true);
            }
            tools.getChildren().addAll(share,badge);
            badge.setMinWidth(0);
        } else tools.getStyleClass().add("guide-header");
        tools.getChildren().add(mode);
        var header = new VBox(6,tools,note(t(hint)));
        boolean inspecting=page.equals("inspector")||page.equals("lab")||page.equals("servers");
        main.setPadding(inspecting ? new Insets(13,17,10,17) : new Insets(22,26,22,26));
        if (inspecting || easy()) header.getChildren().removeLast();
        if (easy()) main.setPadding(new Insets(14,24,8,24));
        warning.setText(store != null && store.unavailableProjects() > 0 ? t("unreadableProjects") + " " + store.unavailableProjects() : "");
        if (!warning.getText().isEmpty()) header.getChildren().add(warning);
        header.setPadding(new Insets(0, 0, inspecting ? 8 : 16, 0));
        if(simple){
            heading.setText(guide.simple.t("title"));
            main.setPadding(new Insets(10,18,6,18));
            header.setPadding(new Insets(0,0,9,0));
            heading.setStyle("-fx-font-size: 22px;");
        }
        main.setTop(header);
        if (!ready) {
            main.setCenter(switching ? row(12,new ProgressIndicator(),note(t("openingWorkspace")))
                    : panel(16,note(t("folderUnavailable")), button(t("chooseWorkspace"), projects::folder)));
            return;
        }
        if (easy()) {
            main.setCenter(onGuide() ? guide.view() :
                    page.equals("investigation") && (guide.hasRun() || guide.hasSource()) ? guide.reviewPage() : new EasyPages(this).view(page));
            return;
        }
        Node content = switch (page) {
            case "projects" -> projects.view();
            case "analysis" -> analyzer.view();
            case "investigation" -> new InvestigationPane(this).view();
            case "comparison" -> new ComparisonPane(this).view();
            case "endpoints" -> new EndpointPane(this).view();
            case "sessions" -> new SessionPane(this).view();
            case "listener" -> network.view();
            case "discovery" -> discovery.view();
            case "inspector" -> inspector.view();
            case "lab" -> lab.view();
            case "servers" -> servers.view();
            case "doctor" -> new VBox(10, button(t("netManage"),network::listeners), note(t("netEmulator")),
                    listener.diagnostics(environment()));
            default -> overview();
        };
        if (page.equals("investigation") || page.equals("comparison") || page.equals("listener")
                || page.equals("discovery") || inspecting || (page.equals("analysis") && analyzer.hasResults())) {
            // Leave all controls reachable when the log divider is raised or the screen is short.
            if (!inspecting && content instanceof Region region && !page.equals("analysis") && !page.equals("listener") && !page.equals("discovery")) region.setMinHeight(page.equals("investigation") ? 440 : 395);
            var scroll = new ScrollPane(content);
            if (page.equals("analysis")) scroll.setId("analysisScroll");
            if (page.equals("listener")) scroll.setId("networkScroll");
            if (page.equals("discovery")) scroll.setId("discoveryScroll");
            if (inspecting) scroll.setId(page.equals("servers")?"sv-scroll":page.equals("lab")?"lab-scroll":"pi-scroll");
            scroll.setFitToWidth(true);
            scroll.setFitToHeight(true);
            main.setCenter(scroll);
        } else if (page.equals("sessions") || page.equals("endpoints") || page.equals("projects")) {
            main.setCenter(content);
        } else {
            var scroll = new ScrollPane(content);
            scroll.setFitToWidth(true);
            scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
            main.setCenter(scroll);
        }
        listener.refresh();
        network.refresh();
    }

    // Serialized behind outstanding reads, including during shutdown when success callbacks are suppressed.
    void release(Runnable action) { io.execute(action); }

    void status(boolean active, String text) {
        badge.getStyleClass().setAll("label", "badge", active ? "online" : "offline");
        badge.setText("●   " + text);
    }

    private Node overview() {
        var fill = new Region();
        VBox.setVgrow(fill, Priority.ALWAYS);
        var local = panel(12, row(12, icon("listener"), label(t("listener"), "section")),
                network.dashboard(), discovery.assistantButton(), fill, listener.dashboard());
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
        overviewStats = new VBox(6,note(t("workingLocal")));
        refreshOverview();
        return new VBox(14, overviewStats, analyzer.welcome(), grid);
    }

    void refreshOverview() {
        if (easy() || !"overview".equals(page) || store == null || project == null) return;
        var target = overviewStats;
        var current = project;
        var database = store;
        record Stats(ProjectStore.Summary scan, Sessions.Totals network) {}
        async(() -> new Stats(database.summary(current),new Sessions(current).totals()), stats -> {
            if (overviewStats != target || current != project) return;
            var scan = stats.scan();
            var net = stats.network();
            var metrics = row(6, metric("files",scan.artifacts()), space(), metric("endpoints",scan.endpoints()),
                    space(), metric("sessions",net.sessions()), space(), metric("networkEvents",net.events()),
                    space(), metric("storageUsed",ProjectsPane.size(scan.usedBytes())));
            metrics.getStyleClass().add("metrics");
            target.getChildren().setAll(metrics, row(8, label(t("lastAnalysis"),"muted"),
                    label(scan.lastAnalysis()==0 ? t("noneYet") : ProjectsPane.date(scan.lastAnalysis()),"mono"),
                    space(), label(t("storageReady"),"success")));
            if (net.failed()>0) target.getChildren().add(label(t("previousError") + " " + net.failed(),"warning"));
            if (net.missing()>0) target.getChildren().add(label(t("previousLoss") + " " + net.missing(),"warning"));
        }, () -> target.getChildren().setAll(label(t("storageFailure"),"warning")));
    }

    private VBox metric(String key, Object value) {
        return new VBox(3, label(String.valueOf(value),"metric"), label(t(key),"muted"));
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

    @Override public void close() { shutdown(false); }

    private void shutdown(boolean interactive) {
        if (closed) return;
        closed = true;
        timer.stop();
        layout.close();
        guide.simple.close();
        inspector.deactivate();
        lab.reset();
        servers.tools.cancelStartup();
        discovery.stopAll();
        analyzer.close();
        io.execute(() -> {
            boolean error = false;
            for (Runnable close : List.<Runnable>of(listener::closeAndAwait, servers.tools::close, network::close, discovery::close, analyzer::closeAndAwait,
                    () -> { if (store != null) store.close(); })) {
                try { close.run(); }
                catch (RuntimeException | LinkageError failure) { error = true; }
            }
            boolean failed = error;
            if (interactive) Platform.runLater(() -> saving.finished(failed));
        });
        io.shutdown();
    }
}
