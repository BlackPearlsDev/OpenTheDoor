package openthedoor.storage;

import openthedoor.capture.CaptureSchema;

import java.nio.file.Path;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;

/** Project database schema, transaction boundaries and connection-local settings. */
final class Database {
    static final int VERSION = 12;
    private static final int APPLICATION = 0x4F544444; // OTDD
    private Database() {}

    @FunctionalInterface interface Operation<T> { T run(Connection db) throws SQLException; }
    @FunctionalInterface interface Mapper<T> { T read(ResultSet row) throws SQLException; }

    static Connection connect(Path file, boolean create) throws SQLException {
        var db = DriverManager.getConnection("jdbc:sqlite:" + file.toUri().toASCIIString() + (create ? "?mode=rwc" : "?mode=rw"));
        try (var s = db.createStatement()) {
            s.execute("PRAGMA busy_timeout=5000");
            s.execute("PRAGMA trusted_schema=OFF");
            s.execute("PRAGMA foreign_keys=ON");
            s.execute("PRAGMA synchronous=FULL");
            return db;
        } catch (SQLException failure) {
            db.close();
            throw failure;
        }
    }

    static void initialise(Connection db, boolean create) throws SQLException {
        initialise(db,create,null);
    }

    static void initialise(Connection db, boolean create, Path backup) throws SQLException {
        int current = (int) number(db, "PRAGMA user_version");
        if ((create && current != 0) || (!create && (current < 1 || current > VERSION
                || number(db, "PRAGMA application_id") != APPLICATION))) throw new SQLException("Unsupported project database");
        rejectActiveSchema(db);
        // Restore migrates a private staging copy. In-place upgrades require an intact private snapshot.
        if (backup!=null && current>0 && current<VERSION) {
            try {
                WorkspaceFiles.rejectLinks(backup);
                ProjectExchange.backup(db,backup);
            } catch (java.io.IOException ex) { throw new SQLException("Pre-migration backup failed",ex); }
        }
        if (!"wal".equalsIgnoreCase(one(db, "PRAGMA journal_mode=WAL", r -> r.getString(1)))) {
            throw new SQLException("WAL mode unavailable");
        }
        if (current < VERSION) migrate(db, current, VERSION);
    }

    static void migrate(Connection db, int current, int target) throws SQLException {
        transaction(db, c -> {
            try (var s = c.createStatement()) {
                for (int step = current + 1; step <= target; step++) {
                    switch (step) {
                        case 1 -> createProject(s);
                        case 2 -> createAnalysis(s);
                        case 3 -> CaptureSchema.create(c);
                        case 4 -> ResearchData.migrate(s);
                        case 5 -> {
                            s.execute("CREATE INDEX previous_roles ON inferred_roles(value,category)");
                            s.execute("CREATE INDEX endpoint_edits ON research_history(ref) WHERE kind='ENDPOINT'");
                            s.execute("ALTER TABLE observations ADD COLUMN analyzer TEXT NOT NULL DEFAULT ''");
                            s.execute("ALTER TABLE observations ADD COLUMN analyzer_version TEXT NOT NULL DEFAULT ''");
                        }
                        case 6 -> NetworkData.migrate(s);
                        case 7 -> DiscoverySchema.migrate(s);
                        case 8 -> InspectionSchema.migrate(s);
                        case 9 -> LabSchema.migrate(s);
                        case 10 -> ServerSchema.migrate(s);
                        case 11 -> ApplicationEvidence.migrate(s);
                        case 12 -> CaptureDiagnostics.migrate(s);
                        default -> throw new SQLException("Unknown migration");
                    }
                    s.execute("PRAGMA user_version=" + step);
                }
            }
            return null;
        });
    }

    private static void createProject(Statement s) throws SQLException {
        s.execute("PRAGMA application_id=" + APPLICATION);
        s.execute("""
                CREATE TABLE projects (
                    id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, description TEXT NOT NULL,
                    created INTEGER NOT NULL, modified INTEGER NOT NULL,
                    archived INTEGER NOT NULL DEFAULT 0 CHECK (archived IN (0,1)),
                    mode TEXT NOT NULL CHECK (mode IN ('tcp-listen','http-listen')),
                    port INTEGER NOT NULL CHECK (port BETWEEN 1 AND 65535),
                    mock_dir TEXT NOT NULL, quota_bytes INTEGER NOT NULL CHECK (quota_bytes >= 0)
                ) STRICT""");
        s.execute("""
                CREATE TABLE notes (
                    kind TEXT PRIMARY KEY CHECK (kind IN ('notes','hypotheses')),
                    body TEXT NOT NULL
                ) STRICT""");
        s.execute("""
                CREATE TABLE diagnostics (
                    id INTEGER PRIMARY KEY, created INTEGER NOT NULL, kind TEXT NOT NULL, result TEXT NOT NULL
                ) STRICT""");
    }

    private static void createAnalysis(Statement s) throws SQLException {
        s.execute("""
                CREATE TABLE artifacts (
                    id INTEGER PRIMARY KEY, path TEXT NOT NULL, sha256 TEXT NOT NULL CHECK (length(sha256)=64),
                    UNIQUE(path, sha256)
                ) STRICT""");
        s.execute("""
                CREATE TABLE analysis_runs (
                    id INTEGER PRIMARY KEY, artifact_id INTEGER REFERENCES artifacts(id),
                    file_name TEXT NOT NULL, created INTEGER NOT NULL, entry_count INTEGER NOT NULL,
                    expanded_bytes INTEGER NOT NULL, limited INTEGER NOT NULL CHECK (limited IN (0,1))
                ) STRICT""");
        s.execute("""
                CREATE TABLE endpoints (
                    id INTEGER PRIMARY KEY, value TEXT NOT NULL UNIQUE, domain TEXT NOT NULL,
                    port INTEGER CHECK (port BETWEEN 1 AND 65535), transport TEXT NOT NULL,
                    category TEXT NOT NULL, confidence TEXT NOT NULL, reason TEXT NOT NULL,
                    discovered INTEGER NOT NULL, annotation TEXT NOT NULL DEFAULT ''
                ) STRICT""");
        s.execute("CREATE INDEX endpoint_domain ON endpoints(domain)");
        s.execute("CREATE INDEX endpoint_category ON endpoints(category)");
        s.execute("CREATE INDEX endpoint_time ON endpoints(discovered)");
        s.execute("""
                CREATE TABLE findings (
                    run_id INTEGER NOT NULL REFERENCES analysis_runs(id) ON DELETE CASCADE,
                    endpoint_id INTEGER NOT NULL REFERENCES endpoints(id),
                    source TEXT NOT NULL, context TEXT NOT NULL, PRIMARY KEY(run_id,endpoint_id,source)
                ) WITHOUT ROWID, STRICT""");
        s.execute("CREATE INDEX findings_endpoint ON findings(endpoint_id,run_id)");
        s.execute("""
                CREATE TABLE reports (
                    run_id INTEGER PRIMARY KEY REFERENCES analysis_runs(id) ON DELETE CASCADE,
                    markdown TEXT NOT NULL
                ) STRICT""");
    }

    static void rejectActiveSchema(Connection db) throws SQLException {
        if (number(db, """
                SELECT count(*) FROM sqlite_schema
                WHERE type IN ('trigger','view') OR upper(ltrim(sql)) LIKE 'CREATE VIRTUAL TABLE%'""") != 0) {
            throw new SQLException("Unexpected project schema");
        }
    }

    static boolean integrity(Connection db) throws SQLException {
        if (!"ok".equals(one(db,"PRAGMA integrity_check", r -> r.getString(1)))
                || number(db,"SELECT EXISTS(SELECT 1 FROM pragma_foreign_key_check)") != 0
                || number(db,"SELECT count(*) FROM projects") != 1) return false;
        // v1/v2 have no capture tables. The backup must retain its pre-upgrade schema.
        if (number(db,"PRAGMA user_version")<3) return true;
        if(number(db,"PRAGMA user_version")>=10 && !ServerSchema.intact(db))return false;
        if(number(db,"PRAGMA user_version")>=9 && !LabSchema.intact(db))return false;
        if(number(db,"PRAGMA user_version")>=7 && !DiscoverySchema.intact(db))return false;
        // Every committed V2 observation and peer has exactly one private detail row.
        if (number(db,"PRAGMA user_version")>=6 && number(db,"""
                SELECT EXISTS(SELECT 1 FROM listener_sessions l JOIN sessions s ON l.session_id=s.id
                    WHERE s.recorded<>(SELECT count(*) FROM event_details d WHERE d.session_id=s.id)
                       OR s.connections<>(SELECT count(*) FROM peer_details p WHERE p.session_id=s.id))
                """)!=0) return false;
        // Check a single committed snapshot. SQLite can count BLOB bytes without copying them to Java.
        // Sequence gaps are possible for rejected events, including gaps before an interruption.
        return number(db, """
                WITH totals AS (
                    SELECT session_id, count(*) AS events, sum(size) AS bytes,
                           sum(payload IS NOT NULL) AS bodies, min(seq) AS first, max(seq) AS last,
                           sum(size<0 OR (payload IS NOT NULL AND
                               (typeof(payload)<>'blob' OR length(payload)<>size))) AS invalid
                    FROM network_events GROUP BY session_id
                )
                SELECT NOT EXISTS (
                    SELECT 1 FROM sessions s LEFT JOIN totals t ON t.session_id=s.id
                    WHERE s.project_id<>(SELECT id FROM projects)
                       OR s.recorded<>coalesce(t.events,0) OR s.bytes<>coalesce(t.bytes,0)
                       OR s.raw NOT IN (0,1) OR s.raw*s.recorded<>coalesce(t.bodies,0)
                       OR t.invalid>0 OR t.first<1
                       OR s.connections<>(SELECT count(*) FROM connections c WHERE c.session_id=s.id)
                       OR s.received<>s.recorded+s.rejected+s.incomplete OR s.rejected<0 OR s.incomplete<0
                       OR (s.status NOT IN ('ACTIVE','INTERRUPTED') AND t.last>s.received)
                )""") == 1;
    }

    static <T> T transaction(Connection db, Operation<T> operation) throws SQLException {
        db.setAutoCommit(false);
        boolean finished = false;
        try {
            T result = operation.run(db);
            db.commit();
            finished = true;
            return result;
        } catch (SQLException | RuntimeException | Error e) {
            try {
                db.rollback();
                finished = true;
            } catch (SQLException rollback) {
                e.addSuppressed(rollback);
            }
            throw e;
        } finally {
            // setAutoCommit(true) could commit a transaction whose rollback failed.
            if (finished) db.setAutoCommit(true);
        }
    }

    static PreparedStatement prepare(Connection db, String sql, Object... args) throws SQLException {
        var statement = db.prepareStatement(sql);
        try {
            for (int i = 0; i < args.length; i++) statement.setObject(i + 1, args[i]);
            return statement;
        } catch (SQLException e) {
            statement.close();
            throw e;
        }
    }

    static int execute(Connection db, String sql, Object... args) throws SQLException {
        try (var statement = prepare(db,sql,args)) { return statement.executeUpdate(); }
    }

    static <T> List<T> rows(Connection db, String sql, Mapper<T> mapper, Object... args) throws SQLException {
        try (var statement = prepare(db,sql,args); var rows = statement.executeQuery()) {
            List<T> result = new ArrayList<>();
            while (rows.next()) result.add(mapper.read(rows));
            return List.copyOf(result);
        }
    }

    static <T> T one(Connection db, String sql, Mapper<T> mapper, Object... args) throws SQLException {
        try (var statement = prepare(db,sql,args); var rows = statement.executeQuery()) {
            if (!rows.next()) throw new SQLException("Entry not found");
            return mapper.read(rows);
        }
    }

    static long number(Connection db, String sql, Object... args) throws SQLException {
        return one(db, sql, r -> r.getLong(1), args);
    }
}
