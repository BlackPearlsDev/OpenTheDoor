package openthedoor.core;

import openthedoor.config.ServerConfig;
import openthedoor.net.ListenerHandle;
import openthedoor.net.http.HttpListenServer;
import openthedoor.net.proxy.TcpProxyServer;
import openthedoor.net.tcp.TcpListenServer;
import openthedoor.scan.UniversalAnalyzer;
import openthedoor.scan.Analysis;
import openthedoor.scan.ScanResult;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;

/** Shared entry points. All operations here can block; desktop callers use workers. */
public final class Workbench {
    private Workbench() {}

    public static final String VERSION = Objects.requireNonNullElse(
            Workbench.class.getPackage().getImplementationVersion(), "3.0.0-dev.9.5");

    public static ScanResult analyze(Path source) throws IOException {
        return ScanResult.from(new UniversalAnalyzer().analyze(source,Analysis.Options.DEFAULT,n -> {}),source);
    }

    public static ScanResult analyzeAndSave(ServerConfig config, Path propertiesFile) throws IOException {
        if (config.getApkPath().isBlank() || config.getScanOutput().isBlank()) {
            throw new IllegalArgumentException("Set apkPath and scanOutput.");
        }
        Path source = Path.of(config.getApkPath());
        Path report = Path.of(config.getScanOutput());
        if (Files.exists(report) && (Files.isSameFile(source, report)
                || (Files.exists(propertiesFile) && Files.isSameFile(propertiesFile, report)))) {
            throw new IOException("Choose a report path different from your archive and configuration.");
        }
        ScanResult result = analyze(source);
        result.writeMarkdown(report.toString());
        return result;
    }

    public static ListenerHandle listen(ServerConfig c) throws InterruptedException {
        return switch (c.getMode().toLowerCase(Locale.ROOT)) {
            case "auto", "tcp", "listen", "tcp-listen" -> new TcpListenServer(c).bind();
            case "http", "http-listen" -> new HttpListenServer(c).bind();
            case "proxy", "tcp-proxy" -> new TcpProxyServer(c).bind();
            default -> throw new IllegalArgumentException("Unknown listener mode. See --help.");
        };
    }
}
