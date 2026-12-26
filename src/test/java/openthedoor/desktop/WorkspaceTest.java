package openthedoor.desktop;

import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.control.*;
import javafx.stage.Stage;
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
                ui = new Workspace(new Stage(), new Preferences(prefs));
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
        await(() -> table(id).getItems().size() > index);
        fx(() -> {
            table(id).getSelectionModel().select(index);
            return null;
        });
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
    }

    private String log() { return ((TextArea)ui.stage.getScene().lookup("#console")).getText(); }
    private String count(String id) { return ((Label)ui.stage.getScene().lookup("#" + id)).getText(); }

    private void capture(String name) throws Exception {
        fx(() -> {
            var dir = Files.createDirectories(Path.of("target", "ui-checks"));
            var snapshot = ui.stage.getScene().snapshot(null);
            ImageIO.write(SwingFXUtils.fromFXImage(snapshot, null), "png", dir.resolve(name + ".png").toFile());
            return null;
        });
    }

    private void press(String id) throws Exception {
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
