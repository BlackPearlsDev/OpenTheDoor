package openthedoor.capture;

import java.sql.Connection;
import java.sql.SQLException;

/** Part of the workspace migration. Schema changes and transaction ownership belong to that migration. */
public final class CaptureSchema {
    private CaptureSchema() {}

    public static void create(Connection db) throws SQLException {
        try (var sql = db.createStatement()) {
            sql.execute("""
                    CREATE TABLE IF NOT EXISTS sessions (
                      id TEXT PRIMARY KEY NOT NULL, project_id TEXT NOT NULL, name TEXT NOT NULL, mode TEXT NOT NULL,
                      started_at INTEGER NOT NULL, ended_at INTEGER, status TEXT NOT NULL,
                      connections INTEGER NOT NULL DEFAULT 0, received INTEGER NOT NULL DEFAULT 0,
                      recorded INTEGER NOT NULL DEFAULT 0, incomplete INTEGER NOT NULL DEFAULT 0,
                      rejected INTEGER NOT NULL DEFAULT 0, bytes INTEGER NOT NULL DEFAULT 0,
                      raw INTEGER NOT NULL DEFAULT 0, error TEXT NOT NULL DEFAULT ''
                    )""");
            sql.execute("CREATE INDEX IF NOT EXISTS sessions_start ON sessions(started_at DESC, id)");
            sql.execute("""
                    CREATE TABLE IF NOT EXISTS connections (
                      session_id TEXT NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,
                      id INTEGER NOT NULL, opened_at INTEGER NOT NULL, closed_at INTEGER,
                      PRIMARY KEY(session_id, id)
                    ) WITHOUT ROWID""");
            sql.execute("""
                    CREATE TABLE IF NOT EXISTS network_events (
                      session_id TEXT NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,
                      seq INTEGER NOT NULL, connection_id INTEGER NOT NULL, at INTEGER NOT NULL,
                      direction TEXT NOT NULL, kind TEXT NOT NULL, size INTEGER NOT NULL, payload BLOB,
                      PRIMARY KEY(session_id, seq)
                    ) WITHOUT ROWID""");
        }
    }

    /** Called under exclusive workspace ownership only. Leave unknown end times and losses unknown. */
    public static void recover(Connection db) throws SQLException {
        try (var sql = db.createStatement()) {
            sql.executeUpdate("UPDATE sessions SET status='INTERRUPTED', error='INTERRUPTED' WHERE status='ACTIVE'");
        }
    }
}
