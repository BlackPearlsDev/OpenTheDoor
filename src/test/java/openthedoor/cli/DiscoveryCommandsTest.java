package openthedoor.cli;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import openthedoor.discovery.nativecap.Npcap.Device;
import openthedoor.storage.ProjectStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

final class DiscoveryCommandsTest {
    @TempDir Path temp;
    private static final String SECRET = "private-marker-744";
    private Path workspace;
    private String project;
    private ByteArrayOutputStream output;

    @BeforeEach void fixture() {
        workspace = temp.resolve(SECRET + " workspace");
        try (var store = new ProjectStore(workspace)) {
            project = store.create(SECRET, "Local").id();
        }
    }

    private String[] args(String... action) {
        var args = new ArrayList<>(List.of("--capture", workspace.toString(), project));
        args.addAll(List.of(action));
        return args.toArray(String[]::new);
    }

    private String run(String... action) {
        output = new ByteArrayOutputStream();
        try (var out = new PrintStream(output, true, UTF_8)) {
            DiscoveryCommands.run(args(action), out, () -> fail("Unexpected native inventory"));
            return output.toString(UTF_8);
        } finally {
            assertFalse(output.toString(UTF_8).contains(SECRET));
        }
    }

    private String refused(String... action) {
        var failure = assertThrows(IllegalArgumentException.class, () -> run(action));
        assertFalse(failure.getMessage().contains(SECRET));
        return failure.getMessage();
    }

    private static String id(String result) {
        var matcher = Pattern.compile("\\bid=(\\d+) ").matcher(result);
        assertTrue(matcher.find(), result);
        return matcher.group(1);
    }

    @Test void localViewsRequireExplicitPrivateOutput() {
        var key = id(run("demo"));
        assertTrue(refused("view",key,"flows").contains("--private"));
        assertTrue(run("view",key,"flows","--private").contains("api.game.example"));
        assertTrue(run("view",key,"packets","10","--private").contains("\"rows\":[]"));
        assertTrue(run("correlate",key).contains("correlated=true"));
        refused("view",key,"not_a_table","--private");
    }

    @Test void demoReportsAndRawExportsUseTheSameProject() throws Exception {
        var result = run("demo");
        var id = id(result);
        assertTrue(result.contains("state=COMPLETE"));
        assertTrue(result.contains("observed=UNKNOWN dropped=UNKNOWN delivered=10 accepted=10 stored=10"));
        assertTrue(result.contains("rejected=0 incomplete=0 pending=0 truncated=0"));
        var history = run("history");
        assertEquals(id, id(history));
        assertTrue(history.contains("shown=1 limit=500"));
        assertTrue(history.contains("copy=true resumable=false rawAvailable=true"));
        assertFalse(history.contains("api.game.example"));
        for (String format : List.of("json", "csv", "markdown")) {
            Path file = temp.resolve(SECRET + (format.equals("markdown") ? ".md" : "." + format));
            refused("export", id, format, file.toString(), "--raw");
            assertFalse(Files.exists(file));
            assertTrue(run("export", id, format, file.toString()).contains("raw=false"));
            String report = Files.readString(file);
            assertFalse(report.isBlank());
            assertFalse(report.contains("api.game.example"));
            assertFalse(report.contains("198.51.100.42"));
            refused("export", id, format, file.toString());
            assertEquals(report, Files.readString(file));
        }
        for (String format : List.of("pcap", "pcapng")) {
            Path file = temp.resolve(SECRET + "." + format);
            assertTrue(refused("export", id, format, file.toString()).contains("--raw"));
            assertFalse(Files.exists(file));
            assertTrue(run("export", id, format, file.toString(), "--raw").contains("raw=true"));
            boolean copy = format.equals("pcapng");
            var imported = copy ? run("import", file.toString(), "--copy") : run("import", file.toString());
            var fileId = id(imported);
            assertNotEquals(id, fileId);
            assertTrue(imported.contains("stored=10"));
            String entry = run("history").lines().filter(s -> s.startsWith("id=" + fileId + " ")).findFirst().orElseThrow();
            assertTrue(entry.contains("copy=" + copy));
            Path second = temp.resolve("second." + format);
            if (copy) {
                Files.delete(file);
                run("export", fileId, format, second.toString(), "--raw");
                assertTrue(Files.size(second) > 0);
            } else {
                Files.writeString(file, SECRET);
                assertTrue(refused("export", fileId, format, second.toString(), "--raw").contains("CHANGED"));
                assertFalse(Files.exists(second));
            }
        }
        assertTrue(run("history").contains("shown=3"));
    }

    @Test void resumeRequiresAResumableFileWithTheSameFingerprint() throws Exception {
        var demo = id(run("demo"));
        refused("resume", demo);
        Path file = temp.resolve(SECRET + ".pcap");
        run("export", demo, "pcap", file.toString(), "--raw");
        var capture = id(run("import", file.toString()));
        refused("resume", capture);
        // Model cancellation just after the final committed batch, before the state update.
        for (boolean changed : List.of(false, true)) {
            try (var store = new ProjectStore(workspace);
                 var db = store.connect(store.open(project));
                 var stmt = db.prepareStatement("UPDATE captures SET state='CANCELLED' WHERE id=?")) {
                stmt.setString(1, capture);
                assertEquals(1, stmt.executeUpdate());
            }
            assertTrue(run("history").contains("resumable=true"));
            if (changed) {
                Files.writeString(file, SECRET);
                refused("resume", capture);
                assertTrue(output.toString(UTF_8).contains("issue=CHANGED"));
            } else {
                String resumed = run("resume", capture);
                assertEquals(capture, id(resumed));
                assertTrue(resumed.contains("state=COMPLETE"));
                assertTrue(resumed.contains("stored=10"));
            }
            assertTrue(run("history").contains("shown=2"));
        }
    }

    @Test void invalidOperationsDoNotStartJobsOrLoadAnAdapter() {
        for (var action : List.of(
                List.of("demo", "--raw"), List.of("resume", "0"), List.of("resume", "9999999999999999999"),
                List.of("unknown"), List.of("history", SECRET), List.of("import"), List.of("import", SECRET, "--raw"),
                List.of("export"), List.of("export", "1", SECRET, SECRET), List.of("export", "1", "json", SECRET, SECRET),
                List.of("live", SECRET, "tcp port 17883", "10"), List.of("live", SECRET, "tcp", "10", "--authorized"),
                List.of("live", SECRET, "", "10", "--authorized"), List.of("live", SECRET, "host " + SECRET, "10", "--authorized"),
                List.of("live", SECRET, "tcp port 17883 or udp", "10", "--authorized"),
                List.of("live", SECRET, "tcp port 17883", "0", "--authorized"),
                List.of("live", SECRET, "tcp port 17883", "86401", "--authorized"),
                List.of("live", SECRET, "tcp port 17883", "10", "--authorized", "--copy"))) {
            refused(action.toArray(String[]::new));
        }
        assertTrue(run("history").contains("shown=0"));
        refused("import", temp.resolve(SECRET + ".pcap").toString());
        assertTrue(output.toString(UTF_8).contains("issue=MISSING"));
        assertTrue(run("history").contains("shown=0"));
    }

    @Test void inventoryIsRedactedAndUnavailableOrAmbiguousDevicesAreRefused() {
        var local = new Device(SECRET, SECRET, SECRET, "LOOPBACK", List.of("127.0.0.1"), true, false, "UP", true);
        var absent = new Device(SECRET, SECRET, SECRET, "WIFI", List.of("192.0.2.1"), false, false, "DOWN", false);
        var output = new ByteArrayOutputStream();
        try (var out = new PrintStream(output, true, UTF_8)) {
            DiscoveryCommands.run(new String[]{"--capture", "interfaces"}, out,
                    () -> new DiscoveryCommands.Devices("READY", List.of(local, absent)));
            var text = output.toString(UTF_8);
            assertTrue(text.contains("device=- type=WIFI state=DOWN"));
            assertFalse(text.contains(SECRET));
            assertFalse(text.contains("192.0.2.1"));
            assertFalse(text.contains("127.0.0.1"));
            var matcher = Pattern.compile("device=(nic-[a-f0-9]{20}) type=LOOPBACK").matcher(text);
            assertTrue(matcher.find());
            var command = args("live", matcher.group(1), "tcp and host 127.0.0.1 and port 17883", "1", "--authorized");
            for (var inventory : List.of(new DiscoveryCommands.Devices("ABSENT", List.of()),
                    new DiscoveryCommands.Devices("READY", List.of(absent)),
                    new DiscoveryCommands.Devices("READY", List.of(local, local)))) {
                var failure = assertThrows(IllegalArgumentException.class,
                        () -> DiscoveryCommands.run(command, out, () -> inventory));
                assertFalse(failure.getMessage().contains(SECRET));
            }
        }
        assertTrue(run("history").contains("shown=0"));
    }

    private String cli(int expected, String... args) throws Exception {
        var command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("java.class.path"), "openthedoor.Main"));
        command.addAll(List.of(args));
        var log = temp.resolve("cli.log");
        var builder = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile());
        builder.environment().put("OPENTHEDOOR_HOME", temp.resolve("home").toString());
        var process = builder.start();
        try {
            assertTrue(process.waitFor(30, TimeUnit.SECONDS));
            var text = Files.readString(log);
            assertEquals(expected, process.exitValue(), text);
            assertFalse(text.contains(SECRET));
            return text;
        } finally {
            if (process.isAlive()) process.destroyForcibly().waitFor();
        }
    }

    @Test void launcherKeepsHistoricalRoutesAndUsesNonzeroStatusForFailures() throws Exception {
        var help = cli(0, "--help");
        assertTrue(help.contains("--capture interfaces"));
        assertTrue(help.contains("--network"));
        assertTrue(help.contains("--cli"));
        cli(0, "--network", workspace.toString(), project);
        Path archive = temp.resolve("sample.zip"), report = temp.resolve("report.md");
        try (var zip = new java.util.zip.ZipOutputStream(Files.newOutputStream(archive))) {
            zip.putNextEntry(new java.util.zip.ZipEntry("local.txt"));
            zip.write("https://api.game.example/".getBytes(UTF_8));
            zip.closeEntry();
        }
        var config = new java.util.Properties();
        config.setProperty("mode", "apk-scan");
        config.setProperty("apkPath", archive.toString());
        config.setProperty("scanOutput", report.toString());
        var file = temp.resolve("generated.properties");
        try (var writer = Files.newBufferedWriter(file, UTF_8)) { config.store(writer, null); }
        cli(0, "--cli", file.toString());
        assertTrue(Files.size(report) > 0);
        assertTrue(cli(0, args("demo")).contains("stored=10"));
        assertTrue(cli(1, args("live", SECRET, "tcp port 17883", "5")).contains("--authorized"));
        assertTrue(cli(1, args("import", temp.resolve(SECRET + ".pcap").toString())).contains("issue=MISSING"));
    }
}
