package openthedoor.desktop;

import javafx.application.Application;
import javafx.stage.Stage;
import java.nio.file.Path;

public final class WorkspaceApp extends Application {
    private Workspace workspace;

    public static void open() { launch(WorkspaceApp.class); }

    @Override public void start(Stage stage) {
        String home = System.getenv("OPENTHEDOOR_HOME");
        Path profile = home == null || home.isBlank() ? Path.of(System.getProperty("user.home"), ".openthedoor")
                : Path.of(home).toAbsolutePath();
        workspace = new Workspace(stage, new Preferences(profile.resolve("desktop.properties")));
        workspace.show();
    }

    @Override public void stop() {
        if (workspace != null) workspace.close();
    }
}
