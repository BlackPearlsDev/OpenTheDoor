package openthedoor.desktop;

import java.io.BufferedOutputStream;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import openthedoor.network.ListenerConfig;
import openthedoor.network.Transport;
import openthedoor.discovery.Discovery.*;
import openthedoor.discovery.Wire.*;
import openthedoor.discovery.decode.ExampleFrames;
import openthedoor.discovery.pcap.PcapWriter;
import openthedoor.storage.Inquiries;
import static org.junit.jupiter.api.Assertions.*;

/** The real desktop in a temporary project. No native capture, external application or network source. */
final class DiscoveryWorkflow {
    private final WorkspaceTest test;
    private final Workspace ui;

    private DiscoveryWorkflow(WorkspaceTest test) { this.test = test; this.ui = test.ui; }

    static void check(WorkspaceTest test) throws Exception {
        var suite = new DiscoveryWorkflow(test);
        suite.demo();
        suite.match();
        suite.load();
        suite.closeWhileListening();
    }

    private void demo() throws Exception {
        press("nav-overview");
        press("dc-assistant");
        press("stepNext");
        press("scopeOk");
        press("stepNext");
        press("stepStart");
        press("stepNext");
        press("stepFinish");
        await(() -> ui.idle() && rows() == 2);
        var demo = ui.discovery.service().fileJob().progress();
        assertEquals(10, demo.stored());
        assertEquals("DEMO", demo.source());
        assertEquals("COMPLETE", demo.state());
        fx(() -> { ui.stage.setWidth(920); ui.stage.setHeight(640); return null; });
        if (fx(ui::french)) press("language");
        await(() -> !ui.french() && rows() == 2);
        test.capture("discovery-small-en");
        fx(() -> {
            ui.stage.setWidth(1238);
            ui.stage.setHeight(882);
            ((SplitPane)ui.stage.getScene().lookup(".split-pane")).setDividerPositions(.82);
            return null;
        });
        press("language");
        await(() -> ui.french() && rows() == 2);
        assertTrue(fx(() -> ((TableView<?>)find("dc-table")).getColumns().stream()
                .allMatch(column -> column.getWidth() > 55)));
        test.capture("discovery-demo-fr");
        press("dc-export");
        await(() -> find("dc-exportFormat") != null);
        fx(() -> {
            var formats = (ComboBox<?>)find("dc-exportFormat");
            assertEquals(Export.JSON, formats.getValue());
            formats.getSelectionModel().select(Export.PCAPNG.ordinal());
            assertTrue(find("dc-exportConfirm").isDisabled());
            assertFalse(((CheckBox)find("dc-rawConsent")).isSelected());
            return null;
        });
        dismiss("dc-exportDialog");
        choose(View.MAP);
        await(() -> find("dc-map") != null);
        test.capture("discovery-map-fr");
        choose(View.DNS);
        await(() -> rows() >= 2);
        select(0);
        press("dc-packet");
        await(() -> rows() == 1 && current() == View.PACKETS);
        press("dc-clear");
        await(() -> rows() == 10);
        enter("dc-search", "UDP");
        press("dc-apply");
        await(() -> rows() == 2);
        press("dc-pause");
        assertTrue(fx(() -> ((ToggleButton)find("dc-pause")).isSelected()));
        press("dc-pause");
    }

    private void match() throws Exception {
        var file = Files.writeString(test.temp.resolve("discovery-config.json"), "{\"api\":\"https://api.game.example/\"}");
        fx(() -> { ui.analyzer.start(file); return null; });
        await(ui::idle);
        press("nav-discovery");
        await(() -> rows() >= 0 && ui.idle());
        choose(View.CORRELATIONS);
        press("dc-recalculate");
        await(() -> rows() > 0 && ui.idle());
        select(0);
        test.capture("discovery-match-fr");
        press("dc-evidence");
        await(() -> find("dc-sources") instanceof TableView<?> table && !table.getItems().isEmpty());
        dismiss("dc-sourcesDialog");
        press("dc-review");
        enter("dc-note", "Synthetic network match");
        press("dc-saveReview");
        await(() -> ui.idle() && rows() > 0);
        assertTrue(new Inquiries(ui.store(), ui.project()).list().stream()
                .anyMatch(i -> i.note().equals("Synthetic network match") && i.status().equals("UNKNOWN")));
        select(0);
        press("dc-packets");
        await(() -> current() == View.PACKETS && rows() > 0);
    }

    private void load() throws Exception {
        var file = test.temp.resolve("synthetic.pcapng");
        var link = new Link(0,0,1,65535,6,0,"lab","");
        int count = 100_000;
        var frames = ExampleFrames.ethernet();
        try (var writer = new PcapWriter(new BufferedOutputStream(Files.newOutputStream(file)), true)) {
            writer.link(link);
            for (int i = 0; i < count; i++) {
                byte[] frame = frames[i % frames.length];
                writer.packet(new Packet(link, 1_700_000_000_000_000L + i * 25000L, frame.length, -1, frame));
            }
        }
        var previous = ui.discovery.service().fileJob();
        Platform.runLater(() -> new DiscoveryDialogs(ui.discovery).authorize(file));
        await(() -> find("dc-importConfirm") != null);
        assertTrue(fx(() -> find("dc-importConfirm").isDisabled()));
        assertFalse(fx(() -> ((CheckBox)find("dc-copy")).isSelected()));
        press("dc-authorized");
        press("dc-importConfirm");
        await(() -> ui.discovery.service().fileJob() != previous);
        var job = ui.discovery.service().fileJob();
        var times = new ArrayList<Long>();
        boolean sawData = false;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(120);
        while (job.progress().active() && System.nanoTime() < deadline) {
            long sent = System.nanoTime();
            var displayed = fx(() -> {
                assertTrue(ui.stage.isShowing() && find("dc-status") != null);
                return rows() > 0;
            });
            sawData |= displayed;
            times.add(System.nanoTime() - sent);
            Thread.sleep(25);
        }
        var result = job.progress();
        assertEquals("COMPLETE", result.state(), result.issue());
        assertEquals(count, result.stored());
        assertEquals(0, result.incomplete() + result.rejected());
        assertFalse(times.isEmpty());
        assertTrue(sawData, "Show at least one stored row before the import finishes");
        times.sort(Long::compareTo);
        System.out.printf(java.util.Locale.ROOT,
                "UI_DISCOVERY count=%d elapsed_ms=%d samples=%d dispatch_p95_ms=%.2f max_ms=%.2f%n",
                result.stored(), result.elapsed(), times.size(), times.get((times.size()-1)*95/100)/1e6,
                times.getLast()/1e6);
        await(() -> ui.idle() && current() == View.FLOWS && rows() > 0);
        choose(View.PACKETS);
        await(() -> rows() == 100);
        press("dc-next");
        await(() -> find("dc-range") instanceof Label l && l.getText().startsWith("101"));
        assertTrue(fx(() -> ((CheckBox)find("dc-mask")).isSelected()));
        press("dc-mask");
        test.capture("discovery-import-fr");
        var original = job.progress().id();
        fx(() -> { ui.discovery.file(file, false); return null; });
        var cancellation = ui.discovery.service().fileJob();
        await(() -> cancellation.progress().stored() > 0);
        press("dc-stopFile");
        await(() -> !cancellation.progress().active() && ui.idle());
        var stopped = cancellation.progress();
        assertNotEquals(original, stopped.id());
        assertEquals("CANCELLED", stopped.state());
        assertEquals(0, stopped.pending());
        assertEquals(stopped.accepted(), stopped.stored());
        await(() -> find("dc-resume") instanceof ButtonBase resume && resume.isVisible() && !resume.isDisabled());
        press("dc-delete");
        press("networkConfirm");
        await(() -> ui.idle() && find("dc-history") instanceof ComboBox<?> history
                && history.getValue() instanceof Summary selected && original.equals(selected.progress().id()));
        assertTrue(Files.isRegularFile(file));
        press("nav-projects");
        await(() -> find("dc-import") != null);
        press("nav-sessions");
        await(() -> find("dc-import") != null);
        press("nav-discovery");
        await(() -> rows() == 100 && ui.idle());
    }

    private void closeWhileListening() throws Exception {
        var network = ui.network.service();
        var config = ListenerConfig.local(Transport.TCP, 0);
        network.save(config);
        network.start(config.id(), false, new char[0]);
        assertTrue(network.active());
        fx(() -> {
            ui.stage.fireEvent(new WindowEvent(ui.stage, WindowEvent.WINDOW_CLOSE_REQUEST));
            assertTrue(ui.stage.isShowing());
            assertNotNull(find("saveProgress"));
            assertTrue(((Label)find("saveMessage")).getText().contains(ui.t("draining")));
            return null;
        });
        await(() -> !network.active() && !ui.stage.isShowing());
        assertEquals(0, network.listener(config.id()).stats().pending());
    }

    private Node find(String id) {
        for (Window w : Window.getWindows()) {
            if (!w.isShowing() || w.getScene() == null) continue;
            Node node = w.getScene().lookup("#" + id);
            if (node != null) return node;
        }
        return null;
    }

    private View current() {
        return find("dc-view") instanceof ComboBox<?> choice ? (View)choice.getValue() : null;
    }

    private int rows() { return find("dc-table") instanceof TableView<?> t ? t.getItems().size() : -1; }

    private void choose(View view) throws Exception {
        await(() -> find("dc-view") != null && !find("dc-view").isDisabled());
        fx(() -> { ((ComboBox<?>)find("dc-view")).getSelectionModel().select(view.ordinal()); return null; });
    }

    private void select(int index) throws Exception {
        fx(() -> { ((TableView<?>)find("dc-table")).getSelectionModel().select(index); return null; });
    }

    private void press(String id) throws Exception {
        await(() -> find(id) instanceof ButtonBase b && !b.isDisabled());
        Platform.runLater(() -> ((ButtonBase)find(id)).fire());
    }

    private void enter(String id, String text) throws Exception {
        await(() -> find(id) != null);
        fx(() -> { ((TextInputControl)find(id)).setText(text); return null; });
    }

    private void dismiss(String id) throws Exception {
        fx(() -> {
            var pane = (DialogPane)find(id);
            var cancel = pane.getButtonTypes().stream().filter(b -> b.getButtonData().isCancelButton()).findFirst().orElseThrow();
            ((Button)pane.lookupButton(cancel)).fire();
            return null;
        });
    }

    private void await(BooleanSupplier done) throws Exception {
        for (int n=0; n<300; n++) {
            if (fx(() -> { ui.stage.getScene().getRoot().applyCss(); return done.getAsBoolean(); })) return;
            Thread.sleep(50);
        }
        fail("Discovery control timed out at " + new Exception().getStackTrace()[1] + " "
                + fx(() -> ((TextArea)find("console")).getText()));
    }

    private <T> T fx(Callable<T> code) throws Exception {
        var task = new FutureTask<>(code);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
