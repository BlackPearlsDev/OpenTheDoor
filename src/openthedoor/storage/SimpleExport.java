package openthedoor.storage;

import com.google.gson.Gson;
import com.google.gson.stream.JsonWriter;
import openthedoor.core.Workbench;
import openthedoor.scan.Analysis;
import openthedoor.storage.AutoMessages.Row;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static openthedoor.storage.ShareArchive.allowed;
import static openthedoor.storage.ShareArchive.entry;

/** Snapshot of one simple workspace. No query for the project's latest run or another observation. */
public final class SimpleExport {
    private SimpleExport() {}
    private static final Gson JSON = new Gson();
    private static final String[] FORMATS = {
            "TCP", "UDP", "WS", "WSS", "HTTP", "HTTPS", "DNS", "WEBSOCKET", "TLS", "DTLS", "QUIC", "PROFILE",
            "ASCII", "UTF-8", "UTF-16", "UTF-16LE", "UTF-16BE", "TEXT", "JSON", "XML", "BINARY",
            "GZIP", "ZLIB", "DEFLATE","LZ4","ZSTD","BROTLI","HTTP/2","HTTP/3","MSGPACK","CBOR","BSON","AMF0","AMF3","PROTOBUF"
    };
    private static final String[] NOTES = {
            "NO_BYTES", "TCP_RESET", "CONFLICT", "GAP", "PROFILE", "TRUNCATED", "PREVIEW_LIMIT", "DECODED", "FRAGMENT",
            "BINARY", "ENCRYPTED", "COMPRESSED","FRAMED","FRAMED_PREVIEW","CANDIDATE","PROTO_WIRE","UNSUPPORTED"
    };

    public static void write(Path path, Analysis analysis, List<Row> rows, List<Row> selected) throws IOException {
        write(path, analysis, rows, selected, false);
    }

    /** Selected rows must belong to this exact snapshot. Selection only adds filtered metadata. */
    public static void write(Path path, Analysis analysis, List<Row> rows, List<Row> selected, boolean demo)
            throws IOException {
        write(path,analysis,rows,selected,demo,false);
    }

    /** Only the separately confirmed selection can contain local rendered values. Never raw packet bytes. */
    public static void write(Path path, Analysis analysis, List<Row> rows, List<Row> selected, boolean demo,
                             boolean includeReadable) throws IOException {
        if(includeReadable && selected.isEmpty())throw new IllegalArgumentException("Empty selection");
        if (rows.size() > AutoWindow.LIMIT || selected.size() > rows.size())
            throw new IllegalArgumentException("Invalid window");
        var window = List.copyOf(rows);
        Set<Row> include = Collections.newSetFromMap(new IdentityHashMap<>());
        include.addAll(selected);
        if (include.size() != selected.size() || window.stream().filter(include::contains).count() != selected.size())
            throw new IllegalArgumentException("Unknown selection");
        Path target = path.toAbsolutePath().normalize();
        WorkspaceFiles.rejectLinks(target);
        if (target.getFileName() == null || !target.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip")
                || !Files.notExists(target, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Choose a new ZIP file");
        var tmp = Files.createTempFile(target.getParent(), ".otd-", ".partial");
        try {
            try (var zip = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp, LinkOption.NOFOLLOW_LINKS)))) {
                entry(zip, "MANIFEST.json", JSON.toJson(Map.of(
                        "schema", "openthedoor.simple/2", "producer", Workbench.VERSION, "demo", demo,
                        "analysis", analysis != null, "window_rows", window.size(), "window_limit", AutoWindow.LIMIT,
                        "selected_summaries", include.size(),
                        "private_selection_requested",includeReadable,
                        "excluded_from_aggregates", List.of("client files", "paths", "free text", "timestamps",
                                "source identifiers","hashes","addresses","previews","decoded values","payloads","credentials"))));
                entry(zip, "LIMITATIONS.md", """
                        # Scope

                        The current analysis and one bounded display window are included.
                        A window may contain fragments, gaps and incomplete or changing results.
                        Rows do not count original packets. Missing data and unknown losses cannot be inferred.
                        Forward and reverse describe flow orientation. Sender and receiver require a known local side.
                        Application aliases describe observations and can include incomplete or uncertain identity.
                        UNKNOWN groups also include an owner whose relationship to the selected game is unproven.
                        Static roles, endpoint candidates and technology hints are hypotheses.
                        Evidence offsets refer to decompressed input files. A negative offset means unavailable.
                        Destination aliases link aggregate format counts to any selected summaries in this ZIP only.
                        One event can yield several rows. Its alias refers to the first contributing event.
                        Only a separate opt-in adds selected readable values in PRIVATE_MESSAGES.json.
                        Those values may contain secrets even when masked. Review the archive before sharing.
                        """);
                if (analysis != null) analysis(zip, analysis);
                observation(zip, window, include, includeReadable);
            }
            Files.move(tmp, target);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static void analysis(ZipOutputStream zip, Analysis analysis) throws IOException {
        entry(zip, "DISCOVERIES.json", JSON.toJson(Map.of(
                "format", ReviewReport.label(analysis.format()), "files", analysis.artifacts().size(),
                "observations", analysis.facts().size(), "candidates", analysis.endpoints().size(),
                "limited", analysis.limited())));
        var report = new ReviewReport(analysis, null);
        // The review engine replaces file paths and candidate addresses with aliases.
        // Only facts and inferred roles are used. Its file inventory would include private digests.
        zip.putNextEntry(new ZipEntry("EVIDENCE_AND_HYPOTHESES.json"));
        var writer = new JsonWriter(new BufferedWriter(new OutputStreamWriter(zip, UTF_8)));
        writer.beginArray();
        report.facts(fact -> {
            switch (fact.kind()) {
                case "ENGINE", "PROTOCOL", "WARNING", "ENDPOINT" -> JSON.toJson(fact, ReviewReport.Row.class, writer);
            }
        });
        report.endpoints(role -> JSON.toJson(role, ReviewReport.Row.class, writer));
        writer.endArray();
        writer.flush();
        zip.closeEntry();
    }

    private record Summary(String event, String flow, String destination, String direction, String format,
                           String category, String result, int bytes, String application, String stage) {}

    private static String format(String value) {
        if (value == null || value.length() > 64) return "UNKNOWN";
        String[] parts = value.split(" → ", 5);
        if (parts.length > 4) return "UNKNOWN";
        for (int i = 0; i < parts.length; i++) parts[i] = allowed(parts[i], FORMATS);
        return String.join(" → ", parts);
    }

    private static void observation(ZipOutputStream zip, List<Row> rows, Set<Row> selected,boolean includeReadable) throws IOException {
        var aliases = new CaptureExport.Aliases();
        var formats = new TreeMap<String,Integer>();
        var categories = new TreeMap<String,Integer>();
        var results = new TreeMap<String,Integer>();
        var directions = new TreeMap<String,Integer>();
        var destinations = new TreeMap<String,Map<String,Integer>>();
        var flows = new HashSet<Long>();
        var details = new ArrayList<Summary>();
        var owners=new TreeMap<String,Map<String,Map<String,Integer>>>();
        var stages=new TreeMap<String,Integer>();
        var sources=new TreeMap<String,Integer>();
        var reasons=new TreeMap<String,Integer>();
        var opaque=new TreeMap<String,Integer>();
        var unavailable=new TreeMap<String,Integer>();
        var values=new ArrayList<Map<String,Object>>();
        for (var row : rows) {
            String format = format(row.format());
            String category = allowed(row.category(), "READABLE", "BINARY", "ENCRYPTED", "UNKNOWN");
            String direction = allowed(row.direction(), "SENT", "RECEIVED", "FORWARD", "REVERSE");
            String result = allowed(row.note(), NOTES);
            var id=row.identity();
            String key=id.confidence().equals("UNKNOWN")?"UNKNOWN":aliases.of("application",
                    String.join("/",id.instance(),id.packageName(),Long.toString(id.pid()),Long.toString(id.uid()),id.process()));
            var owner=owners.computeIfAbsent(key,k->new TreeMap<>());
            for(var item:Map.of("formats",format,"confidence",id.confidence(),"origin",id.origin(),"group",id.group()).entrySet())
                owner.computeIfAbsent(item.getKey(),k->new TreeMap<>()).merge(item.getValue(),1,Integer::sum);
            String stage=allowed(row.stage(),"OBSERVED","REASSEMBLED","DECOMPRESSED","DECODED","UNAVAILABLE");
            String transport=allowed(row.transport(),FORMATS);
            stages.merge(stage,1,Integer::sum);
            sources.merge(allowed(row.serverOrigin(),"DNS","HTTP","TLS","IP","PEER"),1,Integer::sum);
            if(row.seq()!=row.lastSeq())stages.merge("MULTI_EVENT",1,Integer::sum);
            String reason=allowed(row.reason(),NOTES);
            reasons.merge(reason,1,Integer::sum);
            if(category.equals("BINARY") || category.equals("UNKNOWN"))
                unavailable.merge(transport+"/"+result,1,Integer::sum);
            if(category.equals("ENCRYPTED"))opaque.merge(format+"/"+result,1,Integer::sum);
            formats.merge(format, 1, Integer::sum);
            categories.merge(category, 1, Integer::sum);
            directions.merge(direction, 1, Integer::sum);
            results.merge(result, 1, Integer::sum);
            String destination = row.destination() == null || row.destination().isBlank() ? ""
                    : aliases.of("destination", row.destination());
            if (!destination.isEmpty()) destinations.computeIfAbsent(destination, dest -> new TreeMap<>())
                    .merge(format, 1, Integer::sum);
            if (row.flow() > 0) flows.add(row.flow());
            if (selected.contains(row)) {
                details.add(new Summary(
                        row.seq() > 0 ? aliases.of("event", "event/" + row.seq()) : "",
                        row.flow() > 0 ? aliases.of("flow", "flow/" + row.flow()) : "",
                        destination, direction, format, category, result, row.size(),key,stage));
                if(includeReadable && category.equals("READABLE") && !row.content().isBlank()
                        && row.content().length()<=17000)
                    values.add(Map.of("summary",details.size(),"format",format,"rendered",row.content()));
            }
        }
        entry(zip, "NETWORK.json", JSON.toJson(Map.of(
                "distinct_destinations", destinations.size(), "known_flows", flows.size(),
                "directions", directions, "formats_by_destination", destinations)));
        entry(zip, "DECODING.json", JSON.toJson(Map.of(
                "formats", formats, "categories", categories, "results", results)));
        entry(zip,"APPLICATIONS.json",JSON.toJson(owners));
        entry(zip,"RECONSTRUCTION.json",JSON.toJson(Map.of("stages",stages,"interpretations",reasons,
                "remote_evidence",sources,"unknown_by_transport_and_limit",unavailable,"protected",opaque)));
        if(includeReadable)entry(zip,"PRIVATE_MESSAGES.json",JSON.toJson(values));
        if (!details.isEmpty()) entry(zip, "SELECTED_SUMMARIES.json", JSON.toJson(details));
    }
}
