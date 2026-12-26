package openthedoor.diagnostic;

import java.io.IOException;
import java.io.File;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Presence checks only. Does not launch ADB, contact clients or start packet capture. */
public final class LocalChecks {
    public record Environment(String javaVersion, boolean adb, boolean npcap) {}
    public enum Port { AVAILABLE, BUSY, UNAVAILABLE }
    private LocalChecks() {}

    public static Environment environment() {
        return detect(System.getenv(), File.separatorChar == '\\');
    }

    static Environment detect(Map<String, String> env, boolean windows) {
        String exe = windows ? "adb.exe" : "adb";
        boolean adb = Arrays.stream(env.getOrDefault("PATH", "").split(Pattern.quote(File.pathSeparator)))
                .anyMatch(dir -> exists(dir, exe))
                || Stream.of("ANDROID_HOME", "ANDROID_SDK_ROOT").anyMatch(k -> exists(env.get(k), "platform-tools", exe))
                || exists(env.get("LOCALAPPDATA"), "Android", "Sdk", "platform-tools", exe);
        boolean npcap = windows && exists(env.get("SystemRoot"), "System32", "Npcap", "wpcap.dll");
        return new Environment(Runtime.version().toString(), adb, npcap);
    }

    private static boolean exists(String dir, String... path) {
        if (dir == null || dir.isBlank()) return false;
        try {
            return Files.isRegularFile(Path.of(dir, path));
        } catch (InvalidPathException | SecurityException ignored) {
            return false;
        }
    }

    /** Brief bind and release at the user's request. Success is a point-in-time result. */
    public static Port testPort(int port) {
        if (port < 1 || port > 65535) throw new IllegalArgumentException("Port must be 1–65535");
        try (var socket = new ServerSocket()) {
            socket.setReuseAddress(false);
            socket.bind(new InetSocketAddress("127.0.0.1", port));
            return Port.AVAILABLE;
        } catch (java.net.BindException e) {
            return Port.BUSY;
        } catch (IOException | SecurityException e) {
            return Port.UNAVAILABLE;
        }
    }
}
