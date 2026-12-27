package openthedoor.scan;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipOutputStream;
import openthedoor.android.AndroidDevices;
import openthedoor.android.AndroidLive;
import openthedoor.android.AndroidPlan;
import openthedoor.inspection.ObservationPlan;

/** Lab-only analysis and optional preflight. Does not install, launch or capture an app. */
public final class Preflight93 {
    private static final String GAME = "org.openthedoor.lab.game";
    private static final String OTHER = "org.openthedoor.lab.other";
    private static final Analysis.Options OPT =
            new Analysis.Options(new ScanLimits(1<<20, 2<<20, 128, 2, 2048), 1024, 4, true, true, true, "");

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    private static AndroidPlan.Game scan(Path input, String expected, String nestedDigest) throws IOException {
        var result = new UniversalAnalyzer().analyze(input, OPT, n -> {});
        var game = AndroidPlan.game(result);
        boolean single = nestedDigest.isEmpty();
        check(result.format().equals(single ? "APK" : "XAPK") && ObservationPlan.from(result).android(),
                "Unexpected observation plan");
        check(expected.equals(game.packageName()) && game.installable() == single, "Unexpected lab identity");
        check(game.sha256().equals(UniversalAnalyzer.fingerprint(input, OPT, n -> {})), "Lab file changed");
        if (!single) {
            check(result.artifacts().stream().anyMatch(a -> a.path().equals("base.apk")
                    && a.sha256().equals(nestedDigest)), "Nested APK digest mismatch");
            check(result.facts().stream().anyMatch(f -> f.key().equals("android.package")
                    && f.value().equals(expected) && f.path().equals("base.apk!/AndroidManifest.xml")),
                    "Missing manifest evidence");
        }
        System.out.printf("PASS %s package=%s version=%s code=%d sha256=%s%n",
                result.format(), game.packageName(), game.version(), game.code(), game.sha256());
        return game;
    }

    private static ZipEntry entry(String name) {
        var entry = new ZipEntry(name);
        entry.setTime(1700000000000L);
        return entry;
    }

    private static Path pack(Path output, String name, byte[] bytes) throws IOException {
        try (var zip = new ZipOutputStream(Files.newOutputStream(output, java.nio.file.StandardOpenOption.CREATE_NEW))) {
            if (name.equals("base.apk")) {
                zip.putNextEntry(entry("manifest.json"));
                zip.write("{}".getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            zip.putNextEntry(entry(name));
            zip.write(bytes);
            zip.closeEntry();
        }
        return output;
    }

    private static void rejected(Path file, String reason) throws IOException {
        try {
            new UniversalAnalyzer().analyze(file, OPT, n -> {});
            throw new AssertionError("Invalid archive accepted");
        } catch (ZipException expected) {
            check(reason.equals(expected.getMessage()), "Unexpected ZIP failure");
            System.out.println("PASS rejected " + file.getFileName());
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2 || !("--offline".equals(args[0]) || "--nox-probe".equals(args[0])))
            throw new IllegalArgumentException("--offline|--nox-probe NEW_DIRECTORY");
        var root = Files.createDirectory(Path.of(args[1]));
        var lab = Path.of("out/android-lab/nox");
        var input = lab.resolve("LabGame.apk");
        var game = scan(input, GAME, "");
        scan(lab.resolve("LabOther.apk"), OTHER, "");
        byte[] bytes;
        try (var in = Files.newInputStream(input, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            bytes = in.readNBytes((1<<20)+1);
        }
        check(bytes.length <= 1<<20, "Oversized lab input");
        var bundle = pack(root.resolve("LabGame.xapk"), "base.apk", bytes);
        scan(bundle, GAME, game.sha256());
        try {
            new UniversalAnalyzer().analyze(bundle, OPT, n -> Thread.currentThread().interrupt());
            throw new AssertionError("Cancellation ignored");
        } catch (InterruptedIOException cancelled) {
            check(Thread.currentThread().isInterrupted(), "Cancellation lost");
            System.out.println("PASS interrupted nested APK scan");
        } finally {
            Thread.interrupted();
        }
        rejected(pack(root.resolve("unsafe.zip"), "../bad", bytes), "Unsafe archive entry path");
        rejected(pack(root.resolve("oversized.zip"), "data.bin", new byte[(1<<20)+1]),
                "Archive entry size limit exceeded");
        if (!args[0].equals("--nox-probe")) return;
        var api = new AndroidDevices();
        var inventory = api.inventory(GAME);
        var devices = inventory.devices().stream().filter(d -> d.online() && d.label().equals("NoxPlayer")).toList();
        System.out.printf("Nox running=%b ADB available=%b accessible instances=%d%n",
                inventory.noxRunning(), inventory.adb(), devices.size());
        check(devices.size() == 1, "Need one local Nox lab instance");
        var device = devices.getFirst();
        var control = api.inspect(device.serial(), OTHER);
        check(control.online() && control.label().equals("NoxPlayer") && control.provider().equals(device.provider()),
                "Device or provider changed");
        System.out.printf("Android=%s SDK=%d LabGame=%s LabOther=%s PCAPdroid=%s version=%s code=%d preparation=%s%n",
                device.android(), device.sdk(), device.game().presence(), control.game().presence(),
                device.provider().presence(), device.provider().version(), device.provider().code(),
                AndroidPlan.step(game, inventory, device));
        AndroidLive.testConnection(device);
        System.out.println("PASS Nox loopback challenge. NOT TESTED per-application capture.");
    }
}
