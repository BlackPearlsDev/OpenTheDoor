package openthedoor.desktop;

import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import openthedoor.discovery.decode.ExampleFrames;
import openthedoor.inspection.InvestigationPlanner;
import openthedoor.lab.LabService;
import openthedoor.network.State;
import openthedoor.network.Transport;
import openthedoor.storage.*;
import openthedoor.storage.InspectionService.Entry;

import static java.nio.charset.StandardCharsets.US_ASCII;

/** JavaFX acceptance with generated files and owned loopback only. See docs/USABILITY_TESTS.md. */
public final class GuidedJourneys {
    private static final InetAddress LOOPBACK = InetAddress.getLoopbackAddress();
    private static final byte[] MESSAGE = ("OTD-" + JourneyInputs.SECRET + "-\0\r\n").getBytes(US_ASCII);
    private static final List<String> actions = new ArrayList<>();
    private static Workspace ui;
    private static Path root;
    private static String journey;
    private static volatile InvestigationPlanner.Plan decision;
    private static int afterAnalysis;

    private static void check(boolean ok, String detail) {
        if (!ok) throw new AssertionError(journey + " " + detail);
    }

    private static <T> T fx(Callable<T> code) throws Exception {
        var task = new FutureTask<>(code);
        Platform.runLater(task);
        return task.get(20, TimeUnit.SECONDS);
    }

    private static void await(String description, BooleanSupplier ready) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        do {
            if (fx(ready::getAsBoolean)) return;
            Thread.sleep(60);
        } while (System.nanoTime() < end);
        throw new AssertionError(journey + " timed out waiting for " + description + " after " + actions);
    }

    private static Node find(String id) { return ui.stage.getScene().lookup("#" + id); }

    private static boolean visible(Node n) {
        if (n == null || n.getScene() == null) return false;
        for (Node p = n; p != null; p = p.getParent())
            if (!p.isVisible() || p.getOpacity() == 0) return false;
        return true;
    }

    private static void layout() {
        var rootNode = ui.stage.getScene().getRoot();
        rootNode.applyCss();
        rootNode.layout();
    }

    private static Node target(String id) {
        layout();
        Node n = find(id);
        check(visible(n) && !n.isDisabled(), "Cannot reach #" + id);
        var bounds = n.localToScene(n.getBoundsInLocal());
        var scene = n.getScene();
        check(bounds.getWidth() > 0 && bounds.getHeight() > 0, "Empty control #" + id);
        for (Node p = n.getParent(); p != null; p = p.getParent()) {
            if (!(p instanceof ScrollPane scroll)) continue;
            var viewport = scroll.lookup(".viewport");
            if (viewport == null) continue;
            var area = viewport.localToScene(viewport.getLayoutBounds());
            if (area.contains(bounds.getCenterX(), bounds.getCenterY())) continue;
            var content = scroll.getContent();
            double h = content.getBoundsInLocal().getHeight() - scroll.getViewportBounds().getHeight();
            if (h <= 0) continue;
            double y = content.sceneToLocal(bounds).getCenterY() - scroll.getViewportBounds().getHeight() / 2;
            scroll.setVvalue(Math.clamp(y / h, 0, 1));
            layout();
            actions.add("scroll");
            bounds = n.localToScene(n.getBoundsInLocal());
            check(area.contains(bounds.getCenterX(), bounds.getCenterY()), "Clipped #" + id);
        }
        check(bounds.getCenterY() >= 0 && bounds.getCenterY() < scene.getHeight()
                && bounds.getCenterX() >= 0 && bounds.getCenterX() < scene.getWidth(), "Offscreen #" + id);
        return n;
    }

    private static void click(String id) throws Exception {
        await(id, () -> find(id) instanceof ButtonBase b && visible(b) && !b.isDisabled());
        fx(() -> {
            var button = (ButtonBase) target(id);
            check(button.isFocusTraversable(), "Keyboard inaccessible #" + id);
            actions.add(id);
            button.fire();
            return null;
        });
    }

    private static void drop(String id, Path path) throws Exception {
        await(id, () -> visible(find(id)));
        fx(() -> {
            Node zone = target(id);
            check(JourneyInputs.drop(zone, path), "Rejected drop into #" + id);
            actions.add("drop-" + path.getFileName());
            return null;
        });
    }

    private static String text() {
        var labels = new StringBuilder();
        for (Node n : ui.stage.getScene().getRoot().lookupAll("*")) {
            if (!visible(n)) continue;
            if (n instanceof Labeled l) labels.append(l.getText()).append('\n');
            if (n instanceof TextInputControl t) labels.append(t.getText()).append('\n');
            if (n instanceof Control c && c.getTooltip() != null)
                labels.append(c.getTooltip().getText()).append('\n');
        }
        return labels.toString();
    }

    private static void snapshot(String name) throws Exception {
        var shot = fx(() -> {
            layout();
            check(!text().contains(JourneyInputs.SECRET), "Synthetic token visible without consent");
            if (find("console") instanceof TextArea log)
                check(!log.getText().contains(JourneyInputs.SECRET), "Synthetic token in log");
            return SwingFXUtils.fromFXImage(ui.stage.getScene().snapshot(null), null);
        });
        check(ImageIO.write(shot, "png", root.resolve(journey + "-" + name + ".png").toFile()), "PNG");
    }

    private static Path open(String id) throws Exception {
        journey = id;
        actions.clear();
        Path home = id.equals("G") ? root.resolve("A") : Files.createDirectory(root.resolve(id));
        fx(() -> {
            var prefs = new Preferences(home.resolve("desktop.properties"));
            if (!id.equals("G")) check(prefs.change(!id.equals("H"), id.equals("H")), "Preferences");
            check(prefs.workspace().equals(home.resolve("workspace")), "Unexpected profile");
            ui = new Workspace(new Stage(), prefs);
            ui.guide.tutorialMode(true); // Exercise the optional historical workflow.
            ui.guide.monitor.devices = new openthedoor.android.AndroidDevices(){
                @Override public Inventory inventory(String name) {
                    return new Inventory(false,false,false,false,false,List.of());
                }
            };
            decision = null;
            // Never enumerate real devices or contact an installed emulator daemon.
            ui.guide.planner = (data, service) -> decision = InvestigationPlanner.plan(data, service,
                    new InvestigationPlanner.Inventory("ABSENT", List.of(), false, null));
            ui.show();
            if (Boolean.getBoolean("otd.journeys.small")) {
                ui.stage.setWidth(1280);
                ui.stage.setHeight(720);
            }
            return null;
        });
        await("project", () -> ui.project() != null && ui.idle() && visible(find("guide-mode")));
        check(fx(ui::easy), "Easy mode expected");
        if (journey.equals("A")) fx(() -> {
            var scene = ui.stage.getScene();
            System.out.printf("JavaFX scene %.0f x %.0f%n", scene.getWidth(), scene.getHeight());
            return null;
        });
        check(ui.store().root().equals(home.resolve("workspace")), "Unexpected storage");
        return home;
    }

    private static void close() throws Exception {
        if (ui == null) return;
        var workers = Thread.getAllStackTraces().keySet().stream()
                .filter(t -> t.getName().equals("openthedoor-workspace")).toList();
        fx(() -> { ui.close(); ui.stage.hide(); return null; });
        for (var worker : workers) {
            worker.join(15000);
            check(!worker.isAlive(), "Workspace shutdown");
        }
        ui = null;
    }

    private static void pass() throws Exception {
        check(ui.store().integrity(ui.project()), "SQLite integrity");
        if (journey.equals("B") || journey.equals("C")) {
            var file = root.resolve(journey + "-codex.zip");
            ShareArchive.codexV8(ui.store(), ui.project(), file);
            try (var zip = new ZipFile(file.toFile())) {
                for (var entry : zip.stream().toList()) try (var stream = zip.getInputStream(entry)) {
                    var value = new String(stream.readAllBytes(), US_ASCII);
                    for (String secret : List.of(JourneyInputs.SECRET, "api.example.test", "Lab.apk", root.toString()))
                        check(!value.contains(secret), "Private marker in export");
                }
            }
        }
        close();
        var prefs = root.resolve(Set.of("G","Restart").contains(journey) ? "A" : journey).resolve("desktop.properties");
        check(!Files.readString(prefs).contains(JourneyInputs.SECRET), "Private marker in settings");
        System.out.printf("PASS %s actions=%d %s%n", journey, actions.size(), actions);
    }

    private static void plan(Path file, String format, String signal, InvestigationPlanner.Reason reason) throws Exception {
        byte[] before = Files.readAllBytes(file);
        drop("guide-drop", file);
        await("preview or summary", () -> ui.idle() && (visible(find("guide-analyze")) || visible(find("guide-observe"))));
        if (fx(() -> !visible(find("guide-observe")))) click("guide-analyze");
        await("summary", () -> ui.idle() && visible(find("guide-observe")));
        var runs = new Research(ui.store(), ui.project()).runs();
        check(runs.size() == 1 && runs.getFirst().format().equals(format), "Single analysis " + format);
        check(Arrays.equals(before, Files.readAllBytes(file)), "Imported client changed");
        check(fx(() -> text().contains(signal)), "Missing finding " + signal);
        snapshot("findings");
        afterAnalysis = actions.size();
        click("guide-observe");
        await("reason", () -> ui.idle() && find("guide-reason") instanceof Label l && !l.getText().isBlank());
        check(decision != null && decision.reason() == reason, "Unexpected decision, expected " + reason);
        check(fx(() -> !ui.network.active() && !ui.discovery.active()), "Network started without user action");
        snapshot("plan");
    }

    private static int start(boolean raw) throws Exception {
        if (raw) click("guide-bytes");
        click("guide-start");
        await("owned TCP listener", () -> ui.guide.port() > 0 && visible(find("guide-stop")));
        var listener = ui.network.service().listeners().getFirst();
        check(listener.state() == State.RUNNING && listener.config().host().equals("127.0.0.1")
                && listener.config().transport() == Transport.TCP && listener.recording() == raw
                && listener.port() == fx(() -> ui.guide.port()), "Local scope or recording");
        return listener.port();
    }

    private static boolean hasRows(String id) {
        return find(id) instanceof TableView<?> table && visible(table) && !table.getItems().isEmpty();
    }

    private static void send(int port) throws Exception {
        try (var client = new Socket(Proxy.NO_PROXY)) {
            client.connect(new InetSocketAddress(LOOPBACK, port), 3000);
            client.getOutputStream().write(MESSAGE);
            client.getOutputStream().flush();
            await("saved event", () -> hasRows("guide-events"));
            snapshot("first");
        }
    }

    private static void stop() throws Exception {
        click("guide-stop");
        await("shutdown", () -> ui.idle() && !ui.guide.active() && !ui.network.active() && !ui.discovery.active());
    }

    private static Entry inspect(boolean capture, boolean raw) throws Exception {
        click("guide-inspect");
        await("inspector", () -> ui.idle() && hasRows("pi-table"));
        check(fx(() -> !ui.easy() && !((CheckBox)find("pi-reveal")).isSelected()), "Privacy default");
        var selected = fx(() -> (Entry) ((TableView<?>)find("pi-table")).getSelectionModel().getSelectedItem());
        check(selected != null && selected.source().capture() == capture && selected.available() == raw, "Source");
        var service = new InspectionService(ui.store(), ui.project());
        check(service.entry(selected.source(), selected.seq()).equals(selected), "Displayed evidence");
        snapshot("inspect");
        if (raw) {
            click("pi-reveal");
            await("hex", () -> ui.idle() && find("pi-hex") instanceof ListView<?> v && !v.getItems().isEmpty());
        }
        return selected;
    }

    private static void windowsAndResume() throws Exception {
        var dir = open("A");
        int port;
        try (var reservation = new ServerSocket(0, 1, LOOPBACK)) { port = reservation.getLocalPort(); }
        plan(JourneyInputs.windows(dir, "tcp://127.0.0.1:" + port), "EXE", "Windows", InvestigationPlanner.Reason.LOCAL);
        check(fx(() -> text().contains("127.0.0.1") && text().contains("" + port)), "Scope missing");
        check(start(false) == port, "Wrong port");
        int clicks = actions.size() - afterAnalysis;
        check(clicks <= 2, "Post-analysis actions " + clicks);
        send(port);
        stop();
        Entry entry = inspect(false, false);
        check(entry.size() == MESSAGE.length && entry.transport().equals("TCP"), "Listener metadata");
        var project = ui.project().id();
        Files.writeString(root.resolve("expected-source.txt"),project+"\n"+entry.source().id(),StandardOpenOption.CREATE_NEW);
        pass();

        open("G");
        check(ui.project().id().equals(project), "Wrong project after restart");
        var bookmark = new GuidedInvestigation(ui.store(), ui.project()).load();
        check(bookmark.run() > 0 && bookmark.session().equals(entry.source().id()), "Wrong session after restart");
        click("guide-resume");
        await("reloaded dashboard", () -> ui.idle() && hasRows("guide-events"));
        check(fx(() -> !ui.network.active() && !ui.discovery.active()), "Resumed live without permission");
        snapshot("resume");
        check(inspect(false, false).equals(entry), "Reopened a different event");
        pass();
    }

    private static void android() throws Exception {
        var dir = open("B");
        plan(JourneyInputs.android(dir), "APK", "Android", InvestigationPlanner.Reason.ANDROID);
        fx(() -> {
            var fold=(TitledPane)target("android-alternatives");
            check(!fold.isExpanded(),"Offline alternative must be collapsed");
            fold.setExpanded(true);
            actions.add("android-alternatives");
            layout();
            return null;
        });
        check(fx(() -> text().contains("Android") && text().contains("PCAP")), "Android advice");
        drop("guide-capture-drop", JourneyInputs.reference(dir));
        await("import", () -> ui.idle() && !ui.guide.active() && hasRows("guide-events"));
        snapshot("imported");
        var entry = inspect(true, true);
        var service = new InspectionService(ui.store(), ui.project());
        var original = ExampleFrames.ethernet();
        var entries = service.page(entry.source(), 0, 0, 100);
        check(original.length == entries.size(), "Frame count");
        for (int i = 0; i < original.length; i++)
            check(Arrays.equals(original[i], service.frameBytes(entries.get(i)).content()), "Frame " + i);
        pass();
    }

    private static void local(boolean silent) throws Exception {
        open(silent ? "D" : "C");
        click("nav-listener");
        click("guide-local");
        int port = start(!silent);
        if (silent) {
            await("waiting", () -> find("guide-state") instanceof Label l && l.getText().contains(ui.guide.t("waiting")));
            check(fx(() -> !hasRows("guide-events")), "Unexpected traffic");
            snapshot("waiting");
            click("guide-diagnostic");
            await("diagnostic", () -> {
                var content = text();
                return content.contains("127.0.0.1:" + port) && List.of("on", "noLocal", "verifyLocal", "unverified")
                        .stream().allMatch(key -> content.contains(ui.guide.t(key)));
            });
            snapshot("diagnostic");
            check(ui.network.service().listeners().getFirst().received() == 0, "Diagnostic generated traffic");
            stop();
        } else {
            send(port);
            stop();
            var entry = inspect(false, true);
            var service = new InspectionService(ui.store(), ui.project());
            check(Arrays.equals(MESSAGE, service.read(entry, 0, 1024)), "Recorded payload");
        }
        pass();
    }

    private static void alternative(boolean absent) throws Exception {
        var dir = open(absent ? "F" : "E");
        plan(JourneyInputs.windows(dir, absent ? "tcp://192.0.2.10:43210" : "opaque"), "EXE", "Windows",
                absent ? InvestigationPlanner.Reason.NO_PROVIDER : InvestigationPlanner.Reason.UNKNOWN);
        check(fx(() -> !visible(find("guide-start")) || find("guide-start").isDisabled()), "Unsafe recommendation");
        if (absent) check(fx(() -> text().contains("Npcap") && text().contains("PCAP")
                && visible(find("guide-import"))), "No capture fallback");
        check(new InspectionService(ui.store(), ui.project()).sources().isEmpty(), "Unexpected observation");
        pass();
    }

    private static void tabs(String id, int count) throws Exception {
        await(id, () -> ui.idle() && find(id) instanceof TabPane t && t.getTabs().size() == count);
        for (int i = 1; i < count; i++) {
            int index = i;
            fx(() -> {
                var pane = (TabPane) target(id);
                var tab = pane.getTabs().get(index);
                check(!tab.isDisabled(), "Disabled tab " + index);
                pane.getSelectionModel().select(index);
                actions.add(id + "-" + index);
                return null;
            });
            await(id + index, () -> {
                var pane = (TabPane) find(id);
                return pane.getSelectionModel().getSelectedIndex() == index
                        && visible(pane.getSelectionModel().getSelectedItem().getContent());
            });
        }
    }

    private static void advanced() throws Exception {
        var dir = open("H");
        var a = JourneyInputs.android(dir);
        var b = JourneyInputs.reference(dir);
        fx(() -> {
            var zone = target("guide-drop");
            check(!JourneyInputs.drop(zone) && !JourneyInputs.drop(zone, a, b), "Invalid drag accepted");
            var mode = target("guide-mode");
            mode.requestFocus();
            check(mode.getScene().getFocusOwner() == mode, "Mode focus");
            for (var event : List.of(KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED))
                mode.fireEvent(new KeyEvent(event, " ", " ", KeyCode.SPACE, false, false, false, false));
            actions.add("guide-mode-space");
            return null;
        });
        check(fx(() -> !ui.easy()), "Expert mode");
        click("nav-lab");
        snapshot("lab");
        tabs("lab-tabs", 7);
        click("nav-servers");
        snapshot("servers");
        tabs("sv-tabs", 8);
        click("guide-mode");
        check(fx(ui::easy), "Return to easy mode");
        pass();
    }

    private static void demonstration() throws Exception {
        open("Demo");
        click("guide-demo");
        click("guide-analyze");
        click("guide-observe");
        await("synthetic notice", () -> visible(find("guide-start")) && text().contains(ui.guide.t("demoReason")));
        start(false);
        await("built-in sample", () -> hasRows("guide-events") && text().contains(ui.guide.t("synthetic")));
        snapshot("example");
        stop();
        var service = new InspectionService(ui.store(), ui.project());
        var initial = service.sources().getFirst();
        check(initial.title().contains("DEMO") && !service.entry(initial.source(), 1).available(), "Demo labeling");
        click("guide-again");
        start(true);
        await("second sample", () -> hasRows("guide-events"));
        stop();
        var selected = inspect(false, true);
        check(!initial.source().equals(selected.source()) && service.sources().size() == 2
                && ui.network.service().listeners().size() == 1, "Listener reuse and session separation");
        check(Arrays.equals(LabService.fixtures().getFirst().fixture(), service.read(selected, 0, 1024)), "Demo message");
        pass();
    }

    private static void remotePlan() throws Exception {
        var dir=open("Passive");
        var adapter=new openthedoor.discovery.nativecap.Npcap.Device("illustration","Test","Wi-Fi · Lab","WIFI",
                List.of("192.0.2.1"),false,false,"UP",true);
        fx(()->{
            ui.guide.planner=(data,service)->decision=InvestigationPlanner.plan(data,service,
                    new InvestigationPlanner.Inventory("READY",List.of(adapter),false,null));
            return null;
        });
        plan(JourneyInputs.windows(dir,"tcp://192.0.2.10:43210"),"EXE","Windows",InvestigationPlanner.Reason.REMOTE);
        String scope="tcp and host 192.0.2.10 and port 43210";
        check(fx(()->{
            var b=target("guide-start");
            return decision.filter().equals(scope) && text().contains(scope)
                    && adapter.equals(((ComboBox<?>)find("guide-device")).getValue())
                    && !((RadioButton)find("guide-bytes")).isSelected() && !b.isDisabled();
        }),"Wrong passive scope");
        check(actions.size()==3 && !ui.discovery.active() && !ui.network.active(),"Unexpected capture");
        pass();
    }

    private static void folderAndEmptyFile() throws Exception {
        var dir=Files.createDirectory(open("Folder").resolve("Game"));
        var empty=Files.createFile(dir.getParent().resolve("empty.exe"));
        drop("guide-drop",empty);
        await("empty input",()->ui.idle() && text().contains(ui.guide.t("emptyFile")));
        var exe=JourneyInputs.windows(dir,"opaque");
        JourneyInputs.android(dir);
        drop("guide-drop",dir);
        await("suggestions",()->ui.idle() && find("guide-files") instanceof ComboBox<?> c && c.getItems().size()==2);
        click("guide-select");
        await("file selected",()->ui.idle() && visible(find("guide-analyze")));
        var s=new GuidedInvestigation(ui.store(),ui.project()).load();
        check(exe.equals(s.file()) && s.run()==0 && s.step()==2,"Wrong client or premature scan");
        snapshot("ready");
        pass();
    }

    private static void freshProcess() throws Exception {
        var expected=Files.readAllLines(root.resolve("expected-source.txt"));
        open("G");
        journey="Restart";
        check(ui.project().id().equals(expected.getFirst()),"Wrong project after process restart");
        click("guide-resume");
        await("dashboard after process restart",()->ui.idle() && hasRows("guide-events"));
        var entry=inspect(false,false);
        check(expected.getLast().equals(entry.source().id()) && entry.size()==MESSAGE.length,"Wrong event");
        check(fx(()->!ui.discovery.active()&&!ui.network.active()),"Unexpected active source");
        pass();
    }

    public static void main(String[] args) throws Exception {
        boolean reopen=args.length==1 && args[0].equals("--reopen-fixture");
        if (!reopen && (args.length != 1 || !args[0].equals("--synthetic-loopback")))
            throw new IllegalArgumentException("Expected --synthetic-loopback or --reopen-fixture");
        root=Path.of(System.getenv("OPENTHEDOOR_HOME")).toAbsolutePath().normalize();
        if(reopen){
            var lab=Path.of("out","qa91").toAbsolutePath().normalize();
            check(root.toRealPath().startsWith(lab.toRealPath()) && root.getFileName().toString().equals("evidence"),
                "Only a generated acceptance profile may be reopened");
        }else Files.createDirectory(root);
        check(LOOPBACK.getHostAddress().equals("127.0.0.1"), "IPv4 loopback required");
        Platform.startup(() -> Platform.setImplicitExit(false));
        try {
            if(reopen){freshProcess();return;}
            windowsAndResume();
            android();
            local(false);
            local(true);
            alternative(false);
            alternative(true);
            advanced();
            demonstration();
            remotePlan();
            folderAndEmptyFile();
        } catch (Throwable failure) {
            System.err.println("FAIL " + journey + " " + actions);
            if (ui != null) snapshot("failed");
            throw failure;
        } finally {
            try { close(); } finally { Platform.exit(); }
        }
    }
}
