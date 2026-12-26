package openthedoor.storage;

import com.google.gson.Gson;
import com.google.gson.stream.JsonWriter;
import openthedoor.core.Workbench;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Deny by default. No free text, client paths, database IDs, URL paths, addresses or credentials in Codex output. */
public final class ShareArchive {
    private static final Gson JSON = new Gson();
    private static final Set<String> CATEGORIES = Set.of("UNKNOWN","LOCAL","API","CONFIG","CDN","THIRD_PARTY","REFERENCE","DYNAMIC",
            "LOGIN","BACKEND","SIMULATION","UPDATE","TELEMETRY","ANALYTICS","ADS");
    private ShareArchive() {}

    @FunctionalInterface
    private interface Content {
        void write(ZipOutputStream zip) throws IOException, SQLException;
    }

    private static void create(Path file, Content content) throws SQLException, IOException {
        Path dest = file.toAbsolutePath().normalize();
        if (!dest.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip") || Files.exists(dest))
            throw new IOException("Choose a new ZIP file");
        WorkspaceFiles.rejectLinks(dest);
        Path temp = Files.createTempFile(dest.getParent(),".otd-", ".partial");
        try {
            try (var zip = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(temp)))) {
                content.write(zip);
            }
            Files.move(temp, dest);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static void entry(ZipOutputStream zip, String name, String text) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(text.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static String allowed(String value, String... options) {
        for (String s : options) if (s.equalsIgnoreCase(value)) return s;
        return "UNKNOWN";
    }

    private static Map<String,Object> counters(Sessions.Summary row) {
        var data = new LinkedHashMap<String,Object>();
        data.put("transport", allowed(row.mode(),"tcp-listen","http-listen","tcp-proxy","auto","synthetic"));
        data.put("state", allowed(row.status(),"ACTIVE","ERROR","INTERRUPTED","INCOMPLETE","COMPLETE"));
        if (row.ended() != 0) data.put("duration_ms", row.ended() - row.started());
        data.put("connections",row.connections());
        data.put("received",row.received());
        data.put("recorded",row.recorded());
        data.put("incomplete",row.incomplete());
        data.put("rejected",row.rejected());
        data.put("recorded_bytes",row.bytes());
        return data;
    }

    public static void codex(ProjectStore store, Project p, Path file) throws SQLException, IOException {
        create(file, zip -> {
            var info = store.summary(p);
            entry(zip,"PROJECT_CONTEXT.md", """
                    # Local investigation

                    Project names and paths are withheld. Endpoint labels are local to this archive.
                    Shared host_group values link candidate destinations on the same host.
                    Evidence comes from the scanner. Categories may include manual corrections.
                    File strings indicate possible destinations only. A TCP read can be part of a message.
                    Check incomplete and rejected counts before interpreting results.
                    No original files, payloads, private addresses or free-form notes are included.
                    """);
            entry(zip,"ANALYSIS_REPORT.md", "# Static analysis\n\nClient references " + info.artifacts()
                    + "\n\nAnalysis runs " + info.runs() + "\n\nDistinct endpoints " + info.endpoints()
                    + "\n\nCheck candidate transports against a controlled test client. No connectivity is inferred.\n");
            zip.putNextEntry(new ZipEntry("ENDPOINTS.json"));
            var writer = new JsonWriter(new OutputStreamWriter(zip, StandardCharsets.UTF_8));
            writer.beginArray();
            int offset = 0;
            Map<String,Integer> domains = new HashMap<>();
            while (true) {
                var page = store.endpoints(p, "", "", "value", true, offset, 500);
                if (page.isEmpty()) break;
                for (var e : page) {
                    writer.beginObject().name("alias").value("endpoint-" + (++offset));
                    writer.name("host_group").value(domains.computeIfAbsent(e.domain(), key -> domains.size()+1));
                    writer.name("evidence").value(allowed(e.reason(),"domain literal","reference or documentation",
                            "possible third-party service or telemetry","possible CDN or resource host",
                            "local or private address","possible API or service route","configuration or resource file",
                            "dynamic HTTP route","URL literal"));
                    writer.name("category").value(CATEGORIES.contains(e.category()) ? e.category() : "OTHER");
                    writer.name("confidence").value(allowed(e.confidence(),"HIGH","MEDIUM","LOW"));
                    writer.name("transport_hint").value(allowed(e.transport(),"HTTP","HTTPS","WS","WSS","TCP","UDP"));
                    if (e.port() != null) writer.name("explicit_port").value(e.port());
                    writer.name("occurrences").value(e.occurrences());
                    writer.endObject();
                }
            }
            writer.endArray();
            writer.flush();
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("SESSION_SUMMARY.json"));
            writer = new JsonWriter(new OutputStreamWriter(zip, StandardCharsets.UTF_8));
            writer.beginArray();
            try (var db = new Sessions(p).connect();
                 var stmt = db.prepareStatement("SELECT * FROM sessions WHERE project_id=? ORDER BY started_at,id")) {
                stmt.setString(1,p.id());
                try (var rows = stmt.executeQuery()) {
                    while (rows.next()) JSON.toJson(counters(Sessions.summary(rows)),Map.class,writer);
                }
            }
            writer.endArray();
            writer.flush();
            zip.closeEntry();
            var checks = new StringBuilder("# Recent local diagnostics\n\n");
            for (var d : store.diagnostics(p)) {
                checks.append("- ").append(allowed(d.kind(),"TCP_PORT","PORT","JAVA","ADB","NPCAP","INTEGRITY"))
                        .append(" / ").append(allowed(d.result(),"AVAILABLE","BUSY","UNAVAILABLE","PASS","FAIL","FOUND","ABSENT"))
                        .append('\n');
            }
            entry(zip,"DIAGNOSTICS.md",checks.toString());
            entry(zip,"NOTES.md","# Notes\n\nPrivate text omitted. Notes present " + !p.notes().isBlank()
                    + ". Hypotheses present " + !p.hypotheses().isBlank() + ".\n");
            entry(zip,"SYSTEM_INFO.json",JSON.toJson(Map.of("application",Workbench.VERSION,"java",Runtime.version().feature(),
                    "platform", File.separatorChar == '\\' ? "Windows" : "Unix-like")));
        });
    }

    static void session(Sessions sessions, String id, Path file, boolean raw) throws SQLException, IOException {
        create(file, zip -> {
            try (var db = sessions.connect()) {
                db.setAutoCommit(false);
                var summary = sessions.get(db,id);
                if (summary.status().equals("ACTIVE") || (raw && !summary.raw()))
                    throw new IOException("Ineligible session");
                entry(zip,"SESSION_SUMMARY.json",JSON.toJson(counters(summary)));
                zip.putNextEntry(new ZipEntry("EVENTS.csv"));
                var csv = new BufferedWriter(new OutputStreamWriter(zip, StandardCharsets.UTF_8));
                csv.write("sequence,connection,elapsed_ms,direction,bytes\n");
                try (var stmt = db.prepareStatement("""
                        SELECT seq,connection_id,at,direction,size FROM network_events WHERE session_id=? ORDER BY seq""")) {
                    stmt.setString(1,id);
                    try (var rows = stmt.executeQuery()) {
                        while (rows.next()) {
                            String direction = allowed(rows.getString(4), "CLIENT_TO_SERVER","SERVER_TO_CLIENT",
                                    "CLIENT_TO_LISTENER","HTTP_REQUEST","HTTP_RESPONSE");
                            csv.write(rows.getLong(1) + "," + rows.getLong(2) + "," + (rows.getLong(3)-summary.started())
                                    + "," + direction + "," + rows.getLong(5) + "\n");
                        }
                    }
                }
                csv.flush();
                zip.closeEntry();
                if (raw) {
                    try (var stmt = db.prepareStatement(
                            "SELECT seq,payload FROM network_events WHERE session_id=? AND payload IS NOT NULL ORDER BY seq")) {
                        stmt.setString(1,id);
                        try (var rows = stmt.executeQuery()) {
                            while (rows.next()) {
                                zip.putNextEntry(new ZipEntry("payloads/" + rows.getLong(1) + ".bin"));
                                try (var in = rows.getBinaryStream(2)) { in.transferTo(zip); }
                                zip.closeEntry();
                            }
                        }
                    }
                }
            }
        });
    }
}
