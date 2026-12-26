package openthedoor.desktop;

import javafx.application.Application;
import javafx.stage.Stage;
import java.nio.file.Path;

public final class WorkspaceApp extends Application {
    private Workspace workspace;

    public static void open() { launch(WorkspaceApp.class); }

    @Override public void start(Stage stage) {
        workspace = new Workspace(stage, new Preferences(Path.of(System.getProperty("user.home"),
                ".openthedoor", "desktop.properties")));
        workspace.show();
    }

    @Override public void stop() {
        if (workspace != null) workspace.close();
    }
}
