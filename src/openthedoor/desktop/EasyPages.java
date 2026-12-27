package openthedoor.desktop;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.concurrent.Callable;
import java.util.function.Function;
import java.util.stream.Collectors;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TableView;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.VBox;
import openthedoor.diagnostic.LocalChecks;
import openthedoor.lab.LabCodec;
import openthedoor.lab.LabService;
import openthedoor.scenario.ScenarioEngine;
import openthedoor.scenario.ScenarioKit;
import openthedoor.storage.InspectionService;
import openthedoor.storage.Project;
import openthedoor.storage.ProjectStore;
import openthedoor.storage.Research;
import openthedoor.storage.Sessions;

import static openthedoor.desktop.GuideUi.*;
import static openthedoor.desktop.NetworkControls.column;

/** A single next action for each sidebar entry. The workspace owns the mode switch and active project. */
final class EasyPages {
    private final Workspace ui;
    private final Project project;
    private final ProjectStore store;
    private final ResourceBundle words;

    EasyPages(Workspace ui) {
        this.ui = ui;
        project = ui.project();
        store = ui.store();
        words = ResourceBundle.getBundle("openthedoor.desktop.messagesEasy",
                ui.french() ? Locale.FRENCH : Locale.ROOT);
    }

    private String t(String key) { return words.getString(key); }

    Node view(String name) {
        Node content = switch (name) {
            case "projects" -> load(store::list, this::projects);
            case "endpoints" -> load(() -> store.endpoints(project, "", "", "confidence", false, 0, 5), this::addresses);
            case "investigation" -> start(name);
            case "comparison" -> {
                var research = new Research(store, project);
                yield load(research::runs, runs -> comparison(research, runs));
            }
            case "listener" -> listener();
            case "discovery" -> discovery();
            case "inspector" -> load(new InspectionService(store, project)::sources, this::inspector);
            case "lab" -> lab();
            case "servers" -> servers();
            case "sessions" -> load(() -> new Sessions(project).list("", "", "started", true, 0, 8), this::sessions);
            case "doctor" -> doctor();
            default -> throw new IllegalArgumentException(name);
        };
        var root = page(content);
        root.setId("easy-" + name);
        return root;
    }

    private <T> VBox load(Callable<T> read, Function<T, Node> render) {
        var box = new VBox(caption(ui.t("workingLocal")));
        ui.async(read, result -> box.getChildren().setAll(render.apply(result)),
                () -> box.getChildren().setAll(warning(ui.t("explorerReadError")),
                        secondary("easy-retry", ui.t("explorerRefresh"), ui::render)));
        return box;
    }

    private Button advanced(String name) {
        return link("easy-advanced", t(name + ".expert"), () -> ui.expert(name));
    }

    private Button client() { return primary("easy-client", t("client"), ui.guide::browse); }

    private Node start(String name) {
        return empty(name, t(name + ".empty"), t(name + ".start"), client(),
                secondary("easy-demo", t("demo"), ui.guide::demo));
    }

    private Node projects(List<Project> all) {
        var picker = new ComboBox<Project>();
        picker.setId("easy-project");
        picker.setMaxWidth(Double.MAX_VALUE);
        picker.setAccessibleText(ui.t("projects"));
        picker.setConverter(NetworkControls.display(p -> p.name() + "   ·   " + ProjectsPane.date(p.modified())
                + (p.archived() ? "   ·   " + ui.t("archived") : "")));
        picker.getItems().setAll(all);
        picker.setValue(project);
        var open = primary("easy-open", t("resume"), () -> {
            var next = picker.getValue();
            if (next.id().equals(project.id())) ui.guide.resume();
            else ui.select(() -> next.archived() ? store.archive(next, false) : store.open(next.id()));
        });
        picker.valueProperty().addListener((o, previous, next) -> {
            open.setDisable(next == null);
            if (next != null) open.setText(next.id().equals(project.id()) ? t("resume")
                    : ui.t(next.archived() ? "reactivate" : "openProject"));
        });
        return card(heading(t("projects.title")), intro(t("projects.hint")), picker,
                actions(open, secondary("easy-new", ui.t("newProject"), () -> ui.projects.edit(null)), advanced("projects")));
    }

    private <T> TableView<T> table(String name, String title, List<T> rows) {
        var table = new TableView<T>();
        table.setId("easy-" + name + "-list");
        table.setAccessibleText(title);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setMinWidth(0);
        table.setPrefHeight(44 + Math.min(rows.size(), 6) * 39);
        table.getItems().setAll(rows);
        table.getSelectionModel().selectFirst();
        return table;
    }

    private Node addresses(List<ProjectStore.Endpoint> rows) {
        if (rows.isEmpty()) return start("endpoints");
        var table = table("addresses", t("addresses.title"), rows);
        column(table, ui.t("value"), 420, e -> GuidedPane.clean(e.value()));
        column(table, t("addresses.role"), 190, e -> ui.translated("endpointClass.", e.category()));
        column(table, t("addresses.port"), 140, e -> e.port() == null ? "—" : e.port().toString());
        var current = table.getSelectionModel().selectedItemProperty();
        var address = text("");
        address.textProperty().bind(current.map(e -> GuidedPane.clean(e.value()) + "   ·   "
                + ("UNKNOWN".equals(e.transport()) ? ui.guide.t("unknown") : e.transport())));
        return new VBox(12, heading(t("addresses.title")), intro(t("addresses.hint")),
                actions(ui.guide.hasRun() ? primary("easy-plan", t("plan"), ui.guide::plan) : client(), advanced("endpoints")),
                table, address);
    }

    private Node comparison(Research research, List<Research.Summary> runs) {
        if (runs.size() < 2) return empty("comparison", t("comparison.empty"),
                t(runs.isEmpty() ? "comparison.first" : "comparison.next"), client());
        var a = ResearchControls.history(ui, "easy-before", "before");
        var b = ResearchControls.history(ui, "easy-after", "after");
        a.getItems().setAll(runs);
        b.getItems().setAll(runs);
        a.getSelectionModel().select(1);
        b.getSelectionModel().selectFirst();
        var result = new VBox(10);
        var go = primary("easy-compare", ui.t("compare"), () -> {
            long left = a.getValue().id(), right = b.getValue().id();
            result.getChildren().setAll(load(() -> research.compare(left, right).stream()
                    .collect(Collectors.groupingBy(Research.Change::state, Collectors.counting())), totals -> {
                var summary = new VBox(6, section(t("comparison.result")));
                for (String code : List.of("ADDED", "REMOVED", "CHANGED", "SAME"))
                    summary.getChildren().add(fact(ui.t("diff." + code), Long.toString(totals.getOrDefault(code, 0L))));
                return summary;
            }));
        });
        go.disableProperty().bind(a.valueProperty().isEqualTo(b.valueProperty()));
        Runnable changed = () -> {
            result.getChildren().clear();
            if (go.isDisabled()) result.getChildren().add(warning(t("comparison.same")));
        };
        a.setOnAction(e -> changed.run());
        b.setOnAction(e -> changed.run());
        return new VBox(14, heading(t("comparison.title")), NetworkControls.labeled(ui.t("before"), a),
                NetworkControls.labeled(ui.t("after"), b), actions(go, advanced("comparison")), result);
    }

    private Node listener() {
        if (ui.guide.active()) return live();
        if (ui.listener.busy() || ui.network.active())
            return empty("listener", t("listener.busy"), t("listener.live"),
                    primary("easy-monitor", t("listener.expert"), () -> ui.expert("listener")),
                    secondary("easy-diagnose", t("diagnose"), ui.guide::diagnose));
        var test = primary("guide-local", t("listener.test"), ui.guide::localTest);
        return new VBox(16, empty("listener", t("listener.title"), t("listener.hint"), test, advanced("listener")),
                section(t("listener.existing")), caption(t("listener.other")),
                actions(ui.guide.hasRun() ? secondary("easy-plan", t("plan"), ui.guide::plan)
                        : secondary("easy-client", t("client"), ui.guide::browse)));
    }

    private Node discovery() {
        if (ui.guide.active()) return live();
        if (ui.discovery.active()) return empty("discovery", t("discovery.busy"), t("discovery.live"),
                primary("easy-monitor", t("discovery.expert"), () -> ui.expert("discovery")));
        var read = primary("easy-import", t("import"), ui.guide::importCapture);
        return new VBox(16, empty("discovery", t("discovery.title"), t("discovery.hint"), read, advanced("discovery")),
                section(t("discovery.existing")), caption(t("discovery.other")),
                actions(ui.guide.hasRun() ? secondary("easy-plan", t("plan"), ui.guide::plan)
                        : secondary("easy-client", t("client"), ui.guide::browse)));
    }

    private Node inspector(List<InspectionService.Listing> sources) {
        if (sources.isEmpty()) return empty("inspector", t("inspector.empty"), t("inspector.start"),
                ui.guide.hasRun() ? primary("easy-plan", t("plan"), ui.guide::plan) : client(),
                secondary("easy-import", t("import"), ui.guide::importCapture),
                link("easy-demo", t("demo"), ui.guide::demo));
        var picker = new ComboBox<InspectionService.Listing>();
        picker.setId("easy-recording");
        picker.setMaxWidth(Double.MAX_VALUE);
        picker.setAccessibleText(t("inspector.title"));
        picker.setConverter(NetworkControls.display(s -> t(s.source().capture() ? "capture" : "local")
                + "   ·   " + s.title() + "   ·   " + t("records") + " " + s.count()));
        picker.getItems().setAll(sources);
        picker.setValue(sources.stream().filter(s -> s.count() > 0).findFirst().orElse(sources.getFirst()));
        var preview = new VBox(10);
        var service = new InspectionService(store, project);
        Runnable refresh = () -> {
            var source = picker.getValue().source();
            preview.getChildren().setAll(load(() -> service.page(source, 0, 0, 5), this::events));
        };
        picker.setOnAction(e -> refresh.run());
        refresh.run();
        return new VBox(12, heading(t("inspector.title")), picker, preview);
    }

    private Node events(List<InspectionService.Entry> rows) {
        if (rows.isEmpty()) return new VBox(12, intro(t("inspector.none")),
                actions(primary("easy-reload", ui.t("explorerRefresh"), ui::render), advanced("inspector")));
        var table = table("events", t("inspector.hint"), rows);
        var labels = new InspectorText(ui);
        column(table, labels.t("number"), 65, InspectionService.Entry::seq);
        column(table, ui.t("sessionDate"), 240, e -> DiscoveryDetails.date(e.at()));
        column(table, labels.t("transport"), 135, e -> labels.t(e.transport()));
        column(table, t("inspector.size"), 140, InspectionService.Entry::size);
        var selected = table.getSelectionModel().selectedItemProperty();
        var open = primary("easy-inspect", t("inspect"), () -> {
            var item = selected.get();
            if (item.source().capture()) ui.inspector.capture(item.source().id(), 0, item.seq());
            else ui.inspector.listener(item.source().id(), 0, item.seq());
        });
        openWithKeyboard(table, open);
        return new VBox(12, intro(t("inspector.hint")), table,
                actions(open, secondary("easy-reload", ui.t("explorerRefresh"), ui::render), advanced("inspector")));
    }

    private Node sessions(Sessions.Page<Sessions.Summary> recent) {
        if (recent.rows().isEmpty()) return empty("sessions", t("sessions.empty"), t("sessions.start"),
                primary("easy-listener", t("sessions.listen"), () -> ui.goEasy("listener")),
                secondary("easy-history", t("recordings"), () -> ui.goEasy("inspector")));
        var table = table("history", t("sessions.title"), recent.rows());
        column(table, ui.t("sessionName"), 300, s -> s.name().isBlank() ? s.mode() : s.name());
        column(table, ui.t("sessionDate"), 185, s -> ProjectsPane.date(s.started()));
        column(table, ui.t("sessionState"), 135, s -> ui.translated("sessionState.", s.status()));
        column(table, ui.t("sessionWritten"), 115, Sessions.Summary::recorded);
        var selected = table.getSelectionModel().selectedItemProperty();
        var open = primary("easy-open-session", t("inspect"), () -> ui.inspector.listener(selected.get().id(), 0, 0));
        openWithKeyboard(table, open);
        return new VBox(12, heading(t("sessions.title")), intro(t("sessions.hint")),
                actions(open, secondary("easy-reload", ui.t("explorerRefresh"), ui::render), advanced("sessions")), table);
    }

    private void openWithKeyboard(TableView<?> table, Button open) {
        open.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());
        table.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER && !open.isDisabled()) {
                event.consume();
                open.fire();
            }
        });
    }

    private Node live() {
        return empty("listener", t("live.title"), t("live.hint"), primary("easy-live", t("live.resume"), ui.guide::resume),
                secondary("easy-diagnose", t("diagnose"), ui.guide::diagnose));
    }

    private Node doctor() {
        if (ui.guide.hasSource() || ui.guide.active())
            return empty("doctor", t("doctor.title"), t("doctor.hint"),
                    primary("easy-diagnose", t("diagnose"), ui.guide::diagnose), advanced("doctor"));
        return load(LocalChecks::environment, environment -> card(heading(t("doctor.files")), intro(t("doctor.local")),
                fact(t("doctor.passive"), t(environment.npcap() ? "doctor.present" : "doctor.missing")),
                fact(t("doctor.android"), t(environment.adb() ? "doctor.present" : "doctor.missing")),
                caption(t("doctor.limits")), actions(ui.guide.hasRun()
                        ? primary("easy-plan", t("plan"), ui.guide::plan) : client(), advanced("doctor"))));
    }

    // Exercise the same offline codecs and interpreter as the editors without touching their drafts.
    private Node lab() {
        var result = new VBox(10);
        var run = primary("easy-decode", t("lab.decode"), () -> result.getChildren().setAll(load(() -> {
            var sample = LabService.fixtures().getFirst();
            var data = sample.fixture();
            var trial = LabService.decode(LabService.demo(), "", sample.direction(), data, sample.integrity(), () -> false);
            if (!trial.status().equals("SUCCESS")) throw new IllegalStateException(trial.status());
            var fields = LabCodec.values(trial.messages().getFirst().decoded());
            return List.of(fields.get("name"), fields.get("level"), HexFormat.ofDelimiter(" ").formatHex(data));
        }, values -> card(section(t("lab.result")), fact(t("lab.name"), values.get(0)), fact(t("lab.level"), values.get(1)),
                fact(t("lab.source"), values.get(2)), caption(t("lab.limits"))))));
        return new VBox(16, heading(t("lab.title")), intro(t("lab.hint")), actions(run, advanced("lab"),
                link("easy-recordings", t("recordings"), () -> ui.goEasy("inspector"))), result);
    }

    private Node servers() {
        var result = new VBox(10);
        var run = primary("easy-simulate", t("servers.simulate"), () -> result.getChildren().setAll(load(() -> {
            var template = ScenarioKit.template("PING_PONG");
            var input = template.tests().getFirst().events().getFirst();
            var output = ScenarioEngine.compile(template).session().run(input, () -> false);
            if (output.replies().size() != 1) throw new IllegalStateException(output.status());
            return List.of(new String(input.body(), StandardCharsets.UTF_8).strip(),
                    new String(output.replies().getFirst().body(), StandardCharsets.UTF_8).strip());
        }, values -> card(section(t("servers.result")), fact(t("servers.request"), values.get(0)),
                fact(t("servers.reply"), values.get(1)), caption(t("servers.limits"))))));
        return new VBox(16, heading(t("servers.title")), intro(t("servers.hint")),
                actions(run, advanced("servers"), link("easy-listener", t("sessions.listen"), () -> ui.goEasy("listener"))), result);
    }
}
