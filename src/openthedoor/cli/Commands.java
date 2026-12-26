package openthedoor.cli;

import openthedoor.config.ServerConfig;
import openthedoor.core.Workbench;
import openthedoor.diagnostic.LocalChecks;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** No graphical dependencies. The launcher handles GUI requests. */
public final class Commands {
    private Commands() {}

    public static void doctor(String[] args) {
        if (args.length > 2) throw new IllegalArgumentException("Usage: --doctor [port]");
        int port = args.length == 2 ? Integer.parseInt(args[1]) : 8080;
        var env = LocalChecks.environment();
        var result = LocalChecks.testPort(port);
        System.out.printf("Java %s%nADB file: %b (optional)%nNpcap DLL: %b (optional)%n127.0.0.1:%d %s%n",
                env.javaVersion(), env.adb(), env.npcap(), port, result);
        if (result != LocalChecks.Port.AVAILABLE) {
            throw new IllegalStateException("Cannot bind this local port. Choose another port or check access.");
        }
    }

    public static ServerConfig configuration(String[] args, int offset, Path file) {
        if (args.length > offset + 3) throw new IllegalArgumentException("Too many arguments. See --help.");
        ServerConfig config = args.length <= offset && Files.notExists(file) ? new ServerConfig()
                : ServerConfig.load(file.toString());
        if (args.length > offset + 1) config.setHost(args[offset + 1]);
        if (args.length > offset + 2) {
            int port = Integer.parseInt(args[offset + 2]);
            if (port == 0) throw new IllegalArgumentException("Port must be 1–65535");
            config.setPort(port);
        }
        return config;
    }

    public static void run(ServerConfig config, Path configPath) throws IOException, InterruptedException {
        switch (config.getMode().toLowerCase(Locale.ROOT)) {
            case "apk", "apk-scan" -> {
                var result = Workbench.analyzeAndSave(config, configPath);
                System.out.println(result.toConsoleString());
                System.out.println("[SCAN] Report written to: " + config.getScanOutput());
            }
            default -> {
                if (!config.getHost().equals("127.0.0.1") && !config.getHost().equals("::1")) {
                    System.err.println("[CONFIG] Check access. This address may accept remote clients.");
                }
                if (config.isSavePackets()) System.err.println("[CONFIG] Raw recording enabled. Files may contain secrets.");
                Workbench.listen(config).runUntilStopped();
            }
        }
    }
}
