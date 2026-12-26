package openthedoor.desktop;

import openthedoor.capture.CaptureTarget;
import openthedoor.capture.Observation;
import openthedoor.capture.PeerInfo;
import openthedoor.config.ServerConfig;
import openthedoor.core.Workbench;
import openthedoor.log.SessionLogger;
import openthedoor.network.*;
import openthedoor.scan.Analysis;
import openthedoor.storage.*;

import java.nio.ByteBuffer;
import java.nio.file.*;
import java.security.MessageDigest;
import java.sql.*;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Cross-version control. Compile once with dev.5, run in two JVMs. No sockets or real captures. */
public final class DiscoveryUpgrade {
    private static final Set<String> DISCOVERY = Set.of("captures", "capture_interfaces", "capture_packets",
            "capture_flows", "capture_dns", "capture_tls", "capture_processes", "capture_names",
            "capture_issues", "capture_matches", "capture_reviews");
    private static final Map<String, String> FAULTS = Map.of(
            "events", "DELETE FROM event_details WHERE (session_id,seq) IN (SELECT session_id,seq FROM event_details LIMIT 1)",
            "peers", "DELETE FROM peer_details WHERE (session_id,id) IN (SELECT session_id,id FROM peer_details LIMIT 1)",
            "totals", "UPDATE sessions SET recorded=recorded+1 WHERE raw=1");
    private static final int[] SIZES = {1, 257, 4097, 32003};
    private static final String TITLE = "Échantillon 00.5";

    private static void require(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }

    private static byte[] payload(int index) {
        byte[] bytes = new byte[SIZES[index]];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) (i * 197 + index * 31 + (i >>> 8));
        return bytes;
    }

    private static String record(ProjectStore store, Project p, Transport transport, boolean raw) throws Exception {
        var settings = ListenerConfig.local(transport, raw ? 17883 : 17884);
        var data = new NetworkData(store, p);
        data.save(settings);
        data.checks(settings.id(), List.of(new Check("SYNTHETIC", "PASS", "Contrôle local")));
        var properties = new Properties();
        properties.setProperty("savePackets", Boolean.toString(raw));
        var config = ServerConfig.from(properties);
        config.setCapture(new CaptureTarget(p.database(), p.id(), p.quotaBytes()));
        var writer = new SessionLogger(config, transport.name().toLowerCase(Locale.ROOT) + "-listen");
        try (writer) {
            data.begin(writer.sessionId(), settings);
            var peer = new PeerInfo("127.0.0.1:51001", "127.0.0.1:" + settings.port(), "", "", "");
            long connection = writer.openConnection(peer);
            for (int i = 0; i < SIZES.length; i++) {
                var obs = new Observation("DATA", "test-" + i, "BINARY", "UNKNOWN", "SYNTHETIC", "UNKNOWN");
                require(writer.observe(connection, i % 2 == 1, obs, payload(i)) == i + 1, "Admission");
            }
            writer.closeConnection(connection, peer);
        }
        require(writer.stats().recorded() == SIZES.length && writer.droppedEvents() == 0, "Flush");
        new Sessions(p).rename(writer.sessionId(), raw ? "Octets" : "Métadonnées");
        return writer.sessionId();
    }

    private static void create(Path home, Preferences prefs) throws Exception {
        try (var store = new ProjectStore(home.resolve("workspace"))) {
            var p = store.create(TITLE, "Description");
            p = store.update(p, TITLE, p.description(), "Mémo", "Hypothèse", 64L << 20);
            p = store.listener(p, "http-listen", 17883, "mock-test");
            var other = store.archive(store.create("Archived", "Independent"), true);
            var run = new Research(store, p).analyze(null, Analysis.Options.DEFAULT, n -> {});
            var endpoint = store.endpoints(p, "", "", "value", true, 0, 1).getFirst();
            store.annotate(p, endpoint.id(), "TEST", "À vérifier");
            var inquiries = new Inquiries(store, p);
            long inquiry = inquiries.pin(run.id(), 0, "Investigation");
            inquiries.save(inquiry, "Investigation", "Lien privé", "POSSIBLE", true);
            var data = new NetworkData(store, p);
            data.link(inquiry, record(store, p, Transport.TCP, true), 1);
            data.link(inquiry, record(store, p, Transport.UDP, false), 2);
            require(prefs.change(true, true) && prefs.remember(store.root(), p.id()), "Save preferences");
            Files.copy(home.resolve("desktop.properties"), home.resolve("original.properties"));
            store.backup(p, home.resolve("manual.sqlite"));
            verifyProject(store, store.open(p.id()));
            for (var project : List.of(p, other)) {
                try (var db = store.connect(project)) {
                    var baseline = snapshot(db, 6, project.id());
                    Files.writeString(home.resolve(project.id() + ".expected"), baseline);
                    Files.writeString(home.resolve(project.id() + ".identity"), identity(db));
                    System.out.printf("PASS snapshot archived=%s history=%d%n", project.archived(), baseline.lines().count());
                }
            }
            for (var fault : FAULTS.entrySet()) {
                Path bad = home.resolve(fault.getKey()).resolve("projects").resolve(p.id()).resolve("project.sqlite");
                Files.createDirectories(bad.getParent());
                Files.copy(home.resolve("manual.sqlite"), bad);
                try (var db = DriverManager.getConnection("jdbc:sqlite:" + bad.toUri().toASCIIString() + "?mode=rw");
                     var s = db.createStatement()) {
                    require(s.executeUpdate(fault.getValue()) == 1, "Fault injection " + fault.getKey());
                    physicalIntegrity(db);
                }
            }
            Files.writeString(home.resolve("fixture.ids"), p.id() + "\n" + other.id());
            System.out.printf("PASS create %s schema=6 projects=2 facts=%d endpoints=%d listeners=2 peers=2 events=8%n",
                    Workbench.VERSION, run.data().facts().size(), store.endpointCount(p, "", ""));
        }
    }

    private static void verifyProject(ProjectStore store, Project p) throws Exception {
        require(store.integrity(p) && p.port() == 17883 && p.mode().equals("http-listen") && p.quotaBytes() == 64L << 20
                && p.notes().equals("Mémo") && p.hypotheses().equals("Hypothèse"), "Project settings");
        require(store.endpoints(p, "", "TEST", "value", true, 0, 1).getFirst()
                .annotation().equals("À vérifier"), "Annotation");
        var research = new Research(store, p);
        var run = research.load(research.runs().getFirst().id());
        require(!run.data().facts().isEmpty() && !store.report(p, run.id()).isBlank(), "Analysis");
        var inquiries = new Inquiries(store, p);
        var inquiry = inquiries.list().getFirst();
        var links = inquiries.links(inquiry.id());
        require(inquiry.pinned() && inquiry.status().equals("POSSIBLE") && inquiry.note().equals("Lien privé")
                && links.size() == 3 && links.getFirst().run() == run.id() && links.getFirst().position() == 0,
                "Investigation");
        var totals = new Sessions(p).totals();
        require(totals.sessions() == 2 && totals.events() == 8 && totals.missing() == 0, "Session count");
        try (var service = new NetworkService(store, p)) {
            service.load();
            require(!service.active() && service.listeners().size() == 2, "Listener startup");
            var kinds = EnumSet.of(Transport.TCP, Transport.UDP);
            var observations = service.links(inquiry.id());
            require(observations.size() == 2, "Observation links");
            for (var view : service.listeners()) {
                var cfg = view.config();
                boolean raw = cfg.transport() == Transport.TCP;
                require(kinds.remove(cfg.transport()) && cfg.port() == (raw ? 17883 : 17884)
                        && cfg.host().equals("127.0.0.1"), "Listener settings");
                var history = service.history(cfg.id());
                require(history.size() == 1, "Listener history");
                var row = history.getFirst();
                require(row.status().equals("COMPLETE") && row.connections() == 1 && row.recorded() == SIZES.length
                        && row.bytes() == Arrays.stream(SIZES).sum() && row.raw() == raw
                        && row.name().equals(raw ? "Octets" : "Métadonnées"), "Session accounting");
                require(observations.contains(new ObservationLink(inquiry.id(), row.id(), raw ? 1 : 2)), "Observation");
                var events = service.events(row.id(), 0, 0);
                require(events.size() == SIZES.length, "Event count");
                for (int i = 0; i < SIZES.length; i++) {
                    var e = events.get(i);
                    require(e.listener().equals(cfg.id()) && e.transport() == cfg.transport() && e.seq() == i + 1
                            && e.metadata().equals("test-" + i) && e.size() == SIZES[i] && e.sent() == (i % 2 == 1)
                            && e.alternatives().equals("UNKNOWN") && e.preview() == null, "Event detail");
                    require(Arrays.equals(service.payload(row.id(), e.seq(), 0, 65536), raw ? payload(i) : null),
                            "Payload " + i);
                }
            }
        }
        try (var db = store.connect(p)) {
            require(scalar(db, "SELECT count(*) FROM peer_details WHERE remote='127.0.0.1:51001'").equals("2"), "Peers");
            require(scalar(db, "SELECT count(*) FROM listener_checks WHERE item='SYNTHETIC'").equals("2"), "Checks");
        }
    }

    private static String scalar(Connection db, String sql) throws SQLException {
        try (var stmt = db.createStatement(); var r = stmt.executeQuery(sql)) {
            require(r.next(), sql);
            return r.getString(1);
        }
    }

    private static String identity(Connection db) throws SQLException {
        return scalar(db, "SELECT id||'|'||name||'|'||modified||'|'||archived FROM projects");
    }

    private static void physicalIntegrity(Connection db) throws SQLException {
        require(scalar(db, "PRAGMA integrity_check").equals("ok")
                && scalar(db, "SELECT count(*) FROM pragma_foreign_key_check").equals("0"), "Database integrity");
    }

    /** Hash all old table contents independently of page layout. Restored identities change by design. */
    private static String snapshot(Connection db, int schema, String id) throws Exception {
        require(scalar(db, "PRAGMA user_version").equals(Integer.toString(schema)), "Schema version");
        physicalIntegrity(db);
        require(scalar(db, "SELECT id FROM projects").equals(id)
                && scalar(db, "SELECT count(*) FROM sessions WHERE project_id<>(SELECT id FROM projects)").equals("0"),
                "Project identity");
        var tables = new TreeSet<String>();
        try (var stmt = db.createStatement(); var rows = stmt.executeQuery(
                "SELECT name FROM sqlite_schema WHERE type='table' AND name NOT GLOB 'sqlite_*'")) {
            while (rows.next()) tables.add(rows.getString(1));
        }
        for (String name : DISCOVERY) {
            require(tables.remove(name) == (schema == 7), "Discovery schema " + name);
            if (schema == 7) require(scalar(db, "SELECT count(*) FROM " + name).equals("0"), "Invented observation");
        }
        require(tables.containsAll(Set.of("listener_settings", "listener_sessions", "peer_details", "event_details",
                "inquiry_events", "listener_checks")), "Missing network table");
        var result = new StringBuilder();
        for (String table : tables) {
            require(table.matches("[a-z_]+"), "Unexpected table");
            var digest = MessageDigest.getInstance("SHA-256");
            try (var stmt = db.createStatement()) {
                int columns = Integer.parseInt(scalar(db, "SELECT count(*) FROM pragma_table_info('" + table + "')"));
                String definition = scalar(db, "SELECT sql FROM sqlite_schema WHERE name='" + table + "'");
                digest.update(definition.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                String order = IntStream.rangeClosed(1, columns).mapToObj(Integer::toString).collect(Collectors.joining(","));
                try (var r = stmt.executeQuery("SELECT * FROM " + table + " ORDER BY " + order)) {
                    var meta = r.getMetaData();
                    while (r.next()) {
                        for (int i = 1; i <= columns; i++) {
                            String column = meta.getColumnName(i);
                            if (table.equals("projects") && Set.of("id","name","modified","archived").contains(column)) continue;
                            if (table.equals("sessions") && column.equals("project_id")) continue;
                            byte[] value = r.getBytes(i);
                            digest.update(ByteBuffer.allocate(4).putInt(value == null ? -1 : value.length).array());
                            if (value != null) digest.update(value);
                        }
                    }
                }
            }
            result.append(table).append('=').append(HexFormat.of().formatHex(digest.digest())).append('\n');
        }
        return result.toString();
    }

    private static Connection readOnly(Path file) throws SQLException {
        return DriverManager.getConnection("jdbc:sqlite:" + file.toUri().toASCIIString() + "?mode=ro&immutable=1");
    }

    private static void upgrade(Path home, Preferences prefs) throws Exception {
        var ids = Files.readAllLines(home.resolve("fixture.ids"));
        require(prefs.readable() && prefs.french() && prefs.light() && prefs.workspace().equals(home.resolve("workspace"))
                && prefs.lastProject(prefs.workspace()).equals(ids.getFirst()), "Preferences");
        var backupDir = prefs.workspace().resolve("backups");
        try (var initial = Files.list(backupDir)) { require(initial.findAny().isEmpty(), "Unexpected old backup"); }
        var restoredIds = new HashMap<String, String>();
        try (var store = new ProjectStore(prefs.workspace())) {
            require(store.unavailableProjects() == 0 && store.list().size() == 2, "Project count");
            for (String id : ids) {
                var p = store.open(id);
                boolean active = id.equals(ids.getFirst());
                require(p.archived() != active && p.name().equals(active ? TITLE : "Archived"), "Project metadata");
                String expected = Files.readString(home.resolve(id + ".expected"));
                String originalIdentity = Files.readString(home.resolve(id + ".identity"));
                try (var db = store.connect(p)) {
                    require(identity(db).equals(originalIdentity), "In-place identity");
                    require(snapshot(db, 7, id).equals(expected), "In-place migration");
                }
                Path backup;
                try (var list = Files.list(backupDir)) {
                    backup = list.filter(f -> f.getFileName().toString().startsWith(id + "-before-v7-")).findFirst().orElseThrow();
                }
                for (Path source : active ? List.of(backup, home.resolve("manual.sqlite")) : List.of(backup)) {
                    byte[] original = Files.readAllBytes(source);
                    try (var db = readOnly(source)) {
                        require(snapshot(db, 6, id).equals(expected), "Backup contents");
                        require(identity(db).equals(originalIdentity), "Backup metadata");
                    }
                    String title = "Restored " + store.list().size();
                    var restored = store.restore(source, title);
                    require(!restored.id().equals(id) && restored.name().equals(title) && !restored.archived()
                            && Arrays.equals(original, Files.readAllBytes(source)), "Restore isolation");
                    try (var db = store.connect(restored)) {
                        require(snapshot(db, 7, restored.id()).equals(expected), "Restored tables");
                    }
                    if (active) verifyProject(store, restored);
                    restoredIds.put(restored.id(), id);
                }
                if (active) verifyProject(store, p);
            }
        }
        try (var store = new ProjectStore(prefs.workspace()); var backups = Files.list(backupDir)) {
            require(store.list().size() == 5 && store.unavailableProjects() == 0 && backups.count() == 2, "Reopen");
            for (var p : store.list()) {
                var oldId = restoredIds.getOrDefault(p.id(), p.id());
                String expected = Files.readString(home.resolve(oldId + ".expected"));
                try (var db = store.connect(p)) {
                    require(snapshot(db, 7, p.id()).equals(expected), "Reopened tables");
                    if (ids.contains(p.id()))
                        require(identity(db).equals(Files.readString(home.resolve(p.id() + ".identity"))), "Reopened identity");
                }
                if (oldId.equals(ids.getFirst())) verifyProject(store, p);
            }
        }
        require(Files.mismatch(home.resolve("desktop.properties"), home.resolve("original.properties")) == -1, "Preferences changed");
        for (String fault : FAULTS.keySet()) {
            Path bad = home.resolve(fault);
            Path file = bad.resolve("projects").resolve(ids.getFirst()).resolve("project.sqlite");
            var original = Files.readAllBytes(file);
            try (var store = new ProjectStore(bad); var backups = Files.list(bad.resolve("backups"))) {
                require(store.unavailableProjects() == 1 && store.list().isEmpty() && backups.findAny().isEmpty(),
                        "Invalid backup " + fault);
            }
            try (var db = readOnly(file)) {
                physicalIntegrity(db);
                require(scalar(db, "PRAGMA user_version").equals("6"), "Invalid source migrated");
                require(scalar(db, "SELECT count(*) FROM sqlite_schema WHERE name GLOB 'capture*'").equals("0"),
                        "Partial migration " + fault);
            }
            require(Arrays.equals(original, Files.readAllBytes(file)), "Invalid source modified");
            System.out.printf("PASS fault=%s unchanged=true backups=0 schema=6%n", fault);
        }
        System.out.printf("PASS upgrade %s schema=7 backups=2 restores=3 reopened=5 sessions=2 bytes=%d withheld=%d tablesAdded=%d%n",
                Workbench.VERSION, Arrays.stream(SIZES).sum(), SIZES.length, DISCOVERY.size());
    }

    public static void main(String[] args) throws Exception {
        Path home = Path.of(System.getenv("OPENTHEDOOR_HOME")).toAbsolutePath().normalize();
        require(home.startsWith(Path.of("out/dev6-migration").toAbsolutePath().normalize()), "Use a fresh home under out/dev6-migration/");
        require(args.length == 1, "create or upgrade");
        boolean create = args[0].equals("create");
        require(create || args[0].equals("upgrade"), "create or upgrade");
        require(Workbench.VERSION.equals(create ? "3.0.0-dev.5" : "3.0.0-dev.6"), "Wrong build " + Workbench.VERSION);
        if (create) Files.createDirectory(home);
        else require(Files.isRegularFile(home.resolve("fixture.ids")), "Missing generated fixture");
        var prefs = new Preferences(home.resolve("desktop.properties"));
        if (create) create(home, prefs); else upgrade(home, prefs);
    }
}
