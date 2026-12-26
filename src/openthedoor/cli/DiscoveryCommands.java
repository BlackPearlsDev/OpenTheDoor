package openthedoor.cli;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import openthedoor.discovery.CaptureService;
import openthedoor.discovery.Discovery.Export;
import openthedoor.discovery.Discovery.Options;
import openthedoor.discovery.Discovery.Progress;
import openthedoor.discovery.nativecap.Npcap;
import openthedoor.discovery.nativecap.Npcap.Device;
import openthedoor.storage.CaptureJob;
import openthedoor.storage.ProjectStore;

/** Explicit project commands. No implicit capture, argument echo or private diagnostic text. */
public final class DiscoveryCommands {
    private DiscoveryCommands() {}

    private static final String USAGE = "Invalid capture arguments. See --help.";
    private static final Set<String> CODES = Set.of(
            "FILE","DEMO","LIVE","ACTIVE","CANCELLED","COMPLETE","ERROR","INTERRUPTED","LIMIT","PARTIAL",
            "UNSUPPORTED","ABSENT","DRIVER_STOPPED","PERMISSION","INCOMPATIBLE","LOAD_ERROR","READY","ENUMERATION",
            "ACTIVATE","FILTER","HEADER","INTERFACE","LINK","NONBLOCK","READ","SNAPLEN","DURATION","VOLUME",
            "BUSY","CHANGED","FINALIZE_FAILED","MISSING","NOT_RESUMABLE","QUOTA","SQLITE_FULL","STORAGE",
            "TRUNCATED_FILE","OUTPUT","RAW_DISABLED","SIZE","COUNT","POSITION","ARCHIVED","PCAP_SIGNATURE",
            "PCAP_TRUNCATED","PCAP_SINGLE_INTERFACE","PCAP_TIMESTAMP","PCAP_VERSION","PCAP_TIME_MISSING");
    private static final Set<String> TYPES = Set.of("LOOPBACK","ETHERNET","WIFI","WIRELESS","TUNNEL","PPP","VIRTUAL","OTHER");
    private static final Set<String> STATES = Set.of("UP","DOWN","UNKNOWN");

    record Devices(String status, List<Device> entries) {}
    @FunctionalInterface interface Inventory { Devices list() throws IOException; }
    @FunctionalInterface private interface Action { void execute(CaptureService service) throws Exception; }
    private static final class Failure extends IllegalArgumentException {
        Failure(String message) { super(message); }
    }

    public static void run(String[] args) {
        run(args, System.out, () -> new Devices(Npcap.status(), Npcap.devices()));
    }

    static void run(String[] args, PrintStream out, Inventory inventory) {
        try {
            if (args.length == 2 && args[1].equals("interfaces")) {
                list(out, inventory.list());
                return;
            }
            if (args.length < 4) throw new Failure(USAGE);
            // Reject invalid requests before opening a workspace, querying an adapter or migrating anything.
            Action action = parse(args, out, inventory);
            Path workspace = Path.of(args[1]).toAbsolutePath().normalize();
            String project = args[2];
            if (args[1].isBlank() || workspace.toString().startsWith("\\\\") || workspace.toString().startsWith("//")
                    || !project.matches("[a-f0-9-]{36}") || !UUID.fromString(project).toString().equals(project)
                    || !Files.isDirectory(workspace.resolve("projects"), LinkOption.NOFOLLOW_LINKS))
                throw new Failure("Check the local workspace and project ID.");
            try (var store = new ProjectStore(workspace);
                 var service = new CaptureService(store, store.open(project))) {
                action.execute(service);
            }
        } catch (Failure failure) {
            throw failure;
        } catch (IOException failure) {
            throw new Failure("Capture I/O failed. Code " + code(failure.getMessage()));
        } catch (Exception | LinkageError failure) {
            throw new Failure("Capture unavailable. Check workspace access, project ID and capture ID.");
        }
    }

    private static void list(PrintStream out, Devices devices) {
        out.printf(Locale.ROOT, "npcap=%s interfaces=%d%n", code(devices.status()), devices.entries().size());
        for (var d : devices.entries()) {
            out.printf(Locale.ROOT, "device=%s type=%s state=%s loopback=%s virtual=%s available=%s%n",
                    d.available() ? alias(d) : "-", TYPES.contains(d.type()) ? d.type() : "OTHER",
                    STATES.contains(d.state()) ? d.state() : "UNKNOWN", d.loopback(), d.virtual(), d.available());
        }
    }

    // A stable local selector avoids printing GUIDs or selecting by a changing inventory position.
    private static String alias(Device d) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(d.id().getBytes(StandardCharsets.UTF_8));
            return "nic-" + HexFormat.of().formatHex(hash, 0, 10);
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static String device(String selector, Inventory inventory) throws IOException {
        var devices = inventory.list();
        if (!devices.status().equals("READY")) throw new Failure("Npcap unavailable. Code " + code(devices.status()));
        var found = devices.entries().stream().filter(Device::available)
                .filter(d -> selector.equals(alias(d)) || selector.equals(d.id())).toList();
        if (found.size() != 1) throw new Failure("Select one available device from --capture interfaces.");
        return found.getFirst().id();
    }

    private static String id(String value) {
        if (value.matches("[1-9][0-9]{0,18}")) {
            try { return Long.toString(Long.parseLong(value)); }
            catch (NumberFormatException ignored) { /* Oversized capture ID. */ }
        }
        throw new Failure("Expected a positive capture ID.");
    }

    private static Action parse(String[] a, PrintStream out, Inventory inventory) {
        return switch (a[3]) {
            case "history" -> {
                if (a.length != 4) throw new Failure(USAGE);
                yield service -> {
                    var history = service.data().history();
                    out.printf(Locale.ROOT, "shown=%d limit=500%n", history.size());
                    for (var s : history) {
                        print(out, s.progress(), " warnings=" + s.warnings() + " copy=" + s.keepBytes()
                                + " resumable=" + s.resumable() + " rawAvailable=" + s.rawAvailable());
                    }
                };
            }
            case "demo" -> {
                if (a.length != 4) throw new Failure(USAGE);
                yield service -> execute(service, out, CaptureService::demo);
            }
            case "import" -> {
                if ((a.length != 5 && (a.length != 6 || !a[5].equals("--copy"))) || a[4].isBlank())
                    throw new Failure(USAGE);
                Path file = Path.of(a[4]);
                boolean copy = a.length == 6;
                yield service -> {
                    if (copy) out.println("Private packet bytes will be stored in this project.");
                    execute(service, out, s -> s.file(file, copy));
                };
            }
            case "correlate" -> {
                if (a.length != 5) throw new Failure(USAGE);
                String id = id(a[4]);
                yield service -> {
                    service.data().correlate(id);
                    out.println("id=" + id + " correlated=true");
                };
            }
            case "view" -> {
                if ((a.length != 7 && a.length != 8) || !"--private".equals(a[a.length - 1]))
                    throw new Failure("View requires --private. Local metadata can identify people and devices.");
                var id = id(a[4]);
                var view = openthedoor.discovery.Discovery.View.valueOf(a[5].toUpperCase(Locale.ROOT));
                int offset = a.length == 8 ? Integer.parseInt(a[6]) : 0;
                if (offset < 0) throw new Failure(USAGE);
                yield service -> {
                    service.data().summary(id);
                    var rows = service.data().page(id, view, openthedoor.discovery.Discovery.Filter.all(), offset, 100);
                    out.println(new com.google.gson.Gson().toJson(java.util.Map.of(
                            "columns",view.columns, "rows",rows, "offset",offset, "limit",100)));
                };
            }
            case "resume" -> {
                if (a.length != 5) throw new Failure(USAGE);
                String id = id(a[4]);
                yield service -> execute(service, out, s -> s.resume(id));
            }
            case "export" -> {
                if ((a.length != 7 && (a.length != 8 || !a[7].equals("--raw"))) || a[6].isBlank())
                    throw new Failure(USAGE);
                String id = id(a[4]);
                Export format;
                try { format = Export.valueOf(a[5].toUpperCase(Locale.ROOT)); }
                catch (IllegalArgumentException ex) { throw new Failure("Use json, csv, markdown, pcap or pcapng."); }
                boolean raw = format == Export.PCAP || format == Export.PCAPNG;
                if (raw != (a.length == 8)) throw new Failure("Use --raw only and always for PCAP and PCAPNG.");
                Path file = Path.of(a[6]);
                yield service -> {
                    if (raw) out.println("Private packet bytes may include credentials and identifying data.");
                    service.data().export(id, format, file, raw);
                    out.printf(Locale.ROOT, "id=%s exported=%s raw=%s%n", id, format, raw);
                };
            }
            case "live" -> {
                if (a.length != 8 || !a[7].equals("--authorized"))
                    throw new Failure("Live capture requires explicit --authorized and a targeted filter.");
                if (a[4].isBlank()) throw new Failure("Select one device from --capture interfaces.");
                String filter;
                try { filter = Npcap.validate(a[5]); }
                catch (IllegalArgumentException ex) { throw new Failure("Invalid targeted filter."); }
                if (!a[6].matches("[1-9][0-9]{0,4}") || Integer.parseInt(a[6]) > 86400)
                    throw new Failure("Duration must be 1–86400 seconds.");
                var limits = Options.defaults();
                var options = new Options(false, false, limits.snaplen(), Integer.parseInt(a[6]),
                        limits.maxBytes(), limits.partBytes());
                yield service -> {
                    var device = device(a[4], inventory);
                    out.printf(Locale.ROOT, "source=LIVE seconds=%d maxBytes=%d copy=false processes=false%n",
                            options.seconds(), options.maxBytes());
                    execute(service, out, s -> s.live(device, filter, options));
                };
            }
            default -> throw new Failure(USAGE);
        };
    }

    private static void execute(CaptureService service, PrintStream out, Function<CaptureService, CaptureJob> start) {
        // The JVM may exit as soon as the hook returns. Drain the writer and print the final counters here too.
        var finish = new Runnable() {
            private boolean printed;

            @Override public synchronized void run() {
                if (printed) return;
                service.close();
                var job = service.liveJob() != null ? service.liveJob() : service.fileJob();
                if (job != null) {
                    var progress = job.await();
                    String warnings = "UNKNOWN";
                    try { warnings = Long.toString(service.data().summary(progress.id()).warnings()); }
                    catch (RuntimeException ignored) { /* Job failed before its first commit. */ }
                    print(out, progress, " warnings=" + warnings);
                }
                printed = true;
            }
        };
        var hook = new Thread(finish, "capture-shutdown");
        Runtime.getRuntime().addShutdownHook(hook);
        Progress result;
        try {
            result = start.apply(service).await();
        } finally {
            finish.run();
            try { Runtime.getRuntime().removeShutdownHook(hook); }
            catch (IllegalStateException ignored) { /* JVM already stopping. */ }
        }
        boolean timed = result.state().equals("LIMIT") && result.issue().equals("DURATION");
        if (!(result.state().equals("COMPLETE") || timed) || result.rejected() != 0 || result.incomplete() != 0
                || result.truncated() != 0 || result.dropped() != null && result.dropped() > 0)
            throw new Failure("Capture did not complete cleanly. Check the final counters.");
    }

    private static String code(String value) {
        if (value == null) return "UNKNOWN";
        if (CODES.contains(value)) return value;
        return value.startsWith("PCAP_") ? "PCAP_ERROR" : "UNKNOWN";
    }

    private static void print(PrintStream out, Progress p, String extra) {
        out.printf(Locale.ROOT, "id=%s source=%s state=%s elapsedMs=%d observed=%s dropped=%s delivered=%d"
                        + " accepted=%d stored=%d bytes=%d rejected=%d incomplete=%d pending=%d truncated=%d"
                        + " pressure=%d flows=%d destinations=%d domains=%d issue=%s%s%n",
                p.id().matches("[0-9]{1,19}") ? p.id() : "UNKNOWN", code(p.source()), code(p.state()), p.elapsed(),
                p.observed() == null ? "UNKNOWN" : p.observed(), p.dropped() == null ? "UNKNOWN" : p.dropped(),
                p.delivered(), p.accepted(), p.stored(), p.bytes(), p.rejected(), p.incomplete(), p.pending(),
                p.truncated(), p.pressure(), p.flows(), p.destinations(), p.domains(),
                p.issue().isEmpty() ? "-" : code(p.issue()), extra);
    }
}
