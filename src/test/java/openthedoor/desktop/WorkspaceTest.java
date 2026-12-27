package openthedoor.desktop;

import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.control.*;
import javafx.stage.Stage;
import openthedoor.scan.Analysis.Fact;
import openthedoor.storage.Research;
import openthedoor.storage.ProjectStore.Endpoint;
import openthedoor.storage.Sessions.Event;
import openthedoor.storage.Sessions.Summary;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class WorkspaceTest {
    @TempDir Path temp;
    Workspace ui;

    @Test
    @EnabledIfSystemProperty(named = "otd.ui", matches = "true")
    void desktopWorkflow() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        var uiError = new AtomicReference<Throwable>();
        try {
            var prefs = temp.resolve("preferences.properties");
            fx(() -> {
                var previous = Thread.currentThread().getUncaughtExceptionHandler();
                Thread.currentThread().setUncaughtExceptionHandler((thread, error) -> {
                    uiError.compareAndSet(null, error);
                    previous.uncaughtException(thread, error);
                });
                var settings = new Preferences(prefs);
                settings.layout("expert", true); // Retain every original assertion on the full toolset.
                ui = new Workspace(new Stage(), settings);
                ui.show();
                return null;
            });
            await(() -> ui.stage.isShowing() && ui.project() != null && ui.stage.getScene().lookup("#sample") != null);
            capture("overview");
            press("language");
            press("sample");
            await(() -> ui.analyzer.hasResults() && log().contains(ui.t("analysisSaved")));
            assertTrue(new Preferences(prefs).french());
            capture("analyzer-fr");
            guideAndExternalTools();
            fx(() -> {
                var table = (TableView<?>) ui.stage.getScene().lookup("#findings");
                assertTrue(table.getItems().size() >= 5);
                ((TextField) ui.stage.getScene().lookup("#filter")).setText("wss://");
                assertEquals(1, table.getItems().size());
                return null;
            });
            press("theme");
            assertTrue(new Preferences(prefs).light());
            press("nav-doctor");
            press("probe");
            await(() -> log().contains("127.0.0.1:8080"));
            capture("doctor-fr");
            press("nav-listener");
            tab("networkTabs",5);
            await(() -> ui.stage.getScene().lookup("#port") != null);
            int port;
            try (var socket = new ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
                port = socket.getLocalPort();
            }
            fx(() -> {
                ((TextField) ui.stage.getScene().lookup("#port")).setText(String.valueOf(port));
                var raw = (CheckBox) ui.stage.getScene().lookup("#recordRaw");
                assertFalse(raw.isSelected());
                raw.fire();
                return null;
            });
            press("toggle");
            await(() -> log().contains("Écoute en cours"));
            try (var s = new Socket("127.0.0.1", port)) {
                s.getOutputStream().write(new byte[]{1,2,3});
                await(() -> "3".equals(count("bytes")));
            }
            press("toggle");
            await(() -> !ui.listener.busy() && log().contains("Écoute arrêtée"));
            assertTrue(fx(() -> ui.project().port() == port && "tcp-listen".equals(ui.project().mode())));
            capture("listener-fr");
            try (var socket = new ServerSocket(port, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
                assertTrue(socket.isBound());
            }
            fx(() -> {
                assertFalse(((CheckBox) ui.stage.getScene().lookup("#recordRaw")).isSelected());
                ((ComboBox<?>) ui.stage.getScene().lookup("#transport")).getSelectionModel().select(1);
                return null;
            });
            press("toggle");
            await(() -> log().contains("Écoute en cours   HTTP"));
            var client = java.net.http.HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(3)).build();
            try (client) {
                var request = java.net.http.HttpRequest.newBuilder(java.net.URI.create(
                        "http://127.0.0.1:" + port + "/default.json")).timeout(java.time.Duration.ofSeconds(5)).build();
                var response = client.send(request, java.net.http.HttpResponse.BodyHandlers.ofByteArray());
                assertEquals(200, response.statusCode());
                await(() -> "2".equals(count("events")) && Integer.toString(response.body().length).equals(count("bytes")));
            }
            capture("http-fr");
            press("toggle");
            await(() -> !ui.listener.busy() && log().contains("Écoute arrêtée   HTTP"));
            assertTrue(fx(() -> "2".equals(count("recorded")) && "0".equals(count("pending"))
                    && "0".equals(count("incomplete")) && "0".equals(count("rejected"))));
            exploreSessions();
            exploreEndpoints();
            ProjectsWorkflow.check(ui);
            exploreAnalysis();
            investigation();
            cancelScan();
            var binary=Files.writeString(temp.resolve("short.bin"),"\0\0\0::1\0x.ua\0https://site.example.org/api\0");
            fx(() -> { ui.analyzer.start(binary); return null; });
            await(() -> ui.idle() && table("findings")!=null);
            int visible=fx(() -> table("findings").getItems().size());
            assertTrue(visible>=1);
            fx(() -> { ((CheckBox) ui.stage.getScene().lookup("#shortLiterals")).fire(); return null; });
            assertTrue(fx(() -> table("findings").getItems().size()>visible));
            capture("short-fr");
            verifyClientSummary();
            NetworkWorkflow.check(this);
            ObservationWorkflow.check(this);
            InspectorWorkflow.check(this);
            LabWorkflow.check(this);
            ServerWorkflow.check(this);
            DiscoveryWorkflow.check(this);
            if (uiError.get() != null) throw new AssertionError("JavaFX event failed", uiError.get());
        } finally {
            fx(() -> {
                if (ui != null) {
                    ui.close();
                    ui.stage.close();
                }
                return null;
            });
            Platform.exit();
        }
    }

    private TableView<?> table(String id) { return (TableView<?>) ui.stage.getScene().lookup("#" + id); }

    private void select(String id, int index) throws Exception {
        await(() -> table(id) != null && table(id).getItems().size() > index);
        fx(() -> {
            table(id).getSelectionModel().select(index);
            return null;
        });
    }

    private void verifyClientSummary() throws Exception {
        var client = temp.resolve("known.apk");
        try (var zip = new ZipOutputStream(Files.newOutputStream(client))) {
            zip.putNextEntry(new ZipEntry("AndroidManifest.xml"));
            zip.write("""
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                       package="example.demo" android:versionCode="12" android:versionName="2.8">
                      <application android:label="Sample Game"/>
                    </manifest>
                    """.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zip.putNextEntry(new ZipEntry("assets/test.txt"));
            zip.write("System.Net android.net namespace sample.test client.test()".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        fx(() -> { ui.analyzer.start(client); return null; });
        await(() -> ui.idle() && table("findings") != null);
        assertTrue(fx(() -> count("clientName").contains("Sample Game") && count("clientName").contains("2.8")));
        ProjectsWorkflow.fragments(ui);
        select("evidenceTable", 0);
        assertTrue(fx(() -> table("evidenceTable").getItems().stream().map(Fact.class::cast)
                .allMatch(f -> "FRAGMENT".equals(f.kind()) && "UNKNOWN".equals(f.status()))));
        press("language");
        tab("analysisTabs", 0);
        await(ui::idle);
        assertTrue(fx(() -> count("coverage").contains("Inventory")));
        capture("summary-apk-small-en");
        press("summary-artifacts");
        await(() -> ui.idle() && value("fileDetails").contains("SHA-256"));
        tab("analysisTabs", 0);
        press("summary-endpoints");
        await(() -> table("endpointsTable") != null && ui.idle());
        assertTrue(fx(() -> ((ComboBox<?>) ui.stage.getScene().lookup("#endpointFilter"))
                .getItems().contains(ui.t("endpointClass.UNITY"))));
    }

    private void guideAndExternalTools() throws Exception {
        assertTrue(fx(() -> count("coverage").contains(ui.t("countRead"))));
        assertEquals(ui.t("sampleName"), fx(() -> count("clientName")));
        press("external");
        await(() -> javafx.stage.Window.getWindows().stream().anyMatch(w ->
                w.isShowing() && w != ui.stage && w.getScene().lookup("#allowAapt") != null));
        fx(() -> {
            var window = javafx.stage.Window.getWindows().stream().filter(w -> w.isShowing() && w != ui.stage
                    && w.getScene().lookup("#allowAapt") != null).findFirst().orElseThrow();
            try {
                assertFalse(((CheckBox) window.getScene().lookup("#allowAapt")).isSelected());
                assertNotNull(window.getScene().lookup("#externalManager"));
            } finally { window.hide(); }
            return null;
        });
        ProjectsWorkflow.guide(ui);
        await(() -> ui.idle() && ui.stage.getScene().lookup("#fileDetails") != null && value("fileDetails").contains("SHA-256"));
        press("clearArtifact");
        await(ui::idle);
        tab("analysisTabs", 0);
        select("findings", 0);
        String path = fx(() -> ((Fact) table("findings").getItems().getFirst()).path());
        press("findingInspect");
        select("evidenceTable", 0);
        assertTrue(fx(() -> value("evidenceTable-detail").contains("SHA-256")
                && value("evidenceTable-detail").contains(ui.t("reader"))
                && value("evidenceTable-detail").contains("signals  4")
                && value("evidenceTable-detail").contains(ui.t("suggestedRole"))));
        press("locate-evidenceTable");
        await(() -> ui.idle() && value("fileDetails").contains(path));
        assertEquals(path, fx(() -> value("artifactSearch")));
        tab("analysisTabs", 0);
    }

    private void exploreSessions() throws Exception {
        press("nav-sessions");
        select("sessionsTable", 1);
        fx(() -> {
            var items = table("sessionsTable").getItems();
            assertEquals(2, items.size());
            assertFalse(((Summary) items.getFirst()).raw());
            assertTrue(((Summary) items.getLast()).raw());
            return null;
        });
        capture("sessions-fr");
        fx(() -> {
            table("sessionsTable").getSortOrder().getFirst().setSortType(TableColumn.SortType.ASCENDING);
            return null;
        });
        await(() -> table("sessionsTable").getItems().size() == 2
                && ((Summary) table("sessionsTable").getItems().getFirst()).raw());
        select("sessionsTable", 0);
        press("sessionOpen");
        await(() -> !table("sessionEvents").getItems().isEmpty());
        assertTrue(fx(() -> ((Event) table("sessionEvents").getItems().getFirst()).payload()));
        capture("events-fr");
        press("sessionBack");
        select("sessionsTable", 0);
        press("sessionCompare");
        select("sessionsTable", 1);
        press("sessionCompare");
        capture("comparison-fr");
        press("comparisonBack");
        fx(() -> {
            ((TextField) ui.stage.getScene().lookup("#sessionsTable-search")).setText("http");
            return null;
        });
        await(() -> table("sessionsTable").getItems().size() == 1);
        assertFalse(fx(() -> ((Summary) table("sessionsTable").getItems().getFirst()).raw()));
    }

    private void exploreEndpoints() throws Exception {
        press("nav-endpoints");
        select("endpointsTable", 0);
        capture("endpoints-fr");
        press("endpointOpen");
        await(() -> !table("endpointSources").getItems().isEmpty());
        fx(() -> {
            ((ComboBox<?>) ui.stage.getScene().lookup("#endpointCategory")).getSelectionModel().select(2);
            ((TextArea) ui.stage.getScene().lookup("#endpointAnnotation")).setText("Exemple local");
            return null;
        });
        capture("sources-fr");
        press("endpointSave");
        await(() -> log().contains(ui.t("endpointSaved")) && !table("endpointsTable").getItems().isEmpty());
        assertTrue(fx(() -> table("endpointsTable").getItems().stream().map(Endpoint.class::cast)
                .anyMatch(e -> e.category().equals("API") && e.annotation().equals("Exemple local"))));
        select("endpointsTable", 0);
        press("endpointOpen");
        select("endpointSources", 0);
        press("endpointInspect");
        await(() -> table("evidenceTable") != null && !table("evidenceTable").getItems().isEmpty());
        assertTrue(fx(() -> table("evidenceTable").getItems().stream().map(Fact.class::cast)
                .anyMatch(f -> f.kind().equals("ENDPOINT"))));
        press("nav-endpoints");
        choose("confidenceFilter", 1);
        await(ui::idle);
        assertTrue(fx(() -> table("endpointsTable").getItems().stream().map(Endpoint.class::cast)
                .allMatch(e -> e.confidence().equals("LOW"))));
    }

    private void choose(String id, int index) throws Exception {
        await(() -> ui.stage.getScene().lookup("#" + id) instanceof ComboBox<?>);
        fx(() -> {
            ((ComboBox<?>) ui.stage.getScene().lookup("#" + id)).getSelectionModel().select(index);
            return null;
        });
    }

    private void tab(String id, int index) throws Exception {
        await(() -> ui.stage.getScene().lookup("#" + id) instanceof TabPane);
        fx(() -> {
            ((TabPane) ui.stage.getScene().lookup("#" + id)).getSelectionModel().select(index);
            ui.stage.getScene().getRoot().applyCss();
            return null;
        });
    }

    private void type(String id, String text) throws Exception {
        await(() -> ui.stage.getScene().lookup("#" + id) instanceof TextInputControl);
        fx(() -> {
            ((TextInputControl) ui.stage.getScene().lookup("#" + id)).setText(text);
            return null;
        });
    }

    private String value(String id) { return ((TextInputControl) ui.stage.getScene().lookup("#" + id)).getText(); }

    private void exploreAnalysis() throws Exception {
        press("nav-analysis");
        await(ui::idle);
        choose("analysisHistory", 0);
        await(() -> ui.idle() && ui.analyzer.hasResults());
        ProjectsWorkflow.settings(ui);
        await(ui::idle);
        tab("analysisTabs", 1);
        type("artifactExtension", ".json");
        await(() -> value("fileDetails").contains("config.json"));
        assertTrue(fx(() -> value("fileDetails").contains("SHA-256")));
        tab("previewTabs", 1);
        assertTrue(fx(() -> value("fileText").contains("example.org")));
        tab("previewTabs", 2);
        assertTrue(fx(() -> value("fileHex").contains("7b")));
        tab("previewTabs", 0);
        capture("files-fr");
        press("fileInspect");
        select("evidenceTable", 0);
        assertTrue(fx(() -> table("evidenceTable").getItems().stream().map(Fact.class::cast)
                .allMatch(f -> f.path().equals("assets/config.json"))));
        capture("evidence-fr");
        tab("analysisTabs", 2);
        select("technologiesTable", 0);
        capture("technologies-fr");
        tab("analysisTabs", 3);
        select("stringsTable", 0);
        type("stringsTable-search", "example[.]org");
        fx(() -> {
            ((CheckBox) ui.stage.getScene().lookup("#regex")).fire();
            return null;
        });
        await(() -> ui.idle() && !table("stringsTable").getItems().isEmpty());
        assertTrue(fx(() -> table("stringsTable").getItems().stream().map(Fact.class::cast)
                .allMatch(f -> f.value().contains("example.org"))));
        select("stringsTable", 0);
        capture("strings-fr");
        await(() -> ui.idle() && !ui.stage.getScene().lookup("#exportStrings").isDisabled());
        ProjectsWorkflow.stringPrivacy(ui);
        type("stringsTable-search", "[");
        await(() -> ui.idle() && table("stringsTable").getItems().isEmpty());
        assertTrue(fx(() -> ui.stage.getScene().lookup("#exportStrings").isDisabled()));

        var archive = temp.resolve("second.zip");
        try (var nested = new java.io.ByteArrayOutputStream(); var output = new ZipOutputStream(Files.newOutputStream(archive))) {
            try (var inner = new ZipOutputStream(nested)) {
                inner.putNextEntry(new ZipEntry("more.txt"));
                for (int i = 0; i < 120; i++) inner.write(("sample-string-" + i + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            output.putNextEntry(new ZipEntry("split.zip"));
            output.write(nested.toByteArray());
            output.putNextEntry(new ZipEntry("assets/config.json"));
            output.write("{\"api\":\"https://new.example.org/config\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        fx(() -> { ui.analyzer.start(archive); return null; });
        await(() -> ui.idle() && ui.analyzer.hasResults());
        tab("analysisTabs", 1);
        await(ui::idle);
        fx(() -> {
            var tree = (TreeView<?>) ui.stage.getScene().lookup("#artifactTree");
            var nested = tree.getRoot().getChildren().getLast();
            assertFalse(nested.isLeaf());
            nested.setExpanded(true);
            assertEquals(1, nested.getChildren().size());
            tree.getSelectionModel().select(tree.getExpandedItemCount() - 1);
            assertTrue(value("fileDetails").contains("split.zip!/more.txt"));
            return null;
        });
        capture("nested-fr");
        tab("analysisTabs", 3);
        await(() -> table("stringsTable").getItems().size() == 50);
        press("stringsTable-lastPage");
        select("stringsTable", 0);
        press("nav-comparison");
        await(ui::idle);
        press("compare");
        await(() -> table("changes") != null && !table("changes").getItems().isEmpty());
        assertTrue(fx(() -> table("changes").getItems().stream().map(Research.Change.class::cast)
                .anyMatch(c -> c.kind().equals("FILE") && c.state().equals("CHANGED"))));
        select("changes", 0);
        capture("versions-fr");
        choose("changeState", 1);
        select("changes", 0);
        assertTrue(fx(() -> table("changes").getItems().stream().map(Research.Change.class::cast)
                .allMatch(c -> c.state().equals("ADDED"))));
        press("language");
        press("theme");
        press("nav-analysis");
        tab("analysisTabs", 2);
        select("technologiesTable", 0);
        capture("technologies-en");
    }

    private ListView<?> list(String id) { return (ListView<?>) ui.stage.getScene().lookup("#" + id); }

    private void investigation() throws Exception {
        press("nav-investigation");
        await(ui::idle);
        type("inquiryTitle", "Changed configuration");
        type("inquiryNote", "Check this against a separate observation.");
        fx(() -> {
            ((CheckBox) ui.stage.getScene().lookup("#inquiryPinned")).fire();
            return null;
        });
        press("inquirySave");
        await(() -> ui.idle() && list("inquiryList").getItems().size() == 1);
        tab("inquiryTabs", 1);
        await(() -> !list("inquiryFacts").getItems().isEmpty());
        fx(() -> { list("inquiryFacts").getSelectionModel().selectFirst(); return null; });
        capture("investigation-links-en");
        press("inquiryLink");
        await(ui::idle);
        tab("inquiryTabs", 0);
        await(() -> list("inquiryLinks").getItems().size() == 1);
        capture("investigation-en");
        tab("inquiryTabs", 2);
        await(ui::idle);
        capture("timeline-en");
        press("language");
        await(() -> ui.idle() && list("inquiryLinks").getItems().size() == 1);
        assertEquals("Changed configuration", fx(() -> value("inquiryTitle")));
        assertTrue(fx(() -> ((CheckBox) ui.stage.getScene().lookup("#inquiryPinned")).isSelected()));
        fx(() -> {
            ui.stage.setWidth(920);
            ui.stage.setHeight(640);
            return null;
        });
        await(() -> ui.stage.getScene().getWidth() < 930);
        capture("investigation-small-fr");
        press("nav-analysis");
        tab("analysisTabs", 0);
        await(ui::idle);
        capture("analysis-small-fr");
        fx(() -> {
            var scroll = (ScrollPane) ui.stage.getScene().lookup("#analysisScroll");
            ui.stage.getScene().getRoot().layout();
            assertTrue(scroll.getContent().getLayoutBounds().getHeight() > scroll.getViewportBounds().getHeight());
            scroll.setVvalue(scroll.getVmax());
            return null;
        });
        await(() -> {
            var viewport = ui.stage.getScene().lookup("#analysisScroll");
            var table = table("findings");
            var bar = ui.stage.getScene().lookup("#summary-codex");
            var area = viewport.localToScene(viewport.getBoundsInLocal());
            return area.intersects(table.localToScene(table.getBoundsInLocal()))
                    && area.intersects(bar.localToScene(bar.getBoundsInLocal()));
        });
        select("findings", 0);
        capture("summary-scroll-fr");
    }

    private void cancelScan() throws Exception {
        var fixture = temp.resolve("cancel.bin");
        try (var stream = Files.newOutputStream(fixture)) {
            byte[] chunk = new byte[1 << 20];
            for (int i = 0; i < 32; i++) stream.write(chunk);
        }
        var history = new Research(ui.store(), ui.project());
        var before = history.runs();
        fx(() -> {
            ui.analyzer.start(fixture);
            ui.stage.getScene().getRoot().applyCss();
            ((Button) ui.stage.getScene().lookup("#cancelScan")).fire();
            ui.navigate("investigation");
            return null;
        });
        await(() -> ui.idle() && log().contains(ui.t("cancelled")));
        assertEquals("Changed configuration", fx(() -> value("inquiryTitle")));
        assertEquals(before, history.runs());
        Files.delete(fixture);
        var editor = fx(() -> {
            ui.analyzer.start(null);
            ui.navigate("investigation");
            ui.stage.getScene().getRoot().applyCss();
            return ui.stage.getScene().lookup("#inquiryTitle");
        });
        assertNotNull(editor);
        await(ui::idle);
        assertSame(editor, fx(() -> ui.stage.getScene().lookup("#inquiryTitle")));
        assertEquals(before.size() + 1, history.runs().size(), fx(this::log));
        long latest=history.runs().getFirst().id();
        fx(() -> { ui.inspect(latest, "wss://"); return null; });
        select("evidenceTable", 0);
        press("pinFact");
        await(() -> ui.idle() && list("inquiryList")!=null && list("inquiryList").getItems().size()==2);
        await(() -> list("inquiryLinks").getItems().size()==1);
        assertTrue(fx(() -> value("inquiryTitle")).contains("#"+latest));
    }

    private String log() { return ((TextArea)ui.stage.getScene().lookup("#console")).getText(); }
    private String count(String id) { return ((Label)ui.stage.getScene().lookup("#" + id)).getText(); }

    void capture(String name) throws Exception {
        fx(() -> {
            var dir = Files.createDirectories(Path.of("target", "ui-checks"));
            var snapshot = ui.stage.getScene().snapshot(null);
            ImageIO.write(SwingFXUtils.fromFXImage(snapshot, null), "png", dir.resolve(name + ".png").toFile());
            return null;
        });
    }

    private void press(String id) throws Exception {
        await(() -> ui.stage.getScene().lookup("#" + id) instanceof Button);
        fx(() -> {
            ui.stage.getScene().getRoot().applyCss();
            var b = (Button) ui.stage.getScene().lookup("#" + id);
            assertNotNull(b, id);
            assertFalse(b.isDisabled(), id);
            b.fire();
            return null;
        });
    }

    private void await(BooleanSupplier done) throws Exception {
        for (int i = 0; i < 200; i++) {
            if (fx(() -> {
                // A re-render may replace a ScrollPane before the next JavaFX layout pulse.
                ui.stage.getScene().getRoot().applyCss();
                return done.getAsBoolean();
            })) return;
            Thread.sleep(50);
        }
        fail(fx(this::log));
    }

    private <T> T fx(Callable<T> code) throws Exception {
        var task = new FutureTask<>(code);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
