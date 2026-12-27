package openthedoor.storage;

import com.google.gson.Gson;
import com.google.gson.stream.JsonWriter;
import openthedoor.core.Workbench;
import openthedoor.scan.Analysis;
import openthedoor.scan.Coverage;
import openthedoor.scan.UniversalAnalyzer;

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
    private static final Set<String> CATEGORIES = Analysis.Options.CATEGORIES;
    private ShareArchive() {}

    @FunctionalInterface
    private interface Content {
        void write(ZipOutputStream zip) throws IOException, SQLException;
    }

    private static void create(Path file, Content content) throws SQLException, IOException {
        Path dest = file.toAbsolutePath().normalize();
        WorkspaceFiles.rejectLinks(dest);
        if (dest.getFileName()==null || !dest.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip")
                || Files.exists(dest,java.nio.file.LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Choose a new ZIP file");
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

    static void entry(ZipOutputStream zip, String name, String text) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(text.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    static String allowed(String value, String... options) {
        for (String s : options) if (s.equalsIgnoreCase(value)) return s;
        return "UNKNOWN";
    }

    private static Map<String,Object> counters(Sessions.Summary row) {
        var data = new LinkedHashMap<String,Object>();
        data.put("transport", allowed(row.mode(),"tcp-listen","http-listen","udp-listen","https-listen","ws-listen","wss-listen","tcp-proxy","auto","synthetic"));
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
        codex(store,p,file,1);
    }

    public static void codexV2(ProjectStore store, Project p, Path file) throws SQLException, IOException {
        codex(store,p,file,2);
    }

    public static void codexV3(ProjectStore store,Project p,Path file) throws SQLException,IOException {
        codex(store,p,file,3);
    }

    public static void codexV4(ProjectStore store,Project p,Path file) throws SQLException,IOException {
        codex(store,p,file,4);
    }

    public static void codexV5(ProjectStore store,Project p,Path file) throws SQLException,IOException {
        codex(store,p,file,5);
    }

    public static void codexV6(ProjectStore store,Project p,Path file) throws SQLException,IOException {
        codex(store,p,file,6);
    }

    public static void codexV7(ProjectStore store,Project p,Path file)throws SQLException,IOException {
        codex(store,p,file,7);
    }

    public static void codexV8(ProjectStore store,Project p,Path file)throws SQLException,IOException {
        codex(store,p,file,8);
    }

    private static void codex(ProjectStore store,Project p,Path file,int schema) throws SQLException,IOException {
        boolean extended=schema>=2;
        create(file, zip -> {
            var info = store.summary(p);
            var aliases = new HashMap<String,String>();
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
                    String alias="endpoint-" + (++offset);
                    if (extended) aliases.put(e.value(),alias);
                    writer.beginObject().name("alias").value(alias);
                    if(schema>=3) writer.name("source").value("project history").name("status").value("CANDIDATE_OR_MANUAL");
                    if (e.domain()!=null && !e.domain().isBlank())
                        writer.name("host_group").value(domains.computeIfAbsent(e.domain(), key -> domains.size()+1));
                    if (extended) {
                        writer.name("signals").beginArray();
                        for (String token:e.reason().split(" ")) {
                            String safe=ReviewReport.label(token);
                            if (!safe.equals("UNKNOWN")) writer.value(safe);
                        }
                        writer.endArray();
                    }
                    writer.name("evidence").value(allowed(e.reason(),"domain literal","reference or documentation",
                            "possible third-party service or telemetry","possible CDN or resource host",
                            "local or private address","possible API or service route","configuration or resource file",
                            "dynamic HTTP route","URL literal"));
                    writer.name("category").value(CATEGORIES.contains(e.category()) ? e.category() : "OTHER");
                    writer.name("confidence").value(allowed(e.confidence(),"HIGH","MEDIUM","LOW"));
                    writer.name("transport_hint").value(allowed(e.transport(),"HTTP","HTTPS","WS","WSS","TCP","UDP","MQTT","MQTTS","GRPC","GRPCS","AMQP","AMQPS","RTMP","RTMPS"));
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
            var recordings=new HashMap<String,String>();
            try (var db = new Sessions(p).connect();
                 var stmt = db.prepareStatement("SELECT * FROM sessions WHERE project_id=? ORDER BY started_at,id")) {
                stmt.setString(1,p.id());
                try (var rows = stmt.executeQuery()) {
                    while (rows.next()) {
                        var recording=Sessions.summary(rows);
                        var summary=counters(recording);
                        if (extended) {
                            String alias="session-"+(recordings.size()+1);
                            recordings.put(recording.id(),alias);
                            summary.put("alias",alias);
                            if(schema>=3) summary.put("source","SESSION_COUNTERS");
                        }
                        JSON.toJson(summary,Map.class,writer);
                    }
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
            if (extended) research(zip,store,p,aliases,recordings,schema);
            entry(zip,"SYSTEM_INFO.json",JSON.toJson(Map.of("application",Workbench.VERSION,"java",Runtime.version().feature(),
                    "platform", File.separatorChar == '\\' ? "Windows" : "Unix-like")));
        });
    }

    @FunctionalInterface interface Sequence { void write(ReviewReport.Rows rows) throws IOException; }
    private static void array(ZipOutputStream zip,String name,Sequence sequence) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        var json=new JsonWriter(new BufferedWriter(new OutputStreamWriter(zip,StandardCharsets.UTF_8)));
        json.beginArray();
        sequence.write(row->JSON.toJson(row,ReviewReport.Row.class,json));
        json.endArray();
        json.flush();
        zip.closeEntry();
    }
    private static void research(ZipOutputStream zip,ProjectStore store,Project p,Map<String,String> aliases,Map<String,String> sessions,int schema)
            throws IOException, SQLException {
        var research=new Research(store,p);
        var runs=research.runs();
        long latest=runs.isEmpty()?0:runs.getFirst().id();
        var data=latest==0?null:research.data(latest);
        var report=new ReviewReport(data,aliases);
        var manifest=new LinkedHashMap<String,Object>(Map.of("schema","openthedoor.codex/"+schema,"producer",Workbench.VERSION,
                "inventory","latest structured analysis","endpoints","project history","analyses",runs.size(),
                "identifiers","export-local","offset_unit","byte within decompressed file, -1 if unavailable",
                "redactions",List.of("paths","strings","notes","payloads","hosts","URIs","previews")));
        if(schema>=4){
            manifest.put("date",java.time.Instant.now().toString());
            manifest.put("project","project-1");
            manifest.put("modules",List.of("analyzer","investigations","network","diagnostics","integrity"));
            manifest.put("excluded",List.of("listener labels","routes","headers","credentials","certificates","keys","addresses","payloads"));
            manifest.put("limitations",List.of("Network summaries cover V2 listeners and committed data only.",
                    "Stop active writers for a stable cross-module comparison.",
                    "TCP fragments and WS frames are not application message boundaries.",
                    "UDP losses before receipt cannot be measured. Classification is a hypothesis."));
        }

        if(schema<5)entry(zip,"MANIFEST.json",JSON.toJson(manifest));
        array(zip,"ARTIFACT_INVENTORY.json",report::files);
        array(zip,"TECHNOLOGY_REPORT.json",out->report.facts(row->{
            if (row.kind().equals("ENGINE") || row.kind().equals("PROTOCOL")) out.add(row);
        }));
        array(zip,"FINDINGS.json",report::endpoints);
        array(zip,"EVIDENCE.json",report::facts);
        var engines=new LinkedHashSet<String>();
        var warnings=new TreeMap<String,Integer>();
        report.facts(row->{
            if (row.kind().equals("ENGINE")) engines.add(row.label()+" / "+row.status()+" / "+row.file());
            if (row.kind().equals("WARNING")) warnings.merge(row.label(),1,Integer::sum);
        });
        entry(zip,"ENGINE_REPORT.md","# Components and engine candidates\n\n"
                +(engines.isEmpty()?"No evidence available.":"- "+String.join("\n- ",engines))
                +"\n\nAn embedded component may be secondary. Inspect the matching file aliases and evidence.\n");
        var book=new Inquiries(store,p);
        var notes=new StringBuilder("# Project hypotheses\n\nFree text is withheld. Proof references refer to the latest analysis.\n\n");
        int count=0;
        var hypotheses=new HashMap<Long,String>();
        for (var item:book.list()) {
            if(schema>=4)hypotheses.put(item.id(),"hypothesis-"+(count+1));
            var links=book.links(item.id());
            notes.append("- hypothesis-").append(++count).append(" / ").append(ReviewReport.label(item.status()));
            if (item.pinned()) notes.append(" / pinned");
            int prior=0,recordings=0;
            for (var link:links) {
                if (link.run()==0) {
                    recordings++;
                    notes.append(" / ").append(sessions.getOrDefault(link.session(),"recording unavailable"));
                }
                else if (link.run()==latest) notes.append(" / proof-").append(link.position()+1);
                else prior++;
            }
            notes.append(" / earlier observations ").append(prior).append(" / session links ").append(recordings).append('\n');
        }
        entry(zip,"HYPOTHESES.md",notes.toString());
        if(schema>=4)NetworkShare.write(zip,store,p,sessions,hypotheses);
        if(schema>=5)try(var db=store.connect(p)){
            db.setAutoCommit(false);
            var capture=new CaptureShare(db,zip,aliases,hypotheses,schema>=6?sessions:null);
            capture.write(manifest);
            if(schema>=7)capture.protocols(manifest);
            if(schema>=8)capture.servers(manifest);
            db.rollback();
            entry(zip,"MANIFEST.json",JSON.toJson(manifest));
        }
        var counts=new TreeMap<String,Map<String,Integer>>();
        var changes=new LinkedHashMap<String,String>();
        if (runs.size()>1) {
            var previous=research.data(runs.get(1).id());
            Map<String,String> ids=new HashMap<>();
            int index=0;
            for (var f:previous.artifacts()) ids.put(f.path(),"previous-file-"+(++index));
            index=0;
            for (var f:data.artifacts()) ids.put(f.path(),"file-"+(++index));
            for (var row:Research.compare(previous,data)) {
                counts.computeIfAbsent(row.kind(),k->new TreeMap<>()).merge(row.state(),1,Integer::sum);
                if (row.state().equals("SAME")) continue;
                if (row.kind().equals("FILE")) changes.put(ids.get(row.key()),row.state());
                if (row.kind().equals("ENDPOINT") && aliases.containsKey(row.key())) changes.put(aliases.get(row.key()),row.state());
            }
        }
        entry(zip,"VERSION_DIFF.json",JSON.toJson(Map.of("available",runs.size()>1,
                "scope","previous vs latest structured run","counts",counts,"changes",changes)));
        if(schema>=3) validation(zip,data,report,runs);
        entry(zip,"ANALYSIS_LIMITATIONS.md","# Scope\n\n"
                +(data==null?"No structured analysis yet.":("Format "+ReviewReport.label(data.format())
                    +"\n\nScanner budget reached or module failed "+data.limited()
                    +"\n\nDuration (ms) "+data.durationMs()+"\n\nWarnings "+warnings))
                +"\n\nMetadata uses bounded prefixes. Static observations do not prove an active service or transport.\n");
        entry(zip,"RECOMMENDED_NEXT_STEPS.md","# Next steps\n\n"
                +(data==null?"Analyze an authorized local client.":
                ((data.limited() || !warnings.isEmpty())?"Review partial files and warnings first. ":"")
                +(Coverage.of(data).backends()>0?"Check backend candidates against independent sources. ":"")
                +"Join ROLE references to endpoint aliases. Match evidence by related alias. "
                +"Use file references to separate locations and compare with authorized session counts. "
                +"Verify unresolved hypotheses in the local project before accepting them.")+"\n");
    }

    private static void validation(ZipOutputStream zip,Analysis data,ReviewReport report,List<Research.Summary> runs)
            throws IOException {
        var c=Coverage.of(data);
        var coverage=new LinkedHashMap<String,Object>();
        coverage.put("available",data!=null);
        coverage.put("inventoried",c.inventoried());
        coverage.put("analyzed",c.analyzed());
        coverage.put("partial",c.partial());
        coverage.put("ignored",c.ignored());
        coverage.put("unsupported",c.unsupported());
        coverage.put("invalid",c.invalid());
        coverage.put("recognized_only_within_unsupported",c.recognized());
        coverage.put("missing_structural_readers",c.missing().stream().map(ReviewReport::label).distinct().toList());
        coverage.put("disabled",c.disabled().stream().map(ReviewReport::label).distinct().toList());
        coverage.put("fragments",c.fragments());
        coverage.put("limited",data!=null&&data.limited());
        entry(zip,"ANALYSIS_COVERAGE.json",JSON.toJson(coverage));
        var used=new TreeSet<String>();
        if(data!=null)for(var f:data.facts())used.add(ReviewReport.analyzer(f.analyzer())+" "+ReviewReport.version(f.analyzer(),f.analyzerVersion()));
        entry(zip,"ANALYZER_CAPABILITIES.json",JSON.toJson(Map.of("exporter_builtin",new UniversalAnalyzer().modules(),
                "optional_adapter","AAPT2 / APK / badging only","recorded_evidence_producers",used)));
        array(zip,"PRIORITY_FINDINGS.json",out->report.endpoints(row->{
            if(Set.of("BACKEND","LOGIN","API").contains(row.label())&&!row.group().equals("LOW"))out.add(row);
        }));
        entry(zip,"VALIDATION_SUMMARY.md","# Validation scope\n\n"
                +(data==null?"No structured analysis is available.":("Latest structured run. Cache reused "+runs.getFirst().cached()
                +". Observed structural results "+c.analyzed()+" / "+c.inventoried()+". Partial "+c.partial()
                +". Unresolved fragments "+c.fragments()+". Potential backend addresses "+c.backends()+"."))
                +"\n\nROLE is a static hypothesis. Its related proof is one source. Join all EVIDENCE.related values to ROLE.ref. "
                +"Match proof.file with the inventory digest. Blank producer versions are unavailable for older observations. "
                +"SESSION_SUMMARY reports independent counters. HYPOTHESES contains user assessments. "
                +"No ground truth or live service validation is implied.\n");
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
