package openthedoor.storage;

import openthedoor.scan.Analysis;
import openthedoor.scan.Analysis.*;
import java.sql.*;
import java.util.List;
import static openthedoor.storage.Database.*;

/** The immutable results belong to a content key. Many dated runs may share one inventory. */
final class ResearchData {
    private ResearchData() {}
    static void migrate(Statement s) throws SQLException {
        s.execute("""
                CREATE TABLE research_cache (
                    id INTEGER PRIMARY KEY, cache_key TEXT UNIQUE NOT NULL, sha TEXT NOT NULL CHECK(length(sha)=64),
                    format TEXT NOT NULL, entries INTEGER NOT NULL, expanded INTEGER NOT NULL,
                    duration INTEGER NOT NULL, limited INTEGER NOT NULL
                ) STRICT""");
        s.execute("""
                CREATE TABLE research_runs (
                    run INTEGER PRIMARY KEY REFERENCES analysis_runs(id) ON DELETE CASCADE,
                    cache INTEGER NOT NULL REFERENCES research_cache(id), cached INTEGER NOT NULL
                ) STRICT""");
        s.execute("""
                CREATE TABLE inventory (
                    cache INTEGER NOT NULL REFERENCES research_cache(id) ON DELETE CASCADE, position INTEGER NOT NULL,
                    path TEXT NOT NULL, format TEXT NOT NULL, category TEXT NOT NULL, support TEXT NOT NULL,
                    cpu TEXT NOT NULL, size INTEGER NOT NULL, compressed INTEGER NOT NULL,
                    sha TEXT NOT NULL CHECK(length(sha)=64), preview TEXT NOT NULL, hex TEXT NOT NULL,
                    interesting INTEGER NOT NULL, PRIMARY KEY(cache,position), UNIQUE(cache,path)
                ) WITHOUT ROWID, STRICT""");
        s.execute("""
                CREATE TABLE observations (
                    cache INTEGER NOT NULL REFERENCES research_cache(id) ON DELETE CASCADE, position INTEGER NOT NULL,
                    kind TEXT NOT NULL, label TEXT NOT NULL, value TEXT NOT NULL, path TEXT NOT NULL,
                    byte_offset INTEGER NOT NULL, length INTEGER NOT NULL, encoding TEXT NOT NULL,
                    context TEXT NOT NULL, status TEXT NOT NULL, PRIMARY KEY(cache,position)
                ) WITHOUT ROWID, STRICT""");
        s.execute("CREATE INDEX observation_kind ON observations(cache,kind,position)");
        s.execute("""
                CREATE TABLE inferred_roles (
                    cache INTEGER NOT NULL REFERENCES research_cache(id) ON DELETE CASCADE, position INTEGER NOT NULL,
                    value TEXT NOT NULL, domain TEXT NOT NULL, port INTEGER, transport TEXT NOT NULL, category TEXT NOT NULL,
                    confidence TEXT NOT NULL, reason TEXT NOT NULL, status TEXT NOT NULL, PRIMARY KEY(cache,position)
                ) WITHOUT ROWID, STRICT""");
        s.execute("""
                CREATE TABLE inquiries (
                    id INTEGER PRIMARY KEY, title TEXT NOT NULL, note TEXT NOT NULL, status TEXT NOT NULL,
                    pinned INTEGER NOT NULL, modified INTEGER NOT NULL
                ) STRICT""");
        s.execute("""
                CREATE TABLE inquiry_evidence (
                    inquiry INTEGER NOT NULL REFERENCES inquiries(id) ON DELETE CASCADE,
                    run INTEGER NOT NULL REFERENCES research_runs(run),
                    cache INTEGER NOT NULL, position INTEGER NOT NULL, PRIMARY KEY(inquiry,run,position),
                    FOREIGN KEY(cache,position) REFERENCES observations(cache,position)
                ) WITHOUT ROWID, STRICT""");
        s.execute("""
                CREATE TABLE inquiry_sessions (
                    inquiry INTEGER NOT NULL REFERENCES inquiries(id) ON DELETE CASCADE,
                    session TEXT NOT NULL REFERENCES sessions(id) ON DELETE CASCADE, PRIMARY KEY(inquiry,session)
                ) WITHOUT ROWID, STRICT""");
        s.execute("""
                CREATE TABLE research_history (
                    id INTEGER PRIMARY KEY, at INTEGER NOT NULL, kind TEXT NOT NULL, ref INTEGER NOT NULL,
                    subject TEXT NOT NULL, previous TEXT NOT NULL, current TEXT NOT NULL, detail TEXT NOT NULL
                ) STRICT""");
        s.execute("CREATE INDEX history_time ON research_history(at DESC,id DESC)");
    }

    private static void cancel() throws SQLException {
        if (Thread.currentThread().isInterrupted()) throw new SQLException("Analysis cancelled");
    }

    @FunctionalInterface interface Binder<T> { void set(PreparedStatement s,T value) throws SQLException; }
    private static <T> void batch(Connection db,String sql,long key,List<T> items,Binder<T> binder) throws SQLException {
        try(var stmt=db.prepareStatement(sql)) {
            int position=0;
            for(var item:items) {
                cancel();
                stmt.setLong(1,key);
                stmt.setInt(2,position++);
                binder.set(stmt,item);
                stmt.addBatch();
                if (position%256==0) stmt.executeBatch();
            }
            if (position%256!=0) stmt.executeBatch();
        }
    }

    static long find(Connection db,String key) throws SQLException {
        return number(db,"SELECT coalesce(max(id),0) FROM research_cache WHERE cache_key=?",key);
    }

    static long persist(Connection db,String key,long run,Analysis data) throws SQLException {
        cancel();
        long cache=find(db,key);
        boolean cached=cache>0;
        if (!cached) {
            execute(db,"""
                    INSERT INTO research_cache(cache_key,sha,format,entries,expanded,duration,limited)
                    VALUES(?,?,?,?,?,?,?)""",key,data.sha256(),data.format(),data.entries(),data.expandedBytes(),
                    data.durationMs(),data.limited()?1:0);
            cache=number(db,"SELECT last_insert_rowid()");
            batch(db,"INSERT INTO inventory VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)",cache,data.artifacts(),(s,f)->{
                s.setString(3,f.path()); s.setString(4,f.format()); s.setString(5,f.category());
                s.setString(6,f.support()); s.setString(7,f.cpu()); s.setLong(8,f.size()); s.setLong(9,f.compressed());
                s.setString(10,f.sha256()); s.setString(11,f.text()); s.setString(12,f.hex()); s.setInt(13,f.interesting()?1:0);
            });
            batch(db,"INSERT INTO observations VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)",cache,data.facts(),(s,f)->{
                s.setString(3,f.kind()); s.setString(4,f.key()); s.setString(5,f.value()); s.setString(6,f.path());
                s.setLong(7,f.offset()); s.setInt(8,f.length()); s.setString(9,f.encoding()); s.setString(10,f.context());
                s.setString(11,f.status()); s.setString(12,f.analyzer()); s.setString(13,f.analyzerVersion());
            });
            batch(db,"INSERT INTO inferred_roles VALUES(?,?,?,?,?,?,?,?,?,?)",cache,data.endpoints(),(s,e)->{
                s.setString(3,e.value()); s.setString(4,e.domain()==null ? "" : e.domain()); s.setObject(5,e.port());
                s.setString(6,e.transport()); s.setString(7,e.category()); s.setString(8,e.confidence());
                s.setString(9,e.reason()); s.setString(10,e.status());
            });
        }
        execute(db,"INSERT INTO research_runs VALUES(?,?,?)",run,cache,cached?1:0);
        cancel();
        return run;
    }

    static List<Fact> observations(Connection db,long cache) throws SQLException {
        return rows(db,"SELECT * FROM observations WHERE cache=? ORDER BY position LIMIT 80512",r->{
            cancel();
            return new Fact(r.getString(3),r.getString(4),r.getString(5),r.getString(6),
                    r.getLong(7),r.getInt(8),r.getString(9),r.getString(10),r.getString(11),r.getString(12),r.getString(13));
        },cache);
    }

    static Analysis load(Connection db,long cache) throws SQLException {
        var files=rows(db,"SELECT * FROM inventory WHERE cache=? ORDER BY position LIMIT 50001",
                r->new Artifact(r.getString(3),r.getString(4),r.getString(5),r.getString(6),r.getString(7),
                        r.getLong(8),r.getLong(9),r.getString(10),r.getString(11),r.getString(12),r.getBoolean(13)),cache);
        var facts=observations(db,cache);
        var roles=rows(db,"SELECT * FROM inferred_roles WHERE cache=? ORDER BY position LIMIT 50000",
                r->new Endpoint(r.getString(3),r.getString(4),(Integer)r.getObject(5),r.getString(6),r.getString(7),
                        r.getString(8),r.getString(9),r.getString(10)),cache);
        return one(db,"SELECT * FROM research_cache WHERE id=?",r->{
            if (files.isEmpty() || !files.getFirst().path().equals("@") || !r.getString("sha").equals(files.getFirst().sha256()))
                throw new SQLException("Inconsistent inventory");
            return new Analysis(r.getString("sha"),r.getString("format"),r.getInt("entries"),r.getLong("expanded"),
                    r.getLong("duration"),r.getBoolean("limited"),files,facts,roles);
        },cache);
    }
}
