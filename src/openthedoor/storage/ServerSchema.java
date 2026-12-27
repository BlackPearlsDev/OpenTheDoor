package openthedoor.storage;

import java.sql.*;
import static openthedoor.storage.Database.number;

/** Additive schema 10. Only private scenario rows refer to these tables. */
final class ServerSchema {
    private ServerSchema() {}

    static void migrate(Statement s)throws SQLException {
        s.execute("""
            CREATE TABLE servers(
              id TEXT PRIMARY KEY NOT NULL CHECK(octet_length(id)=36),
              archived INTEGER NOT NULL CHECK(archived IN (0,1))
            ) STRICT""");
        s.execute("""
            CREATE TABLE server_versions(
              server TEXT NOT NULL REFERENCES servers(id) ON DELETE CASCADE,
              version INTEGER NOT NULL CHECK(version BETWEEN 1 AND 128),
              created INTEGER NOT NULL, definition TEXT NOT NULL CHECK(octet_length(definition) BETWEEN 1 AND 2097152),
              digest BLOB NOT NULL CHECK(length(digest)=32),
              PRIMARY KEY(server,version)
            ) WITHOUT ROWID, STRICT""");
        s.execute("""
            CREATE TABLE server_runs(
              id INTEGER PRIMARY KEY AUTOINCREMENT, server TEXT NOT NULL, version INTEGER NOT NULL,
              at INTEGER NOT NULL CHECK(at>=0), kind TEXT NOT NULL CHECK(kind IN ('VALIDATION','TEST','LIVE','SIMULATION')),
              status TEXT NOT NULL CHECK(status IN ('PASS','FAIL','NOT TESTED','OK','ERROR','PARTIAL','ACTIVE','STOPPED')),
              note TEXT NOT NULL CHECK(octet_length(note)<=262144),
              results INTEGER NOT NULL CHECK(results BETWEEN 0 AND 1024),
              volume INTEGER NOT NULL CHECK(volume BETWEEN 0 AND 4194304),
              received INTEGER CHECK(received>=0), sent INTEGER CHECK(sent>=0), unknown INTEGER CHECK(unknown>=0),
              errors INTEGER CHECK(errors>=0), rejected INTEGER CHECK(rejected>=0),
              incomplete INTEGER CHECK(incomplete>=0), nanos INTEGER CHECK(nanos>=0),
              FOREIGN KEY(server,version) REFERENCES server_versions(server,version) ON DELETE CASCADE
            ) STRICT""");
        s.execute("CREATE INDEX server_history ON server_runs(server,id)");
        s.execute("""
            CREATE TABLE server_results(
              run INTEGER NOT NULL REFERENCES server_runs(id) ON DELETE CASCADE,
              position INTEGER NOT NULL CHECK(position BETWEEN 0 AND 1023),
              name TEXT NOT NULL CHECK(octet_length(name)<=4096),
              status TEXT NOT NULL CHECK(status IN ('PASS','FAIL','NOT TESTED')),
              micros INTEGER NOT NULL CHECK(micros>=0),
              expected TEXT NOT NULL CHECK(octet_length(expected)<=262144),
              actual TEXT NOT NULL CHECK(octet_length(actual)<=262144),
              error TEXT NOT NULL CHECK(octet_length(error)<=262144),
              PRIMARY KEY(run,position)
            ) WITHOUT ROWID, STRICT""");
        s.execute("""
            CREATE TABLE simulation_items(
              server TEXT NOT NULL REFERENCES servers(id) ON DELETE CASCADE,
              collection TEXT NOT NULL CHECK(octet_length(collection) BETWEEN 1 AND 256),
              key TEXT NOT NULL CHECK(octet_length(key) BETWEEN 1 AND 256),
              type TEXT NOT NULL CHECK(type IN ('BOOLEAN','INTEGER','DECIMAL','STRING','BYTES','LIST','STRUCT','JSON')),
              value TEXT NOT NULL CHECK(octet_length(value)<=262144),
              CHECK(collection<>'_runtime' OR type='STRING'),
              PRIMARY KEY(server,collection,key)
            ) WITHOUT ROWID, STRICT""");
    }

    static boolean definitionsFit(Connection db)throws SQLException{
        return number(db,"""
            SELECT (SELECT count(*) FROM servers)<=64
              AND (SELECT coalesce(sum(octet_length(definition)),0) FROM server_versions)<=67108864
              AND NOT EXISTS(SELECT 1 FROM server_versions GROUP BY server HAVING sum(octet_length(definition))>16777216)
              AND (SELECT coalesce(sum(octet_length(definition)),0) FROM server_versions v
                   WHERE version=(SELECT max(version) FROM server_versions WHERE server=v.server))<=16777216
            """)==1;
    }

    static boolean intact(Connection db)throws SQLException{
        if(!definitionsFit(db)||number(db,"""
            SELECT NOT EXISTS(SELECT 1 FROM servers s LEFT JOIN server_versions v ON s.id=v.server
              GROUP BY s.id HAVING count(v.version)=0 OR count(v.version)<>max(v.version))
            AND NOT EXISTS(SELECT 1 FROM server_runs GROUP BY server HAVING count(*)>1024 OR sum(volume)>16777216)
            AND NOT EXISTS(SELECT 1 FROM server_runs r WHERE
              r.results<>(SELECT count(*) FROM server_results WHERE run=r.id)
              OR r.results<>(SELECT coalesce(max(position)+1,0) FROM server_results WHERE run=r.id)
              OR r.volume<>octet_length(r.note)+(SELECT coalesce(sum(octet_length(name)+octet_length(expected)
                    +octet_length(actual)+octet_length(error)),0) FROM server_results WHERE run=r.id))
            AND NOT EXISTS(SELECT 1 FROM simulation_items GROUP BY server HAVING count(*)>1024 OR sum(octet_length(value))>8388608)
            """)!=1)return false;
        // Recheck identity, digest and closed JSON shape. Drafts may have semantic errors.
        try(var q=db.createStatement();var r=q.executeQuery("SELECT * FROM server_versions")){
            while(r.next())ServerStore.read(r);
        }catch(RuntimeException malformed){return false;}
        return true;
    }
}
