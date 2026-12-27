package openthedoor.storage;

import java.sql.*;
import static openthedoor.storage.Database.number;

/** Schema 9 is additive. A report refers to immutable revisions and immutable corpus members.
 * A removed sample stays available for historical replay only if at least one result uses it. */
final class LabSchema {
    private LabSchema() {}

    static void migrate(Statement s) throws SQLException {
        s.execute("""
            CREATE TABLE lab_profiles(
              id TEXT NOT NULL PRIMARY KEY, archived INTEGER NOT NULL CHECK(archived IN (0,1))
            ) STRICT""");
        s.execute("""
            CREATE TABLE lab_versions(
              profile TEXT NOT NULL REFERENCES lab_profiles(id) ON DELETE CASCADE,
              version INTEGER NOT NULL CHECK(version BETWEEN 1 AND 256), created INTEGER NOT NULL,
              definition TEXT NOT NULL CHECK(octet_length(definition) BETWEEN 1 AND 1048576),
              PRIMARY KEY(profile,version)
            ) WITHOUT ROWID, STRICT""");
        s.execute("""
            CREATE TABLE lab_samples(
              id INTEGER PRIMARY KEY AUTOINCREMENT, profile TEXT NOT NULL REFERENCES lab_profiles(id) ON DELETE CASCADE,
              name TEXT NOT NULL, cohort TEXT NOT NULL, series TEXT NOT NULL, direction TEXT NOT NULL,
              at INTEGER NOT NULL, integrity TEXT NOT NULL, active INTEGER NOT NULL CHECK(active IN (0,1)),
              anchor TEXT, proof TEXT NOT NULL, fixture BLOB, size INTEGER NOT NULL CHECK(size BETWEEN 0 AND 1048576),
              CHECK((anchor IS NULL) <> (fixture IS NULL)), CHECK(length(fixture)=size),
              CHECK(octet_length(anchor)<=1024), UNIQUE(profile,id)
            ) STRICT""");
        s.execute("""
            CREATE TABLE lab_reports(
              id INTEGER PRIMARY KEY AUTOINCREMENT, profile TEXT NOT NULL, version INTEGER NOT NULL, other INTEGER,
              at INTEGER NOT NULL, engine TEXT NOT NULL, decision TEXT NOT NULL, hypothesis TEXT NOT NULL,
              limits TEXT NOT NULL, author TEXT NOT NULL, diff TEXT NOT NULL,
              samples INTEGER NOT NULL CHECK(samples BETWEEN 0 AND 256),
              volume INTEGER NOT NULL CHECK(volume BETWEEN 0 AND 6291456),
              FOREIGN KEY(profile,version) REFERENCES lab_versions(profile,version) ON DELETE CASCADE,
              FOREIGN KEY(profile,other) REFERENCES lab_versions(profile,version) ON DELETE CASCADE,
              UNIQUE(profile,id)
            ) STRICT""");
        s.execute("CREATE INDEX lab_history ON lab_reports(profile,version,id)");
        s.execute("""
            CREATE TABLE lab_outcomes(
              profile TEXT NOT NULL, report INTEGER NOT NULL, position INTEGER NOT NULL, sample INTEGER NOT NULL,
              status TEXT NOT NULL, complete INTEGER NOT NULL, partial INTEGER NOT NULL, invalid INTEGER NOT NULL,
              ambiguous INTEGER NOT NULL, remaining INTEGER NOT NULL, failed INTEGER NOT NULL,
              proof TEXT NOT NULL, detail TEXT NOT NULL,
              other_status TEXT, other_complete INTEGER, other_partial INTEGER, other_invalid INTEGER,
              other_ambiguous INTEGER, other_remaining INTEGER, other_failed INTEGER,
              PRIMARY KEY(report,position), UNIQUE(report,sample),
              FOREIGN KEY(profile,report) REFERENCES lab_reports(profile,id) ON DELETE CASCADE,
              FOREIGN KEY(profile,sample) REFERENCES lab_samples(profile,id)
            ) WITHOUT ROWID, STRICT""");
        s.execute("CREATE INDEX lab_result_source ON lab_outcomes(profile,sample)");
        s.execute("""
            CREATE TABLE lab_bindings(
              scope TEXT NOT NULL, target TEXT NOT NULL, profile TEXT NOT NULL, version INTEGER NOT NULL,
              PRIMARY KEY(scope,target),
              FOREIGN KEY(profile,version) REFERENCES lab_versions(profile,version) ON DELETE CASCADE
            ) WITHOUT ROWID, STRICT""");
    }

    static boolean intact(Connection db) throws SQLException {
        if(number(db,"""
            SELECT NOT EXISTS(SELECT 1 FROM lab_profiles p LEFT JOIN lab_versions v ON p.id=v.profile
               GROUP BY p.id HAVING count(v.version)=0 OR count(v.version)<>max(v.version))
            AND NOT EXISTS(SELECT 1 FROM lab_reports r WHERE
               r.samples<>(SELECT count(*) FROM lab_outcomes o WHERE o.report=r.id))
            AND NOT EXISTS(SELECT 1 FROM lab_outcomes o JOIN lab_samples s ON s.id=o.sample
               WHERE o.proof<>'' AND o.proof<>s.proof)
            AND (SELECT count(*) FROM lab_profiles)<=128
            AND (SELECT count(*) FROM lab_bindings)<=1024
            AND NOT EXISTS(SELECT 1 FROM lab_samples GROUP BY profile HAVING count(*)>256 OR sum(size)>16777216)
            AND NOT EXISTS(SELECT 1 FROM lab_versions GROUP BY profile HAVING sum(octet_length(definition))>8388608)
            AND (SELECT coalesce(sum(octet_length(definition)),0) FROM lab_versions v
                  WHERE version=(SELECT max(version) FROM lab_versions WHERE profile=v.profile))<=8388608
            """)!=1)return false;
        // A syntactically valid SQLite backup can still contain inconsistent definitions or altered fixtures.
        // Never open referenced capture files from this path. Replay verifies those against their original proof.
        try(var query=db.createStatement()){
            try(var r=query.executeQuery("SELECT * FROM lab_versions")){
                while(r.next())LabStore.read(r);
            }
            try(var r=query.executeQuery("SELECT * FROM lab_samples")){
                while(r.next())LabStore.readSample(r);
            }
        }catch(RuntimeException malformed){return false;}
        return true;
    }
}
