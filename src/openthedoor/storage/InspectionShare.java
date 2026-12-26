package openthedoor.storage;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;
import java.util.zip.*;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonWriter;
import openthedoor.inspection.binary.BinaryTools;
import openthedoor.storage.InspectionService.Slice;
import openthedoor.storage.InspectionService.Source;
import static openthedoor.storage.ShareArchive.allowed;
import static openthedoor.storage.ShareArchive.entry;

/** V6 reads the same snapshot and uses the same aliases as the capture export.
 * No payload, digest, document value, title, author or free text passes through. */
final class InspectionShare {
    private static final Gson JSON=new GsonBuilder().setStrictness(Strictness.STRICT).serializeNulls().create();
    private static final String[] FORMATS={"ASCII","UTF-8","UTF-16","UTF-16BE","UTF-16LE","JSON","XML",
            "HTTP","DNS","WEBSOCKET","TLS","GZIP","ZLIB","DEFLATE","LZ4","ZSTANDARD","BROTLI"};
    private static final String[] FRAMING={"FIXED","DELIMITER","U16_BE","U16_LE","U32_BE","U32_LE","VARINT"};
    private static final String[] STATUS={"VALID","PARTIAL","RECOGNIZED","INSUFFICIENT","INVALID","UNSUPPORTED","UNKNOWN"};
    private static final String[] ANNOTATIONS=InspectionBook.KINDS.toArray(String[]::new);
    private static final String[] VERDICTS=Inquiries.STATES.toArray(String[]::new);
    private final Connection db;
    private final ZipOutputStream zip;
    private final CaptureExport.Aliases labels;
    private final Map<String,String> sessions;
    private final Map<Long,String> hypotheses;
    private final Map<String,Long> states=new TreeMap<>();
    private final Set<String> recognized=new TreeSet<>();
    private long badAnchors;

    InspectionShare(Connection db,ZipOutputStream zip,CaptureExport.Aliases labels,
                    Map<String,String> sessions,Map<Long,String> hypotheses){
        this.db=db;this.zip=zip;this.labels=labels;this.sessions=sessions;this.hypotheses=hypotheses;
    }

    /** Domain separation matters when the flow number equals the first packet number. */
    static String captureLink(CaptureExport.Aliases labels,String source,String kind,long id){
        return id<=0?null:labels.of(kind,kind+"/"+source+"/"+id);
    }

    private String observation(Source source,long seq){
        return source.capture()?captureLink(labels,source.id(),"packet",seq):
                seq<=0?null:labels.of("event","event/"+source.id()+"/"+seq);
    }

    private Map<String,Object> location(Source source,long flow,boolean reverse,boolean stream){
        var m=new LinkedHashMap<String,Object>();
        m.put("origin",source.capture()?"CAPTURE":"LISTENER");
        m.put("source",source.capture()?labels.of("capture",source.id()):sessions.getOrDefault(source.id(),"UNAVAILABLE"));
        String link=source.capture()?captureLink(labels,source.id(),"flow",flow):
                flow==0?null:labels.of("connection","connection/"+source.id()+"/"+flow);
        m.put("flow",link);
        m.put("reverse",reverse);
        if(stream)m.put("stream",labels.of("stream",link+"/"+reverse));
        return m;
    }

    private Map<String,Object> range(Slice s){
        var m=location(s.source(),s.flow(),s.reverse(),s.stream());
        m.put("basis",s.stream()?"RECONSTRUCTED":s.source().capture()?"FRAME":"EVENT");
        if(!s.stream())m.put("observation",observation(s.source(),s.seq()));
        m.put("offset",s.offset());m.put("length",s.length());
        return m;
    }

    private Map<String,Object> anchor(String raw){
        // Only accept the canonical project representation. Missing or extra fields
        // must never silently become new positions with default numeric values.
        if(raw!=null && raw.length()<=1024)try{
            var s=JSON.fromJson(raw,Slice.class);
            if(s!=null && JSON.toJson(s).equals(raw))return range(s);
        }catch(RuntimeException malformed){ /* never include parser text */ }
        badAnchors++;
        return Map.of("basis","UNREADABLE");
    }

    @FunctionalInterface
    private interface Row { Map<String,Object> read(ResultSet row)throws SQLException; }
    private long array(String name,String sql,Row row)throws SQLException,IOException{
        zip.putNextEntry(new ZipEntry(name+".json"));
        var out=new JsonWriter(new BufferedWriter(new OutputStreamWriter(zip,StandardCharsets.UTF_8)));
        long count=0;
        out.beginArray();
        try(var stmt=db.createStatement();var r=stmt.executeQuery(sql)){
            while(r.next()){
                var result=row.read(r);
                if(result!=null){JSON.toJson(result,Map.class,out);count++;}
            }
        }
        out.endArray();out.flush();zip.closeEntry();
        return count;
    }

    private long streams(boolean integrity)throws SQLException,IOException{
        return array(integrity?"STREAM_INTEGRITY":"STREAM_INVENTORY","""
                SELECT capture,source,flow,reverse,state,observed,unique_bytes,duplicate,retransmissions,gaps,
                    missing,overlaps,conflicts,extent,start_known,end_known,reset,fragmented,segments,partial_index,
                    first_seq,last_seq,revision FROM inspected_streams ORDER BY capture,source,flow,reverse""",r->{
            var source=new Source(r.getBoolean("capture"),r.getString("source"));
            var data=location(source,r.getLong("flow"),r.getBoolean("reverse"),true);
            data.put("basis","RECONSTRUCTED");
            String state=allowed(r.getString("state"),"CONTIGUOUS","PARTIAL","GAPPED","CONFLICTING","UNKNOWN");
            data.put("state",state);
            if(integrity){
                states.merge(state,1L,Long::sum);
                for(String key:List.of("observed","unique_bytes","duplicate","retransmissions","gaps","missing",
                        "overlaps","conflicts","extent"))data.put(key,r.getObject(key)==null?null:r.getLong(key));
                for(String key:List.of("start_known","end_known","reset","fragmented","partial_index"))
                    data.put(key,r.getObject(key)==null?null:r.getBoolean(key));
                long extent=r.getLong("extent");
                data.put("coverage",extent>0 && r.getObject("unique_bytes")!=null?(double)r.getLong("unique_bytes")/extent:null);
            }else{
                data.put("segments",r.getLong("segments"));
                data.put("policy",source.capture()?"FIRST_OBSERVATION":"ORDERED_READS");
                data.put("revision",allowed(r.getString("revision"),InspectionService.VERSION));
                data.put("flow_first",observation(source,r.getLong("first_seq")));
                data.put("flow_last",observation(source,r.getLong("last_seq")));
            }
            return data;
        });
    }

    private long findings(String file)throws SQLException,IOException{
        boolean framing=file.equals("FRAMING_HYPOTHESES"),candidate=file.equals("PROTOCOL_HYPOTHESES");
        String filter=framing?" LIKE ":" NOT LIKE ";
        return array(file,"""
                SELECT capture,source,seq,flow,reverse,stream,offset,length,format,status
                FROM packet_findings WHERE format"""+filter+"'FRAME/%'",r->{
            String format=r.getString("format");
            boolean compression=format.startsWith("ZIP/");
            String code=framing?allowed(format.substring(6),FRAMING):
                    compression?allowed(format.substring(4),"GZIP","ZLIB","DEFLATE","LZ4","ZSTANDARD","BROTLI"):
                    allowed(format,FORMATS);
            String status=framing?allowed(r.getString("status"),"HYPOTHESIS","PARTIAL","INSUFFICIENT","INVALID","LIMIT"):
                    allowed(r.getString("status"),STATUS);
            boolean supported=!code.equals("UNKNOWN") && (status.equals("VALID")||status.equals("RECOGNIZED")||status.equals("PARTIAL"));
            if(candidate && !supported)return null;
            var s=new Slice(new Source(r.getBoolean("capture"),r.getString("source")),r.getLong("seq"),r.getLong("flow"),
                    r.getBoolean("reverse"),r.getBoolean("stream"),r.getLong("offset"),r.getInt("length"));
            String ref=labels.of("analysis",JSON.toJson(s)+"/"+format);
            var data=new LinkedHashMap<String,Object>();
            data.put("analysis",ref);data.put("format",code);data.put("status",status);
            if(candidate){
                data.put("kind","FORMAT_CANDIDATE");
            }else{
                data.put("kind",framing?"FRAMING_TRIAL":compression?"DECOMPRESSION":"DECODING");
                data.put("range",range(s));
                if(!framing && supported && !status.equals("PARTIAL"))recognized.add(code);
            }
            return data;
        });
    }

    private long groups()throws SQLException,IOException{
        // Rows are streamed even for an imported database with more than 256 members per group.
        zip.putNextEntry(new ZipEntry("MESSAGE_GROUPS.json"));
        var out=new JsonWriter(new BufferedWriter(new OutputStreamWriter(zip,StandardCharsets.UTF_8)));
        out.beginArray();
        long count=0,last=0;
        try(var stmt=db.createStatement();var rows=stmt.executeQuery("""
                SELECT g.id,g.hypothesis<>'',m.group_id,CASE WHEN length(m.anchor)<=1024 THEN m.anchor END
                FROM inspection_groups g LEFT JOIN inspection_members m ON m.group_id=g.id
                ORDER BY g.id,m.anchor""")){
            while(rows.next()){
                long id=rows.getLong(1);
                if(count==0 || id!=last){
                    if(count>0)out.endArray().endObject();
                    out.beginObject().name("group").value(labels.of("group","group/"+id))
                            .name("hypothesis_present").value(rows.getBoolean(2)).name("members").beginArray();
                    count++;last=id;
                }
                if(rows.getObject(3)!=null)JSON.toJson(anchor(rows.getString(4)),Map.class,out);
            }
        }
        if(count>0)out.endArray().endObject();
        out.endArray();out.flush();zip.closeEntry();
        return count;
    }

    private long comparisons()throws SQLException,IOException{
        return array("BINARY_COMPARISONS","""
                SELECT id,CASE WHEN length(a)<=1024 THEN a END,CASE WHEN length(b)<=1024 THEN b END,
                    mode,identical,modified,inserted,deleted FROM binary_comparisons ORDER BY id""",r->
                Map.of("comparison",labels.of("comparison","comparison/"+r.getLong(1)),
                        "a",anchor(r.getString(2)),"b",anchor(r.getString(3)),
                        "mode",allowed(r.getString(4),"POSITION","ALIGNED","POSITION_LIMIT"),
                        "identical",r.getLong(5),"modified",r.getLong(6),"inserted",r.getLong(7),"deleted",r.getLong(8)));
    }

    private long annotations()throws SQLException,IOException{
        return array("PACKET_ANNOTATIONS","""
                SELECT a.id,a.kind,CASE WHEN length(a.anchor)<=1024 THEN a.anchor END,a.inquiry,i.status
                FROM packet_annotations a LEFT JOIN inquiries i ON a.inquiry=i.id ORDER BY a.id""",r->
                Map.of("annotation",labels.of("annotation","annotation/"+r.getLong(1)),
                        "kind",allowed(r.getString(2),ANNOTATIONS),"range",anchor(r.getString(3)),
                        "hypothesis",hypotheses.getOrDefault(r.getLong(4),"UNAVAILABLE"),
                        "verdict",allowed(r.getString(5),VERDICTS)));
    }

    void write(Map<String,Object> manifest)throws SQLException,IOException{
        var overview=new LinkedHashMap<String,Object>();
        long directions=streams(false);
        streams(true);
        overview.put("origins",List.of("CAPTURE_SUMMARY","SESSION_SUMMARY"));
        overview.put("directions",directions);
        overview.put("stream_integrity",states);
        overview.put("packet_analysis",findings("PACKET_ANALYSIS"));
        overview.put("recognized_formats",recognized);
        overview.put("format_candidates",findings("PROTOCOL_HYPOTHESES"));
        overview.put("framing_trials",findings("FRAMING_HYPOTHESES"));
        overview.put("profiles",Database.number(db,"SELECT count(*) FROM inspection_profiles"));
        overview.put("groups",groups());
        overview.put("comparisons",comparisons());
        overview.put("annotations",annotations());
        overview.put("unreadable_anchors",badAnchors);
        overview.put("offset_unit","Zero-based byte within the original frame, listener event or reconstructed direction.");
        overview.put("hypotheses","Format candidates and framing trials are derived. Annotation verdicts are user assessments.");
        overview.put("limits","Saved inspections only. The first observed byte wins conflicts. Missing bytes stay unknown. See INSPECTION_LIMITATIONS.md.");
        manifest.put("inspection",overview);
        manifest.put("modules",List.of("analyzer","investigations","network","diagnostics","integrity","discovery","inspection"));
        var privateData=new ArrayList<Object>((List<?>)manifest.get("excluded"));
        privateData.addAll(List.of("reconstructed bytes","decoder bodies","authors","free text","local proofs","profile parameters"));
        manifest.put("excluded",privateData);
        entry(zip,"DECODER_CAPABILITIES.json",JSON.toJson(Map.of(
                "window_bytes",BinaryTools.MAX_BYTES,"structured_bytes",262144,
                "readers",List.of("ASCII","UTF-8","UTF-16","JSON","XML","DNS","DNS_TCP","HTTP/1.x","WEBSOCKET"),
                "signatures_only",List.of("LZ4","ZSTANDARD"),"opaque",List.of("TLS","HTTPS","WSS"),
                "inflate",List.of("GZIP","ZLIB","EXPLICIT_RAW_DEFLATE"),"output_bytes",BinaryTools.MAX_BYTES,
                "max_ratio",128,"statuses",STATUS,"framing_trials",FRAMING)));
        entry(zip,"RECONSTRUCTION_REPORT.md","""
                # Saved TCP reconstructions

                Saved directions %d. States by direction %s.

                Join stream aliases between STREAM_INVENTORY and STREAM_INTEGRITY.
                CAPTURE references CAPTURE_SUMMARY and NETWORK_FLOWS. LISTENER references SESSION_SUMMARY.
                Flow bounds cover both directions. Reverse is relative to the stored flow orientation.
                Observation aliases refer to captured frames or listener events. Offsets count bytes from zero.
                Reconstructions and decoder results are derived from observations. The export does not replay inputs.
                """.formatted(directions,states));
        entry(zip,"INSPECTION_LIMITATIONS.md","""
                # Inspection scope

                Only saved results are included. Empty tables can mean no inspection was requested.
                No source or proof was reopened for this export. A deleted or changed source can leave a stale reference.
                UNREADABLE means that a saved position could not be decoded. No replacement position was inferred.
                A contiguous observed span does not establish a complete conversation or application message.
                The earliest observation wins conflicts. Gaps remain missing. Fragmented IP is not reassembled.
                Coverage is unique bytes divided by observed extent, or null if undefined. It excludes unseen traffic.
                Listener reads have no wire sequence numbers. They can span message boundaries.
                A format candidate joins PACKET_ANALYSIS by analysis alias. PARTIAL and signatures require verification.
                Framing trials include failed attempts. Neither framing nor a recognized structure identifies a service.
                Group hypotheses, profile values, notes, authors, raw bytes and local proof digests are withheld.
                Aliases are local to this archive. Byte counts, offsets and timing can still identify activity.
                """);
    }
}
