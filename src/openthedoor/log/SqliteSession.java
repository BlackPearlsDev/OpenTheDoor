package openthedoor.log;

import openthedoor.capture.CaptureStats;
import openthedoor.capture.ProjectWrite;
import openthedoor.capture.CaptureTarget;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.List;

/** One connection confined to the session writer after initialization. */
final class SqliteSession implements SessionSink {
    private final Connection db;
    private final String id;
    private final CaptureTarget target;
    private final boolean raw;
    private final long quota;
    private final PreparedStatement insert;
    private final PreparedStatement open;
    private final PreparedStatement disconnect;
    private final PreparedStatement progress;
    private PreparedStatement detail, peer;

    static SqliteSession open(CaptureTarget target,String id,String mode,boolean raw)throws SQLException{
        try(var permit=ProjectWrite.acquire(target.database())){
            return new SqliteSession(target,id,mode,raw);
        }
    }

    private SqliteSession(CaptureTarget target, String id, String mode, boolean raw) throws SQLException {
        this.id = id;
        this.target = target;
        this.raw = raw;
        quota = target.quotaBytes();
        if (!Files.isRegularFile(target.database(), LinkOption.NOFOLLOW_LINKS)) {
            throw new SQLException("Capture database unavailable");
        }
        db = connect();
        boolean ready = false;
        try (Statement sql = db.createStatement()) {
            sql.execute("PRAGMA busy_timeout=5000");
            sql.execute("PRAGMA trusted_schema=OFF");
            sql.execute("PRAGMA foreign_keys=ON");
            sql.execute("PRAGMA synchronous=FULL");
            checkProject(db,target);
            insert = db.prepareStatement("""
                    INSERT INTO network_events(session_id,seq,connection_id,at,direction,kind,size,payload)
                    VALUES(?,?,?,?,?,?,?,?)""");
            open = db.prepareStatement("INSERT INTO connections(session_id,id,opened_at) VALUES(?,?,?)");
            disconnect = db.prepareStatement("UPDATE connections SET closed_at=? WHERE session_id=? AND id=?");
            progress = db.prepareStatement("""
                    UPDATE sessions SET recorded=recorded+?, received=received+?, bytes=bytes+?,
                    connections=connections+? WHERE id=? AND status='ACTIVE'""");
            try (var start = db.prepareStatement("""
                    INSERT INTO sessions(id,project_id,name,mode,started_at,status,raw)
                    VALUES(?,?,?,?,?,'ACTIVE',?)""")) {
                start.setString(1, id);
                start.setString(2, target.projectId());
                start.setString(3, mode + " " + id.substring(0, 8));
                start.setString(4, mode);
                start.setLong(5, System.currentTimeMillis());
                start.setInt(6, raw ? 1 : 0);
                start.executeUpdate();
            }
            ready = true;
        } finally {
            if (!ready) db.close();
        }
    }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection("jdbc:sqlite:" + target.database().toUri().toASCIIString() + "?mode=rw");
    }

    private static void checkProject(Connection db, CaptureTarget target) throws SQLException {
        // Standalone capture fixtures contain only the capture schema.
        try (var sql = db.createStatement();
             var tables = sql.executeQuery("SELECT 1 FROM sqlite_schema WHERE name='projects'")) {
            if (!tables.next()) return;
        }
        try (var sql = db.prepareStatement("SELECT id,archived,quota_bytes FROM projects");
             var row = sql.executeQuery()) {
            if (!row.next() || !target.projectId().equals(row.getString(1)) || row.getBoolean(2)
                    || row.getLong(3) != target.quotaBytes() || row.next()) {
                throw new SQLException("Capture project changed or archived");
            }
        }
    }

    @Override
    public void append(List<CaptureEntry> batch) throws SQLException {
        long events = 0, bytes = 0, opened = 0;
        boolean details=false,peers=false;
        // Classify outside the SQLite write lock so other workspace operations can proceed.
        for (var entry : batch) {
            if(entry.source() instanceof openthedoor.capture.PeerInfo info){
                if(peer==null) peer=db.prepareStatement("""
                        INSERT INTO peer_details VALUES(?,?,?,?,?,?,?)
                        ON CONFLICT(session_id,id) DO UPDATE SET
                        tls=excluded.tls,cipher=excluded.cipher,error=excluded.error""");
                peer.setString(1,id);
                peer.setLong(2,entry.connection());
                peer.setString(3,info.remote());
                peer.setString(4,info.local());
                peer.setString(5,info.tls());
                peer.setString(6,info.cipher());
                peer.setString(7,info.error());
                peer.addBatch();
                peers=true;
            }
            if (entry.data()) {
                insert.setString(1, id);
                insert.setLong(2, entry.seq());
                insert.setLong(3, entry.connection());
                insert.setLong(4, entry.at());
                insert.setString(5, entry.direction().name());
                insert.setString(6, entry.kind());
                insert.setInt(7, entry.size());
                if (raw) insert.setBytes(8, entry.snapshot());
                else insert.setNull(8, Types.BLOB);
                insert.addBatch();
                if(entry.source() instanceof openthedoor.capture.Observation result){
                    if(detail==null) detail=db.prepareStatement("INSERT INTO event_details VALUES(?,?,?,?,?,?,?)");
                    detail.setString(1,id);
                    detail.setLong(2,entry.seq());
                    detail.setString(3,result.metadata());
                    detail.setString(4,result.format());
                    detail.setString(5,result.confidence());
                    detail.setString(6,result.reason());
                    detail.setString(7,result.alternatives());
                    detail.addBatch();
                    details=true;
                }
                events++;
                bytes += entry.size();
            } else if (entry.opening()) {
                open.setString(1, id);
                open.setLong(2, entry.connection());
                open.setLong(3, entry.at());
                open.addBatch();
                opened++;
            } else {
                disconnect.setLong(1, entry.at());
                disconnect.setString(2, id);
                disconnect.setLong(3, entry.connection());
                disconnect.addBatch();
            }
        }
        try(var permit=ProjectWrite.acquire(target.database())){
            commitBatch(events,bytes,opened,details,peers);
        }
    }

    private void commitBatch(long events,long bytes,long opened,boolean details,boolean peers) throws SQLException {
        db.setAutoCommit(false);
        boolean resolved = false;
        try {
            open.executeBatch();
            insert.executeBatch();
            if(details) detail.executeBatch();
            if(peers) peer.executeBatch();
            disconnect.executeBatch();
            progress.setLong(1, events);
            progress.setLong(2, events);
            progress.setLong(3, bytes);
            progress.setLong(4, opened);
            progress.setString(5, id);
            if (progress.executeUpdate() != 1) throw new SQLException("Session is no longer active");
            if (quota > 0) checkQuota();
            db.commit();
            resolved = true;
        } catch (SQLException | RuntimeException e) {
            try {
                db.rollback();
                resolved = true;
            } catch (SQLException rollback) {
                e.addSuppressed(rollback);
                // Re-enabling auto-commit on an unresolved transaction could publish a partial batch.
                try { db.close(); } catch (SQLException close) { e.addSuppressed(close); }
            }
            throw e;
        } finally {
            if (resolved) db.setAutoCommit(true);
        }
    }

    private void checkQuota() throws SQLException {
        try (var sql = db.createStatement();
             var pages = sql.executeQuery("""
                     SELECT (page_count-freelist_count)*page_size
                     FROM pragma_page_count, pragma_freelist_count, pragma_page_size""")) {
            if (pages.next() && pages.getLong(1) > quota) throw new SQLException("Capture quota reached", "QUOTA");
        }
    }

    @Override
    public void finish(CaptureStats stats) throws SQLException {
        try(var permit=ProjectWrite.acquire(target.database())){
            finishWriter(stats);
        }
    }

    private void finishWriter(CaptureStats stats)throws SQLException {
        String status = !stats.error().isEmpty() ? "ERROR"
                : stats.incomplete() + stats.rejected() > 0 ? "INCOMPLETE" : "COMPLETE";
        // SQLITE_FULL can roll the transaction back itself. Discard an unusable writer
        // and make one fresh attempt to persist the error and counters in the same project.
        if (db.isClosed() && !stats.error().isEmpty()) {
            try (var recovery = connect(); var sql = recovery.createStatement()) {
                sql.execute("PRAGMA busy_timeout=5000");
                sql.execute("PRAGMA trusted_schema=OFF");
                sql.execute("PRAGMA synchronous=FULL");
                checkProject(recovery,target);
                finish(recovery,stats,status);
            }
            return;
        }
        try (db; insert; open; disconnect; progress; var details=detail; var peers=peer) {
            finish(db,stats,status);
        }
    }

    private void finish(Connection connection, CaptureStats stats, String status) throws SQLException {
        try (var end = connection.prepareStatement("""
                     UPDATE sessions SET ended_at=?, status=?, received=?, incomplete=?, rejected=?, error=?
                     WHERE id=? AND status='ACTIVE'""")) {
            end.setLong(1, System.currentTimeMillis());
            end.setString(2, status);
            end.setLong(3, stats.received());
            end.setLong(4, stats.incomplete());
            end.setLong(5, stats.rejected());
            end.setString(6, stats.error());
            end.setString(7, id);
            if (end.executeUpdate() != 1) throw new SQLException("Session is no longer active");
        }
    }
}
