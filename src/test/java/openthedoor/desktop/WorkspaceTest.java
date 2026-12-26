package openthedoor.desktop;

import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.control.*;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

class WorkspaceTest {
    @TempDir Path temp;
    Workspace ui;

    @Test
    @EnabledIfSystemProperty(named = "otd.ui", matches = "true")
    void desktopWorkflow() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        try {
            var prefs = temp.resolve("preferences.properties");
            fx(() -> {
                ui = new Workspace(new Stage(), new Preferences(prefs));
                ui.show();
                return null;
            });
            await(() -> ui.stage.isShowing());
            capture("overview");
            press("language");
            press("sample");
            await(() -> ui.analyzer.hasResults());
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
                return null;
            });
            press("toggle");
            await(() -> log().contains("Écoute en cours"));
            try (var s = new Socket("127.0.0.1", port)) {
                s.getOutputStream().write(new byte[]{1,2,3});
                await(() -> "3".equals(count("bytes")));
            }
            press("toggle");
            await(() -> log().contains("Écoute arrêtée"));
            capture("listener-fr");
            try (var socket = new ServerSocket(port, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
                assertTrue(socket.isBound());
            }
            fx(() -> {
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
            await(() -> log().contains("Écoute arrêtée   HTTP"));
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
            if (fx(done::getAsBoolean)) return;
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
