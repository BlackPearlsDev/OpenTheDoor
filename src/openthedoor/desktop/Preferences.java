package openthedoor.desktop;

import openthedoor.config.PropertyFiles;
import openthedoor.config.ServerConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

final class Preferences {
    private final Path file;
    private final Properties values;
    private boolean readable = true;

    Preferences(Path file) {
        this.file = file;
        Properties saved;
        try {
            saved = Files.notExists(file) ? new Properties() : ServerConfig.read(file);
        } catch (IOException | IllegalArgumentException e) {
            saved = new Properties();
            readable = false;
        }
        values = saved;
    }

    boolean french() { return "fr".equals(values.getProperty("language")); }
    boolean light() { return "light".equals(values.getProperty("theme")); }
    boolean readable() { return readable; }

    boolean change(boolean french, boolean light) {
        values.setProperty("language", french ? "fr" : "en");
        values.setProperty("theme", light ? "light" : "dark");
        if (!readable) return false;
        try {
            PropertyFiles.save(file, values);
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
