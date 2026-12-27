package openthedoor.desktop;

import java.nio.file.Path;
import java.util.*;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.*;
import openthedoor.discovery.CaptureService;
import openthedoor.discovery.Discovery.*;
import openthedoor.storage.CaptureJob;

import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.NetworkControls.*;

/** Keeps capture jobs alive across navigation. Only immutable snapshots cross onto the FX thread. */
final class DiscoveryPane {
    final Workspace ui;
    private static final ResourceBundle EN = bundle(Locale.ROOT), FR = bundle(Locale.FRENCH);
    private final List<CaptureJob> jobs = new ArrayList<>(2);
    private CaptureService service;
    private Screen screen;
    private String selected;
    private View view;
    private Filter filter;
    private long revision;

    DiscoveryPane(Workspace ui) { this.ui = ui; }

    private static ResourceBundle bundle(Locale locale) {
        return ResourceBundle.getBundle("openthedoor.desktop.messagesDiscovery", locale,
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
    }

    String t(String key) {
        var b = ui.french() ? FR : EN;
        return b.containsKey(key) ? b.getString(key) : key;
    }

    Button control(String key, Runnable action, String... classes) {
        var b = button(t(key), action, classes);
        b.getStyleClass().add("compact");
        b.setId("dc-" + key);
        return b;
    }

    void activate() {
        var old = service;
        if (old != null) ui.async(() -> { old.close(); return true; }, ok -> {});
        service = new CaptureService(ui.store(), ui.project());
        jobs.clear();
        selected = null;
        view = View.FLOWS;
        filter = Filter.all();
        screen = null;
    }

    CaptureService service() { return service; }
    boolean active() { return service != null && service.active(); }
    void stopAll() { if (service != null) service.stopAll(); }
    void close() { if (service != null) service.close(); }

    SaveProgress.Counts counts() {
        var result = SaveProgress.Counts.EMPTY;
        for (var job : jobs) {
            var p = job.progress();
            result = result.plus(new SaveProgress.Counts(p.pending(), p.stored(),
                    p.state().equals("ERROR") || p.incomplete() + p.rejected() > 0));
        }
        return result;
    }

    Button assistantButton() {
        return control("assistant", () -> {
            if (!ui.discoveryVisible()) ui.navigate("discovery");
            DiscoveryAssistant.open(ui, this::choose, this::live, this::demo);
        });
    }

    Button importButton() { return control("import", this::choose, "primary"); }

    Button matchesButton(LongSupplier endpoint) {
        return control("matches", () -> {
            view = View.CORRELATIONS;
            filter = new Filter("", 0, 0, endpoint.getAsLong(), 0);
            ui.navigate("discovery");
        });
    }

    private void choose() { new DiscoveryDialogs(this).choose(); }
    private void live() { new DiscoveryDialogs(this).live(); }
    private void demo() { start(service::demo); }
    void file(Path file, boolean copy) { start(() -> service.file(file, copy)); }

    void start(Supplier<CaptureJob> action) {
        CaptureJob job;
        try { job = action.get(); }
        catch (IllegalStateException | IllegalArgumentException e) { ui.log(t("busy")); return; }
        track(job);
        ui.navigate("discovery");
        refresh();
    }
    void track(CaptureJob job) {
        jobs.add(job);
        selected = job.progress().id();
        view = View.FLOWS;
        filter = Filter.all();
    }

    private boolean showing(Screen target) { return ui.discoveryVisible() && screen == target; }

    void refresh() {
        if (jobs.isEmpty()) return;
        boolean changed = jobs.removeIf(job -> {
            var p = job.progress();
            if (p.active()) return false;
            if (screen != null && p.state().equals("ERROR"))
                screen.failure = t(p.source()) + "   ·   " + t(p.state()) + "   ·   " + t(p.issue());
            ui.log(t(p.source()) + "   ·   " + t(p.state()) + "   ·   " + t("stored") + "  " + p.stored()
                    + (p.issue().isEmpty() ? "" : "   ·   " + t(p.issue())));
            return true;
        });
        if (active()) ui.status(true, t("observing"));
        if (screen == null || !showing(screen)) return;
        if (changed) screen.reload();
        else if (!screen.history.isShowing() && !screen.loading
                && (screen.history.getValue() == null || ++screen.ticks % 3 == 0)) screen.reload(false);
        screen.update();
        if (!changed && screen.tracking() && !screen.paused.isSelected()) screen.browser.tick();
    }

    Node view() {
        screen = new Screen();
        return screen.build();
    }

    private final class Screen {
        private final ComboBox<Summary> history = new ComboBox<>();
        private final Button doImport = importButton(), demo = control("demo", DiscoveryPane.this::demo),
                live = control("live", DiscoveryPane.this::live);
        private final ToggleButton paused = new ToggleButton(t("pause"));
        private final Button stopFile = control("stopFile", () -> service.fileJob().stop(), "danger");
        private final Button stopLive = control("stopLive", () -> service.liveJob().stop(), "danger");
        private final Button resume = control("resume", this::resume);
        private final Button export = control("export", () -> new DiscoveryDialogs(DiscoveryPane.this).export(history.getValue()));
        private final Button remove = control("delete", this::remove, "danger");
        private final Label status = note(""), stats = note(""), warning = note(""), metadata = note("");
        private final ProgressBar progress = new ProgressBar();
        private final TitledPane details = new TitledPane(t("details"), metadata);
        private final DiscoveryBrowser browser = new DiscoveryBrowser(DiscoveryPane.this,
                (v, f) -> { view = v; filter = f; });
        private boolean rebuilding, loading;
        private long ticks;
        private String loaded = "", failure = "";

        Node build() {
            var actions = actions(assistantButton(), doImport, live, demo, control("tools", () ->
                            DiscoveryTools.open(ui, history.getValue(), DiscoveryPane.this::choose, DiscoveryPane.this::live)),
                    stopFile, stopLive);
            history.setId("dc-history");
            history.setConverter(display(s -> ExplorerControls.date(s.progress().started()) + "   ·   "
                    + t(s.progress().source()) + "   ·   " + s.name() + "   ·   " + t(s.progress().state())));
            history.setPromptText(t("historyEmpty"));
            history.setAccessibleText(t("history"));
            history.setMaxWidth(Double.MAX_VALUE);
            history.setMinWidth(130);
            HBox.setHgrow(history, Priority.ALWAYS);
            history.setOnAction(e -> {
                if (rebuilding || history.getValue() == null) return;
                String id = history.getValue().progress().id();
                if (id.equals(selected)) return;
                selected = id;
                failure = "";
                filter = view == View.CORRELATIONS && filter.endpoint() > 0 ? filter : Filter.all();
                paused.setSelected(false);
                reload();
            });
            var caption = label(t("history"), "muted");
            caption.setMinWidth(Region.USE_PREF_SIZE);
            var list = row(8, caption, history, control("reload", this::reload),
                    resume, export, remove);
            status.setId("dc-status");
            stats.setId("dc-stats");
            warning.getStyleClass().add("warning");
            progress.setId("dc-progress");
            progress.setMaxWidth(Double.MAX_VALUE);
            progress.setPrefHeight(6);
            paused.setId("dc-pause");
            paused.getStyleClass().add("compact");
            paused.setOnAction(e -> { update(); if (!paused.isSelected()) browser.reload(); });
            paused.setTooltip(new Tooltip(t("pauseHint")));
            details.setAnimated(false);
            details.setExpanded(false);
            details.setId("dc-details");
            var figures = new VBox(4, row(8, status, space(), paused), stats, warning, progress);
            figures.getStyleClass().add("metrics");
            var content = new VBox(8, actions, list, figures, details, browser.build());
            content.setId("dc-screen");
            content.setOnDragOver(e -> {
                if (e.getDragboard().hasFiles() && e.getDragboard().getFiles().size() == 1)
                    e.acceptTransferModes(TransferMode.COPY);
                e.consume();
            });
            content.setOnDragDropped(e -> {
                var files = e.getDragboard().getFiles();
                boolean ok = files != null && files.size() == 1;
                e.setDropCompleted(ok);
                e.consume();
                if (ok) {
                    var path = files.getFirst().toPath();
                    javafx.application.Platform.runLater(() -> {
                        if (showing(this)) new DiscoveryDialogs(DiscoveryPane.this).authorize(path);
                    });
                }
            });
            update();
            reload();
            return content;
        }

        private boolean busy(CaptureJob job) { return job != null && job.progress().active(); }

        private Progress current() {
            for (var job : jobs) {
                var p = job.progress();
                if (p.id().equals(selected)) return p;
            }
            return history.getValue() == null ? null : history.getValue().progress();
        }

        private boolean tracking() {
            var p = current();
            return p != null && (p.active() || p.state().equals("ACTIVE"));
        }

        private void reload() { reload(true); }

        private void reload(boolean refreshTable) {
            long request = ++revision;
            loading = true;
            var data = service.data();
            ui.async(data::history, entries -> {
                if (!showing(this) || revision != request) return;
                loading = false;
                var entry = entries.stream().filter(s -> s.progress().id().equals(selected)).findFirst().orElse(null);
                if (entry == null && !entries.isEmpty() && jobs.stream().noneMatch(j -> j.progress().id().equals(selected)))
                    entry = entries.getFirst();
                rebuilding = true;
                history.getItems().setAll(entries);
                history.setValue(entry);
                rebuilding = false;
                if (entry != null) selected = entry.progress().id();
                String key = entry == null ? null : selected;
                if (!Objects.equals(loaded, key)) {
                    loaded = key;
                    browser.mask(entry != null && !entry.progress().source().equals("DEMO"));
                    browser.open(key, view, filter);
                } else if (refreshTable && !paused.isSelected()) browser.reload();
                update();
            }, () -> { if (revision == request) loading = false; });
        }

        private void update() {
            live.setDisable(busy(service.liveJob()));
            demo.setDisable(busy(service.fileJob()));
            doImport.setDisable(busy(service.fileJob()));
            visible(stopLive, busy(service.liveJob()));
            visible(stopFile, busy(service.fileJob()));
            var entry = history.getValue();
            var p = current();
            boolean locked = entry == null || tracking();
            visible(resume, !locked && entry.resumable() && !busy(service.fileJob()));
            export.setDisable(locked);
            remove.setDisable(locked);
            paused.setDisable(p == null);
            paused.setText(t(paused.isSelected() ? "unpause" : "pause"));
            visible(progress, p != null && p.active());
            details.setDisable(p == null);
            if (p == null) {
                status.setText(t("empty"));
                stats.setText(t("privacy"));
                warning.setText(failure);
                visible(warning, !failure.isBlank());
                metadata.setText("");
                return;
            }

            progress.setProgress(p.total() <= 0 || p.state().equals("SAVING") ? -1 : (double)p.position()/p.total());
            status.setText(t(p.source()) + "   ·   " + t(p.state()) + "   ·   " + (p.elapsed() < 1000 ? p.elapsed() + " ms" : p.elapsed()/1000 + " s") + "   ·   "
                    + t("stored") + "  " + p.stored() + "   ·   " + size(p.bytes()) + "   ·   "
                    + (p.elapsed() > 0 ? size(Math.round(p.bytes()*1000.0/p.elapsed())) + "/s" : "—"));
            stats.setText(t("flows") + "  " + p.flows() + "    ·    " + t("destinations") + "  " + p.destinations()
                    + "    ·    " + t("domains") + "  " + p.domains() + "    ·    " + t("dropped") + "  " + metric(p.dropped())
                    + "    ·    " + t("pending") + "  " + p.pending());
            var alerts = new ArrayList<String>();
            if (!failure.isBlank() && !p.state().equals("ERROR")) alerts.add(failure);
            if (!p.issue().isBlank()) alerts.add(t(p.issue()));
            if (p.rejected() + p.incomplete() + p.pressure() > 0 || p.dropped() != null && p.dropped() > 0)
                alerts.add(t("loss"));
            if (p.truncated() > 0) alerts.add(t("truncated") + "  " + p.truncated());
            if (paused.isSelected()) alerts.add(t("pauseHint"));
            warning.setText(String.join("   ·   ", alerts));
            visible(warning, !alerts.isEmpty());
            metadata.setText(new DiscoveryDetails(DiscoveryPane.this).describe(entry, p));
        }

        private void resume() {
            String id = selected;
            if (confirm(ui, t("resume"), t("resumeHint"), false)) start(() -> service.resume(id));
        }

        private void remove() {
            String id = selected;
            if (!confirm(ui, t("delete"), history.getValue().name() + "\n" + t("deleteHint"), true)) return;
            var data = service.data();
            ui.async(() -> { data.delete(id); return true; }, ok -> {
                if (!showing(this)) return;
                selected = null;
                filter = Filter.all();
                reload();
            });
        }
    }

    static void visible(Node node, boolean visible) { node.setManaged(visible); node.setVisible(visible); }
    static String size(long n) { return n < 1024 ? n + " B" : ProjectsPane.size(n); }
    String metric(Long n) { return n == null ? t("unavailable") : String.valueOf(n); }
}
