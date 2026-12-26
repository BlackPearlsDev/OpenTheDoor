package openthedoor.storage;

import openthedoor.scan.ScanResult;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.Objects;

import static openthedoor.storage.Database.*;

final class AnalysisData {
    private AnalysisData() {}

    static long record(Connection db, Path source, ScanResult result, String report) throws SQLException {
        Long artifact = null;
        String fileName = "";
        if (source != null) {
            String path = source.toAbsolutePath().normalize().toString();
            fileName = source.getFileName().toString();
            execute(db, "INSERT INTO artifacts(path, sha256) VALUES (?,?) ON CONFLICT DO NOTHING", path, result.sha256());
            artifact = number(db,"SELECT id FROM artifacts WHERE path=? AND sha256=?", path, result.sha256());
        }
        long now = System.currentTimeMillis();
        execute(db, """
                INSERT INTO analysis_runs(artifact_id,file_name,created,entry_count,expanded_bytes,limited)
                VALUES (?,?,?,?,?,?)""", artifact, fileName, now, result.entryCount(), result.expandedBytes(), result.limited() ? 1 : 0);
        long run = number(db, "SELECT last_insert_rowid()");
        String update=number(db,"PRAGMA user_version")<4 ? "DO NOTHING" : """
                DO UPDATE SET category=excluded.category, confidence=excluded.confidence, reason=excluded.reason
                WHERE endpoints.annotation='' AND NOT EXISTS
                  (SELECT 1 FROM research_history WHERE kind='ENDPOINT' AND ref=endpoints.id)
                AND (endpoints.category!=excluded.category OR endpoints.reason!=excluded.reason
                     OR endpoints.confidence!=excluded.confidence)
                AND EXISTS (SELECT 1 FROM inferred_roles r WHERE r.value=endpoints.value AND r.category=endpoints.category)""";
        try (var endpoint = db.prepareStatement("""
                INSERT INTO endpoints(value,domain,port,transport,category,confidence,reason,discovered)
                VALUES(?,?,?,?,?,?,?,?) ON CONFLICT(value)""" + " " + update);
             var finding = db.prepareStatement("""
                INSERT OR IGNORE INTO findings(run_id,endpoint_id,source,context)
                VALUES(?,(SELECT id FROM endpoints WHERE value=?),?,?)""")) {
            int queued = 0;
            for (var item : result.occurrences()) {
                if (Thread.currentThread().isInterrupted()) throw new SQLException("Cancelled");
                URI url = item.kind().equals("URL") ? URI.create(item.value()) : null;
                ScanResult.Evidence evidence = result.evidence(item);
                endpoint.setString(1, item.value());
                var details=result.details(item.value());
                endpoint.setString(2,details!=null ? Objects.requireNonNullElse(details.domain(),"") :
                        url == null ? item.value() : url.getHost());
                if (details!=null) endpoint.setObject(3,details.port());
                else if (url == null || url.getPort() < 0) endpoint.setNull(3, Types.INTEGER);
                else endpoint.setInt(3, url.getPort());
                endpoint.setString(4,details!=null ? details.transport() :
                        url == null ? "UNKNOWN" : url.getScheme().toUpperCase(Locale.ROOT));
                endpoint.setString(5, evidence.category());
                endpoint.setString(6, evidence.confidence());
                endpoint.setString(7, evidence.reason());
                endpoint.setLong(8, now);
                endpoint.addBatch();
                finding.setLong(1, run);
                finding.setString(2, item.value());
                finding.setString(3, item.source());
                finding.setString(4, item.kind());
                finding.addBatch();
                if (++queued == 256) {
                    endpoint.executeBatch();
                    finding.executeBatch();
                    queued = 0;
                }
            }
            if (queued > 0) {
                endpoint.executeBatch();
                finding.executeBatch();
            }
        }
        execute(db, "INSERT INTO reports(run_id,markdown) VALUES(?,?)", run, report);
        return run;
    }

    private static final String FILTER = """
             FROM endpoints e WHERE (?1='' OR e.category=?1) AND (?3='' OR e.confidence=?3) AND
             (?2='' OR instr(lower(e.value),lower(?2))>0 OR instr(lower(e.annotation),lower(?2))>0
                OR EXISTS (SELECT 1 FROM findings f JOIN analysis_runs r ON r.id=f.run_id
                WHERE f.endpoint_id=e.id AND
                (instr(lower(f.source),lower(?2))>0 OR instr(lower(r.file_name),lower(?2))>0)))
            """;

    static long endpointCount(Connection db, String search, String category,String confidence) throws SQLException {
        return number(db, "SELECT count(*) " + FILTER, category, search,confidence);
    }

    static List<ProjectStore.Endpoint> endpoints(Connection db, String search, String category,String confidence, String sort,
                                                boolean asc, int offset, int limit) throws SQLException {
        page(offset, limit);
        Set<String> columns = Set.of("domain","category","value","transport","port","discovered","confidence","occurrences");
        String column = columns.contains(sort) ? sort : "value";
        if (column.equals("confidence")) {
            column = "CASE confidence WHEN 'HIGH' THEN 3 WHEN 'MEDIUM' THEN 2 WHEN 'LOW' THEN 1 ELSE 0 END";
        }
        String order = " ORDER BY " + column + (asc ? " ASC" : " DESC") + ",e.id LIMIT ?4 OFFSET ?5";
        return rows(db, """
                SELECT e.*,(SELECT count(*) FROM findings f WHERE f.endpoint_id=e.id) AS occurrences
                """ + FILTER + order, row -> new ProjectStore.Endpoint(
                row.getLong("id"), row.getString("value"), row.getString("domain"), (Integer) row.getObject("port"),
                row.getString("transport"), row.getString("category"), row.getString("confidence"),
                row.getString("reason"), row.getLong("discovered"), row.getString("annotation"),
                row.getLong("occurrences")), category, search, confidence,limit, offset);
    }

    static List<ProjectStore.Source> sources(Connection db, long id, int offset, int limit) throws SQLException {
        page(offset, limit);
        return rows(db, """
                SELECT r.id,r.created,r.file_name,f.source,f.context FROM findings f JOIN analysis_runs r ON f.run_id=r.id
                WHERE endpoint_id=? ORDER BY r.id DESC,f.source LIMIT ? OFFSET ?""",
                row -> new ProjectStore.Source(row.getLong(1), row.getLong(2), row.getString(3),
                        row.getString(4), row.getString(5)), id, limit, offset);
    }

    private static void page(int offset, int limit) {
        if (offset < 0 || limit < 1 || limit > 1000) throw new IllegalArgumentException("Invalid page");
    }

    static String digest(Path file) {
        try {
            var sha = MessageDigest.getInstance("SHA-256");
            try (var in = new DigestInputStream(Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS),sha)) {
                byte[] block = new byte[65536];
                while (in.read(block) != -1) {
                    if (Thread.currentThread().isInterrupted()) throw new IOException("Cancelled");
                }
            }
            return HexFormat.of().formatHex(sha.digest());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
