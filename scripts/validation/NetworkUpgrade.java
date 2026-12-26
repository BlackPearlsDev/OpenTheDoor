package openthedoor.desktop;

import openthedoor.capture.CaptureTarget;
import openthedoor.config.ServerConfig;
import openthedoor.core.Workbench;
import openthedoor.log.SessionLogger;
import openthedoor.log.TrafficDirection;
import openthedoor.scan.Analysis;
import openthedoor.storage.*;

import java.nio.ByteBuffer;
import java.nio.file.*;
import java.security.MessageDigest;
import java.sql.*;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Compile once against dev.4, then run in separate dev.4 and dev.5 JVMs. No listener is started. */
public final class NetworkUpgrade {
    private static final Set<String> NEW_TABLES = Set.of("listener_settings", "listener_sessions",
            "peer_details", "event_details", "inquiry_events", "listener_checks");
    private static final int[] SIZES = {1, 257, 4097, 131103};
    private static final String TITLE = "Échantillon 00.4";

    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static byte[] payload(int index) {
        byte[] bytes = new byte[SIZES[index]];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) (i * 197 + index * 31 + (i >>> 8));
        return bytes;
    }

    private static String capture(Project p, boolean raw) throws Exception {
        var properties = new Properties();
        properties.setProperty("savePackets", Boolean.toString(raw));
        var config = ServerConfig.from(properties);
        config.setCapture(new CaptureTarget(p.database(), p.id(), p.quotaBytes()));
        var writer = new SessionLogger(config, "synthetic");
        try (writer) {
            long connection = writer.openConnection();
            for (int i = 0; i < SIZES.length; i++) {
                var direction = i % 2 == 0 ? TrafficDirection.CLIENT_TO_SERVER : TrafficDirection.SERVER_TO_CLIENT;
                require(writer.tryLogPacket(connection, direction, "local", "local", payload(i)), "Admission");
            }
            writer.closeConnection(connection);
        }
        require(writer.stats().recorded() == SIZES.length && writer.droppedEvents() == 0, "Flush");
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
            String id = capture(p, true);
            capture(p, false);
            new Sessions(p).rename(id, "Binaire");
            var inquiries = new Inquiries(store, p);
            long inquiry = inquiries.pin(run.id(), 0, "Investigation");
            inquiries.save(inquiry, "Investigation", "Lien privé", "POSSIBLE", true);
            inquiries.session(inquiry, id);
            require(prefs.change(true, true) && prefs.remember(store.root(), p.id()), "Save preferences");
            Files.copy(home.resolve("desktop.properties"), home.resolve("original.properties"));
            store.backup(p, home.resolve("manual.sqlite"));
            for (var project : List.of(p, other)) {
                try (var db = store.connect(project)) {
                    Files.writeString(home.resolve(project.id() + ".expected"), snapshot(db, 5, project.id(), !project.archived()));
                    Files.writeString(home.resolve(project.id() + ".identity"), identity(db));
                }
            }
            verifyProject(store, store.open(p.id()));
            // A separate disposable copy tests rejection before migration on a logical integrity error.
            Path bad = home.resolve("invalid/projects").resolve(p.id()).resolve("project.sqlite");
            Files.createDirectories(bad.getParent());
            Files.copy(home.resolve("manual.sqlite"), bad);
            try (var db = DriverManager.getConnection("jdbc:sqlite:" + bad.toUri().toASCIIString() + "?mode=rw");
                 var s = db.createStatement()) {
                require(s.executeUpdate("UPDATE sessions SET recorded=recorded+1 WHERE raw=1") == 1, "Fault injection");
            }
            Files.writeString(home.resolve("fixture.ids"), p.id() + "\n" + other.id());
            System.out.printf("PASS create %s schema=5 projects=2 facts=%d endpoints=%d%n",
                    Workbench.VERSION, run.data().facts().size(), store.endpointCount(p, "", ""));
        }
    }

    private static void verifyProject(ProjectStore store, Project p) throws Exception {
        require(store.integrity(p) && p.port() == 17883 && p.mode().equals("http-listen")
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
                && links.size() == 2 && links.getFirst().run() == run.id() && links.getFirst().position() == 0,
                "Investigation");
        var sessions = new Sessions(p);
        var rows = sessions.list("", "", "started", true, 0, 10).rows();
        require(rows.size() == 2 && rows.stream().filter(Sessions.Summary::raw).count() == 1, "Session count");
        for (var row : rows) {
            require(row.status().equals("COMPLETE") && row.connections() == 1 && row.recorded() == SIZES.length
                    && row.bytes() == Arrays.stream(SIZES).sum(), "Session accounting");
            if (row.raw()) require(row.id().equals(links.getLast().session()) && row.name().equals("Binaire"), "Link");
            var events = sessions.events(row.id(), 0, 10).rows();
            require(events.size() == SIZES.length && events.stream().allMatch(e -> e.payload() == row.raw()), "Page");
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

    /** Hash all old table contents independently of page layout. Restored identities change by design. */
    private static String snapshot(Connection db, int schema, String id, boolean captures) throws Exception {
        require(scalar(db, "PRAGMA user_version").equals(Integer.toString(schema)), "Schema version");
        require(scalar(db, "PRAGMA integrity_check").equals("ok")
                && scalar(db, "SELECT count(*) FROM pragma_foreign_key_check").equals("0"), "Database integrity");
        require(scalar(db, "SELECT id FROM projects").equals(id)
                && scalar(db, "SELECT count(*) FROM sessions WHERE project_id<>(SELECT id FROM projects)").equals("0"),
                "Project identity");
        var tables = new TreeSet<String>();
        try (var stmt = db.createStatement(); var rows = stmt.executeQuery(
                "SELECT name FROM sqlite_schema WHERE type='table' AND name NOT GLOB 'sqlite_*'")) {
            while (rows.next()) tables.add(rows.getString(1));
        }
        for (String name : NEW_TABLES) {
            require(tables.remove(name) == (schema == 6), "Network schema " + name);
            if (schema == 6) require(scalar(db, "SELECT count(*) FROM " + name).equals("0"), "Synthetic backfill");
        }
        if (schema == 6) require(scalar(db,
                "SELECT count(*) FROM pragma_table_info('event_details') WHERE name='alternatives'").equals("1"),
                "Missing protocol alternatives");
        var result = new StringBuilder();
        for (String table : tables) {
            require(table.matches("[a-z_]+"), "Unexpected table");
            var digest = MessageDigest.getInstance("SHA-256");
            try (var stmt = db.createStatement()) {
                int columns = Integer.parseInt(scalar(db, "SELECT count(*) FROM pragma_table_info('" + table + "')"));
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
        try (var s = db.createStatement(); var r = s.executeQuery("""
                SELECT raw,seq,size,payload FROM network_events JOIN sessions ON sessions.id=network_events.session_id
                ORDER BY raw,seq""")) {
            int n = 0;
            while (r.next()) {
                int index = n % SIZES.length;
                boolean raw = n >= SIZES.length;
                require(r.getBoolean(1) == raw && r.getInt(2) == index + 1 && r.getInt(3) == SIZES[index]
                        && Arrays.equals(r.getBytes(4), raw ? payload(index) : null), "Original bytes " + n);
                n++;
            }
            require(n == (captures ? SIZES.length * 2 : 0), "Event count");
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
                    require(snapshot(db, 6, id, active).equals(expected), "In-place migration");
                }
                Path backup;
                try (var list = Files.list(backupDir)) {
                    backup = list.filter(f -> f.getFileName().toString().startsWith(id + "-before-v6-")).findFirst().orElseThrow();
                }
                for (Path source : active ? List.of(backup, home.resolve("manual.sqlite")) : List.of(backup)) {
                    byte[] original = Files.readAllBytes(source);
                    try (var db = readOnly(source)) {
                        require(snapshot(db, 5, id, active).equals(expected), "Backup contents");
                        require(identity(db).equals(originalIdentity), "Backup metadata");
                    }
                    String title = "Restored " + store.list().size();
                    var restored = store.restore(source, title);
                    require(!restored.id().equals(id) && restored.name().equals(title) && !restored.archived()
                            && Arrays.equals(original, Files.readAllBytes(source)), "Restore isolation");
                    try (var db = store.connect(restored)) {
                        require(snapshot(db, 6, restored.id(), active).equals(expected), "Restored tables");
                    }
                    if (active) verifyProject(store, restored);
                }
                if (active) verifyProject(store, p);
            }
        }
        try (var store = new ProjectStore(prefs.workspace()); var backups = Files.list(backupDir)) {
            require(store.list().size() == 5 && store.unavailableProjects() == 0 && backups.count() == 2, "Reopen");
            verifyProject(store, store.open(ids.getFirst()));
        }
        require(Files.mismatch(home.resolve("desktop.properties"), home.resolve("original.properties")) == -1, "Preferences changed");
        Path bad = home.resolve("invalid");
        try (var store = new ProjectStore(bad); var backups = Files.list(bad.resolve("backups"))) {
            require(store.unavailableProjects() == 1 && store.list().isEmpty() && backups.findAny().isEmpty(), "Invalid backup");
        }
        try (var db = readOnly(bad.resolve("projects").resolve(ids.getFirst()).resolve("project.sqlite"))) {
            require(scalar(db, "PRAGMA user_version").equals("5"), "Invalid source migrated");
            require(scalar(db, "SELECT count(*) FROM sqlite_schema WHERE name='listener_settings'").equals("0"),
                    "Partial migration");
        }
        System.out.printf("PASS upgrade %s schema=6 backups=2 restores=3 sessions=2 bytes=%d withheld=%d invalid=blocked%n",
                Workbench.VERSION, Arrays.stream(SIZES).sum(), SIZES.length);
    }

    public static void main(String[] args) throws Exception {
        Path home = Path.of(System.getenv("OPENTHEDOOR_HOME")).toAbsolutePath().normalize();
        require(home.startsWith(Path.of("out").toAbsolutePath().normalize()), "Use a fresh home under out/");
        require(args.length == 1, "create or upgrade");
        boolean create = args[0].equals("create");
        require(create || args[0].equals("upgrade"), "create or upgrade");
        require(Workbench.VERSION.equals(create ? "3.0.0-dev.4" : "3.0.0-dev.5"), "Wrong build " + Workbench.VERSION);
        if (create) Files.createDirectory(home);
        else require(Files.isRegularFile(home.resolve("fixture.ids")), "Missing generated fixture");
        var prefs = new Preferences(home.resolve("desktop.properties"));
        if (create) create(home, prefs); else upgrade(home, prefs);
    }
}
