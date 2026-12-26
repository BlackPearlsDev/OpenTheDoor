package openthedoor.config;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public class ServerConfig {
    // Managed recording is a runtime decision. A legacy properties file cannot opt into a project.
    private openthedoor.capture.CaptureTarget capture;
    public openthedoor.capture.CaptureTarget getCapture() { return capture; }
    public void setCapture(openthedoor.capture.CaptureTarget target) { capture = target; }
    private String host = "127.0.0.1";
    private int port = 8080;
    private String mode = "auto";
    private String targetHost = "";
    private int targetPort = 80;
    private String mockDir = "mocks";
    private int defaultHttpStatus = 200;
    private String defaultHttpContentType = "application/json; charset=UTF-8";
    private String logDir = "logs";
    private boolean savePackets;
    private int maxPrintableBytes = 4096;
    private String apkPath = "game.apk";
    private String scanOutput = "reports/apk-scan-report.md";

    public static ServerConfig load(String path) {
        try {
            return from(read(Path.of(path)));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read configuration: " + path, e);
        }
    }

    public static Properties read(Path path) throws IOException {
        Properties p = new Properties();
        try (var input = Files.newInputStream(path)) {
            p.load(input);
        }
        return p;
    }

    public static ServerConfig from(Properties p) {
        ServerConfig c = new ServerConfig();
        c.setHost(value(p, "host", c.host));
        c.port = number(p, "port", c.port, 1, 65535);
        c.mode = value(p, "mode", c.mode);
        c.targetHost = value(p, "targetHost", c.targetHost);
        c.targetPort = number(p, "targetPort", c.targetPort, 1, 65535);
        c.mockDir = required(p, "mockDir", c.mockDir);
        c.defaultHttpStatus = number(p, "defaultHttpStatus", c.defaultHttpStatus, 200, 599);
        c.defaultHttpContentType = required(p, "defaultHttpContentType", c.defaultHttpContentType);
        c.logDir = required(p, "logDir", c.logDir);
        String save = value(p, "savePackets", "false");
        if (!save.equalsIgnoreCase("true") && !save.equalsIgnoreCase("false")) {
            throw new IllegalArgumentException("savePackets must be true or false");
        }
        c.savePackets = Boolean.parseBoolean(save);
        c.maxPrintableBytes = number(p, "maxPrintableBytes", c.maxPrintableBytes, 0, 65536);
        c.apkPath = value(p, "apkPath", c.apkPath);
        c.scanOutput = value(p, "scanOutput", c.scanOutput);
        return c;
    }

    private static String value(Properties p, String key, String fallback) {
        String raw = p.getProperty(key, fallback);
        if (raw.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid control character in " + key);
        }
        return raw.trim();
    }

    private static String required(Properties p, String key, String fallback) {
        String s = value(p, key, fallback);
        if (s.isBlank()) throw new IllegalArgumentException(key + " cannot be empty");
        return s;
    }

    private static int number(Properties p, String key, int fallback, int min, int max) {
        try {
            int n = Integer.parseInt(value(p, key, String.valueOf(fallback)));
            if (n >= min && n <= max) return n;
        } catch (NumberFormatException ignored) {
            // Report the field and the expected range, never the supplied value.
        }
        throw new IllegalArgumentException(key + " must be between " + min + " and " + max);
    }

    public String getHost() { return host; }
    public int getPort() { return port; }
    public String getMode() { return mode; }
    public String getTargetHost() { return targetHost; }
    public int getTargetPort() { return targetPort; }
    public String getMockDir() { return mockDir; }
    public int getDefaultHttpStatus() { return defaultHttpStatus; }
    public String getDefaultHttpContentType() { return defaultHttpContentType; }
    public String getLogDir() { return logDir; }
    public boolean isSavePackets() { return savePackets; }
    public int getMaxPrintableBytes() { return maxPrintableBytes; }
    public String getApkPath() { return apkPath; }
    public String getScanOutput() { return scanOutput; }

    public void setHost(String host) {
        if (host == null || host.isBlank() || host.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid host");
        }
        this.host = host.trim();
    }

    // Port zero is reserved for ephemeral bindings in embedded tests.
    public void setPort(int port) {
        if (port < 0 || port > 65535) throw new IllegalArgumentException("Invalid port");
        this.port = port;
    }

    public void setMode(String mode) { this.mode = mode; }
}
