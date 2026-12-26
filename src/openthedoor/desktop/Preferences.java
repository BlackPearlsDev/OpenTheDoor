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

    Path workspace() {
        var fallback = file.toAbsolutePath().resolveSibling("workspace");
        try {
            return Path.of(values.getProperty("workspace", fallback.toString())).toAbsolutePath().normalize();
        } catch (java.nio.file.InvalidPathException e) {
            readable = false;
            return fallback;
        }
    }

    String lastProject(Path folder) { return values.getProperty(key(folder), ""); }

    private String key(Path folder) {
        byte[] path = folder.toAbsolutePath().normalize().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return "active." + java.util.UUID.nameUUIDFromBytes(path);
    }

    boolean remember(Path folder, String id) {
        values.setProperty("workspace", folder.toString());
        values.setProperty(key(folder), id);
        return save();
    }

    boolean change(boolean french, boolean light) {
        values.setProperty("language", french ? "fr" : "en");
        values.setProperty("theme", light ? "light" : "dark");
        return save();
    }

    double dimension(String key,double fallback,double min,double max) {
        try {
            double value=Double.parseDouble(values.getProperty("layout."+key,""));
            return Double.isFinite(value) && value>=min && value<=max ? value : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    boolean flag(String key,boolean fallback) {
        return switch(values.getProperty("layout."+key,"")) {
            case "true" -> true;
            case "false" -> false;
            default -> fallback;
        };
    }

    void layout(String key,Object value) { values.setProperty("layout."+key,value.toString()); }

    synchronized boolean save() {
        if (!readable) return false;
        try {
            PropertyFiles.save(file, values);
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
