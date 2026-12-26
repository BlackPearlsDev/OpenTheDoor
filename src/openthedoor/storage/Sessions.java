package openthedoor.storage;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Project-scoped session queries. Payload bytes are never selected by a page query. */
public final class Sessions {
    public record Summary(String id, String name, String mode, long started, long ended, String status,
                          long connections, long received, long recorded, long incomplete, long rejected,
                          long bytes, boolean raw, String error) {}
    public record Event(long seq, long connection, long at, String direction, String kind, long size, boolean payload) {}
    public record Page<T>(List<T> rows, long total) {}
    public record Totals(long sessions, long events, long bytes, long missing, long failed) {}

    private static final Map<String,String> SORT = Map.ofEntries(
            Map.entry("name","name COLLATE NOCASE"), Map.entry("mode","mode"), Map.entry("started","started_at"),
            Map.entry("duration","COALESCE(ended_at,started_at)-started_at"), Map.entry("status","status"),
            Map.entry("connections","connections"), Map.entry("received","received"), Map.entry("recorded","recorded"),
            Map.entry("incomplete","incomplete"), Map.entry("rejected","rejected"), Map.entry("bytes","bytes"));
    private final Project project;

    public Sessions(Project project) { this.project = project; }

    Connection connect() throws SQLException {
        return ProjectStore.connectExisting(project);
    }

    private static long offset(int page, int size) {
        if (page < 0 || size < 1 || size > 1000) throw new IllegalArgumentException("Invalid page");
        return (long) page * size;
    }

    public Totals totals() throws SQLException {
        try (var db = connect(); var stmt = db.prepareStatement("""
                SELECT COUNT(*), SUM(recorded), SUM(bytes), SUM(incomplete+rejected),
                       SUM(status IN ('INTERRUPTED','ERROR'))
                FROM sessions WHERE project_id=?""")) {
            stmt.setString(1, project.id());
            try (var row = stmt.executeQuery()) {
                row.next();
                return new Totals(row.getLong(1), row.getLong(2), row.getLong(3), row.getLong(4), row.getLong(5));
            }
        }
    }

    public Page<Summary> list(String search, String status, String sort, boolean desc, int page, int size) throws SQLException {
        String where = " FROM sessions WHERE project_id=? AND (?='' OR status=?)"
                + " AND instr(lower(name || ' ' || mode),lower(?))>0";
        String order = SORT.getOrDefault(sort, "started_at") + (desc ? " DESC" : " ASC") + ",id";
        try (var db = connect(); var count = db.prepareStatement("SELECT COUNT(*)" + where);
             var rows = db.prepareStatement("SELECT *" + where + " ORDER BY " + order + " LIMIT ? OFFSET ?")) {
            db.setAutoCommit(false);
            for (var stmt : List.of(count, rows)) {
                stmt.setString(1, project.id());
                stmt.setString(2, status);
                stmt.setString(3, status);
                stmt.setString(4, search);
            }
            rows.setInt(5,size);
            rows.setLong(6,offset(page,size));
            long total;
            try (var row = count.executeQuery()) { row.next(); total = row.getLong(1); }
            List<Summary> result = new ArrayList<>();
            try (var row = rows.executeQuery()) { while (row.next()) result.add(summary(row)); }
            return new Page<>(List.copyOf(result), total);
        }
    }

    static Summary summary(ResultSet row) throws SQLException {
        return new Summary(row.getString("id"), row.getString("name"), row.getString("mode"),
                row.getLong("started_at"), row.getLong("ended_at"), row.getString("status"),
                row.getLong("connections"), row.getLong("received"), row.getLong("recorded"),
                row.getLong("incomplete"), row.getLong("rejected"), row.getLong("bytes"),
                row.getBoolean("raw"), row.getString("error"));
    }

    Summary get(Connection db, String id) throws SQLException {
        try (var stmt = db.prepareStatement("SELECT * FROM sessions WHERE project_id=? AND id=?")) {
            stmt.setString(1, project.id());
            stmt.setString(2, id);
            try (var row = stmt.executeQuery()) {
                if (!row.next()) throw new SQLException("Unknown session");
                return summary(row);
            }
        }
    }

    public Page<Event> events(String id, int page, int size) throws SQLException {
        long skip = offset(page,size);
        try (var db = connect()) {
            db.setAutoCommit(false);
            Summary session = get(db,id);
            // Complete captures have contiguous sequences starting at one. Use the composite
            // primary key to seek directly to the page, even with large inline bodies.
            boolean seek = session.status().equals("COMPLETE") && session.recorded()==session.received();
            String sql = "SELECT seq,connection_id,at,direction,kind,size,payload IS NOT NULL "
                    + "FROM network_events WHERE session_id=? AND seq>? ORDER BY seq LIMIT ? OFFSET ?";
            try (var stmt = db.prepareStatement(sql)) {
                stmt.setString(1,id);
                stmt.setLong(2,seek ? skip : 0);
                stmt.setInt(3,size);
                stmt.setLong(4,seek ? 0 : skip);
                List<Event> result = new ArrayList<>();
                try (var r = stmt.executeQuery()) {
                    while (r.next()) result.add(new Event(r.getLong(1),r.getLong(2),r.getLong(3),
                            r.getString(4),r.getString(5),r.getLong(6),r.getBoolean(7)));
                }
                return new Page<>(List.copyOf(result),session.recorded());
            }
        }
    }

    public void rename(String id, String name) throws SQLException {
        if (name.isBlank() || name.length() > 120 || name.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Invalid session name");
        change(id, name.strip());
    }

    public void delete(String id) throws SQLException { change(id, null); }

    private void change(String id, String name) throws SQLException {
        String sql = name == null ? "DELETE FROM sessions" : "UPDATE sessions SET name=?";
        try (var db = connect(); var stmt = db.prepareStatement(sql + " WHERE project_id=? AND id=? AND status <> 'ACTIVE'")) {
            db.setAutoCommit(false);
            int n = 1;
            if (name != null) stmt.setString(n++,name);
            stmt.setString(n++,project.id());
            stmt.setString(n,id);
            if (stmt.executeUpdate() != 1) throw new SQLException("Session is active or missing");
            if (name==null) {
                Database.execute(db,"DELETE FROM inspected_streams WHERE capture=0 AND source=?",id);
                Database.execute(db,"DELETE FROM packet_findings WHERE capture=0 AND source=?",id);
            }
            db.commit();
        }
    }

    public void export(String id, Path zip, boolean includeRaw) throws IOException, SQLException {
        ShareArchive.session(this, id, zip, includeRaw);
    }
}
