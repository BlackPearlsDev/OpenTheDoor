package openthedoor.storage;

import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.sql.*;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.stream.JsonWriter;
import openthedoor.lab.Protocol.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static openthedoor.storage.ShareArchive.allowed;
import static openthedoor.storage.ShareArchive.entry;

/** Codex V7. Project models are private. Only enumerated codes, measurements and per-ZIP aliases leave this class. */
final class LabShare {
    private static final Gson JSON=new GsonBuilder().serializeNulls().create();
    private final Connection db;
    private final ZipOutputStream zip;
    private final CaptureExport.Aliases labels;
    private final InspectionShare inspection;

    LabShare(Connection db,ZipOutputStream zip,CaptureExport.Aliases labels,InspectionShare inspection){
        this.db=db;
        this.zip=zip;
        this.labels=labels;
        this.inspection=inspection;
    }

    private String alias(String kind,Object key){return labels.of(kind,kind+"/"+key);}
    private static String direction(String code){return allowed(code,"A","B","BOTH");}
    private static String decision(String code){return allowed(code,"POSSIBLE","LIKELY","VALIDATED_ON_CORPUS","REFUTED");}
    private static String cohort(String code){return allowed(code,"DEVELOPMENT","VALIDATION","COUNTEREXAMPLE","INCOMPATIBLE");}
    private static String status(String code){
        return allowed(code,"SUCCESS","PARTIAL","INVALID","INCOMPLETE","UNSUPPORTED","AMBIGUOUS","LIMIT",
                       "UNAVAILABLE","ENCRYPTED","CONFLICT","STALE","TRUNCATED","ERROR");
    }
    private Map<String,Object> version(String profile,int version){
        var m=new LinkedHashMap<String,Object>();
        m.put("profile",alias("profile",profile));
        m.put("version",version);
        return m;
    }

    @FunctionalInterface private interface Row {
        void write(ResultSet r,JsonWriter writer)throws SQLException,IOException;
    }
    private void array(String name,String sql,Row render)throws SQLException,IOException{
        zip.putNextEntry(new ZipEntry(name+".json"));
        var out=new JsonWriter(new BufferedWriter(new OutputStreamWriter(zip,UTF_8)));
        out.beginArray();
        try(var q=db.createStatement();var r=q.executeQuery(sql)){
            while(r.next())render.write(r,out);
        }
        out.endArray();
        out.flush();
        zip.closeEntry();
    }
    private static void emit(JsonWriter w,Map<String,?> row){JSON.toJson(row,Map.class,w);}

    private void definitions()throws IOException,SQLException{
        String versions="SELECT * FROM lab_versions ORDER BY profile,version";
        array("PROTOCOL_DEFINITIONS",versions,(r,w)->{
            Profile p=LabStore.read(r);
            var row=version(p.id(),p.version());
            row.put("format","otd.protocol/1");
            row.put("transport",allowed(p.transport(),"ANY","TCP","UDP","HTTP","HTTPS","WS","WSS"));
            row.put("messages",p.messages().size());
            row.put("pipeline_steps",p.pipeline().size());
            var f=p.framing();
            var framing=new LinkedHashMap<String,Object>();
            framing.put("kind",allowed(f.kind(),"SINGLE","FIXED","DELIMITER","NUL","CRLF","LENGTH","VARINT","JSON"));
            framing.put("minimum",f.min());
            framing.put("maximum",f.max());
            if(f.kind().equals("FIXED"))framing.put("size",f.size());
            if(Set.of("LENGTH","VARINT").contains(f.kind())){
                framing.put("offset",f.offset());
                if(f.kind().equals("LENGTH")){
                    framing.put("width",f.width());
                    framing.put("order",allowed(f.order(),"BE","LE"));
                }
                framing.put("header",f.header());
                framing.put("inclusive",f.inclusive());
            }
            row.put("framing",framing);
            emit(w,row);
        });
        array("MESSAGE_STRUCTURES",versions,(r,w)->{
            Profile p=LabStore.read(r);
            int i=0;
            for(var m:p.messages()){
                var row=version(p.id(),p.version());
                row.put("message",alias("message",p.id()+"/"+m.name()));
                row.put("position",i++);
                row.put("identifier_present",!m.id().isEmpty());
                row.put("direction",direction(m.direction()));
                row.put("top_level_fields",m.fields().size());
                emit(w,row);
            }
        });
        array("FIELD_DEFINITIONS",versions,(r,w)->{
            Profile p=LabStore.read(r);
            for(var m:p.messages()){
                var key=alias("message",p.id()+"/"+m.name());
                fields(p,key,key,m.fields(),w);
            }
        });
        array("DECODING_PIPELINES",versions,(r,w)->{
            Profile p=LabStore.read(r);
            int i=0;
            for(var s:p.pipeline()){
                var row=version(p.id(),p.version());
                row.put("position",i++);
                row.put("kind",allowed(s.kind(),"RANGE","HEX","BASE64","GZIP","ZLIB","DEFLATE",
                        "ASCII","UTF8","UTF16LE","UTF16BE","JSON","XML"));
                if(s.kind().equals("RANGE")){
                    row.put("offset",s.offset());
                    row.put("size",s.size());
                }
                emit(w,row);
            }
        });
    }

    private void fields(Profile p,String message,String parent,List<Field> items,JsonWriter w){
        int i=0;
        for(var f:items){
            var row=version(p.id(),p.version());
            String key=alias("field",parent+"/"+f.name());
            row.put("message",message);
            row.put("parent",parent);
            row.put("field",key);
            row.put("position",i++);
            row.put("type",allowed(f.type(),"INT8","UINT8","INT16","UINT16","INT32","UINT32","INT64","UINT64",
                    "FLOAT32","FLOAT64","BOOLEAN","ENUM","FLAGS","BYTES","ASCII","UTF8","UTF16LE","UTF16BE",
                    "VARINT","STRUCT","RESERVED"));
            row.put("offset",f.offset());
            row.put("size",f.size());
            row.put("order",allowed(f.order(),"BE","LE"));
            row.put("prefix_width",f.prefix());
            row.put("count",f.count());
            if(!f.countFrom().isEmpty())row.put("count_from",alias("field",parent+"/"+f.countFrom()));
            if(!f.lengthFrom().isEmpty())row.put("length_from",alias("field",parent+"/"+f.lengthFrom()));
            if(!f.condition().isEmpty())
                row.put("conditional_on",alias("field",parent+"/"+f.condition().split("=",2)[0]));
            row.put("delimited",!f.delimiter().isEmpty());
            row.put("constant",!f.constant().isEmpty());
            row.put("minimum_set",!f.min().isEmpty());
            row.put("maximum_set",!f.max().isEmpty());
            row.put("labels",f.labels().size());
            emit(w,row);
            fields(p,message,key,f.children(),w);
        }
    }

    private void evidence(Map<String,Object> overview)throws IOException,SQLException{
        Map<String,Integer> origins=new TreeMap<>(),groups=new TreeMap<>();
        long samples=Database.number(db,"SELECT count(*) FROM lab_samples");
        overview.put("samples",samples);
        overview.put("distinct_samples_tested",Database.number(db,"SELECT count(DISTINCT sample) FROM lab_outcomes"));
        overview.put("origins",origins);
        overview.put("cohorts",groups);
        array("PROTOCOL_EVIDENCE","""
            SELECT profile,id,active,anchor,cohort,size,integrity FROM lab_samples ORDER BY profile,id""",(r,w)->{
            var row=new LinkedHashMap<String,Object>();
            String anchor=r.getString("anchor");
            Map<String,Object> range=anchor==null?Map.of("origin","SYNTHETIC"):inspection.anchor(anchor);
            String group=cohort(r.getString("cohort"));
            origins.merge((String)range.getOrDefault("origin","UNKNOWN"),1,Integer::sum);
            groups.merge(group,1,Integer::sum);
            row.put("profile",alias("profile",r.getString("profile")));
            row.put("sample",alias("sample",r.getLong("id")));
            row.put("active",r.getBoolean("active"));
            row.put("cohort",group);
            row.put("bytes",r.getInt("size"));
            row.put("range",range);
            row.put("integrity",allowed(r.getString("integrity"),"COMPLETE","FRAGMENTED","INCOMPLETE",
                    "INVALID","CONFLICT","ENCRYPTED","PARTIAL","TRUNCATED"));
            emit(w,row);
        });
        overview.put("counterexamples",groups.getOrDefault("COUNTEREXAMPLE",0));
        array("SEQUENCE_ANALYSIS","""
            SELECT profile,id,series,direction,at,
                   row_number() OVER win AS position, lag(at) OVER win AS previous
            FROM lab_samples WINDOW win AS (PARTITION BY profile,series ORDER BY at=-1,at,id)
            ORDER BY profile,series,position""",(r,w)->{
            var row=new LinkedHashMap<String,Object>();
            String id=r.getString("profile");
            row.put("profile",alias("profile",id));
            row.put("series",alias("series",id+"/"+r.getString("series")));
            row.put("sample",alias("sample",r.getLong("id")));
            row.put("direction",direction(r.getString("direction")));
            row.put("position",r.getLong("position"));
            long time=r.getLong("at"),prev=r.getLong("previous");
            row.put("interval_ms",r.wasNull()||time<0||prev<0?null:time-prev);
            row.put("timestamp_available",time>=0);
            emit(w,row);
        });
    }

    private Map<String,Object> test(ResultSet r)throws SQLException{
        var row=version(r.getString("profile"),r.getInt("version"));
        row.put("report",alias("report",r.getLong("report")));
        row.put("engine",allowed(r.getString("engine"),"lab/1.0"));
        row.put("assessment",decision(r.getString("decision")));
        return row;
    }
    private void trials(Map<String,Object> overview)throws SQLException,IOException{
        overview.put("reports",Database.number(db,"SELECT count(*) FROM lab_reports"));
        overview.put("comparisons",Database.number(db,"SELECT count(*) FROM lab_reports WHERE other IS NOT NULL"));
        array("PROTOCOL_TEST_RESULTS","""
            SELECT r.profile,r.version,r.id report,r.engine,r.decision,r.other,o.*
            FROM lab_reports r JOIN lab_outcomes o ON r.id=o.report ORDER BY r.id,o.position""",(r,w)->{
            var row=test(r);
            row.put("sample",alias("sample",r.getLong("sample")));
            row.put("status",status(r.getString("status")));
            for(String key:List.of("position","complete","partial","invalid","ambiguous","remaining","failed"))
                row.put(key,r.getLong(key));
            if(r.getString("other_status")!=null){
                row.put("other_version",r.getInt("other"));
                row.put("other_status",status(r.getString("other_status")));
                for(String key:List.of("complete","partial","invalid","ambiguous","remaining","failed"))
                    row.put("other_"+key,r.getLong("other_"+key));
            }
            emit(w,row);
        });
        array("FRAMING_VALIDATION","""
            SELECT r.profile,r.version,r.id report,r.engine,r.decision,r.samples,
                coalesce(sum(o.status='SUCCESS'),0) successes,coalesce(sum(o.remaining),0) unexplained,
                coalesce(sum(o.complete),0) complete,coalesce(sum(o.partial),0) partial
            FROM lab_reports r LEFT JOIN lab_outcomes o ON o.report=r.id GROUP BY r.id ORDER BY r.id""",(r,w)->{
            var row=test(r);
            for(String key:List.of("samples","successes","unexplained","complete","partial"))row.put(key,r.getLong(key));
            emit(w,row);
        });
        array("PROFILE_VERSION_DIFF","""
            SELECT r.profile,r.version,r.id report,r.engine,r.decision,r.other,r.samples
            FROM lab_reports r WHERE r.other IS NOT NULL ORDER BY r.id""",(r,w)->{
            var row=test(r);
            String id=r.getString("profile");
            Profile first=get(id,r.getInt("other")),second=get(id,r.getInt("version"));
            row.put("other_version",first.version());
            row.put("samples",r.getInt("samples"));
            row.put("framing_changed",!first.framing().equals(second.framing()));
            row.put("pipeline_changed",!first.pipeline().equals(second.pipeline()));
            Map<String,Message> a=new HashMap<>(),b=new HashMap<>();
            first.messages().forEach(m->a.put(m.name(),m));
            second.messages().forEach(m->b.put(m.name(),m));
            var changed=new TreeMap<String,String>();
            var names=new HashSet<>(a.keySet());
            names.addAll(b.keySet());
            for(String name:names)if(!Objects.equals(a.get(name),b.get(name)))
                changed.put(alias("message",id+"/"+name),!a.containsKey(name)?"ADDED":!b.containsKey(name)?"REMOVED":"MODIFIED");
            row.put("message_changes",changed);
            emit(w,row);
        });

        zip.putNextEntry(new ZipEntry("PROTOCOL_HYPOTHESES.md"));
        var writer=new BufferedWriter(new OutputStreamWriter(zip,UTF_8));
        writer.write("# Protocol assessments\n\nDecisions apply only to the tested corpus. Text and authors are private.\n\n");
        try(var q=db.createStatement();var r=q.executeQuery("""
            SELECT id,profile,version,decision,samples FROM lab_reports ORDER BY id""")){
            while(r.next())writer.write("- "+alias("profile",r.getString(2))+" v"+r.getInt(3)+" / "+alias("report",r.getLong(1))
                +" / "+decision(r.getString(4))+" / samples "+r.getInt(5)+"\n");
        }
        writer.flush();
        zip.closeEntry();
    }

    private Profile get(String id,int version)throws SQLException{
        return Database.one(db,"SELECT * FROM lab_versions WHERE profile=? AND version=?",LabStore::read,id,version);
    }

    void write(Map<String,Object> manifest)throws SQLException,IOException{
        var overview=new LinkedHashMap<String,Object>();
        var profiles=new ArrayList<Map<String,Object>>();
        overview.put("profiles",profiles);
        overview.put("revisions",Database.number(db,"SELECT count(*) FROM lab_versions"));
        overview.put("scope","Saved versions and local trials. Join sample aliases to PROTOCOL_EVIDENCE. See PROTOCOL_LIMITATIONS.");
        overview.put("excluded",List.of("profile names","text","constants","values","identifiers","proofs","fixtures","raw data"));
        array("PROTOCOL_PROFILES","""
            SELECT p.id,p.archived,max(v.version) current FROM lab_profiles p JOIN lab_versions v
            ON p.id=v.profile GROUP BY p.id ORDER BY p.id""",(r,w)->{
            String id=r.getString("id");
            int current=r.getInt("current");
            var row=version(id,current);
            row.put("archived",r.getBoolean("archived"));
            row.put("assessment",Database.one(db,"""
                SELECT coalesce((SELECT decision FROM lab_reports WHERE profile=? AND version=?
                  ORDER BY id DESC LIMIT 1),'UNKNOWN')""",s->decision(s.getString(1)),id,current));
            profiles.add(row);
            emit(w,row);
        });
        definitions();
        evidence(overview);
        trials(overview);
        entry(zip,"PROTOCOL_LIMITATIONS.md","""
            # Protocol evidence

            Profiles point to their latest revision. Join a definition by profile alias and version.
            Read the framing rule, then the pipeline, then messages and nested fields in zero-based position order.
            Offsets are relative to the containing structure in the decoded body. -1 means sequential or inferred.
            Names, delimiters, labels, condition literals, bounds, constants, private notes and raw bytes are withheld.
            Changes compare other_version to version. Test counters are per sample. Values remain private.
            FRAMING_VALIDATION aggregates whole decoding trials. A failure may occur after framing.
            Join reports, test results, samples, corpus roles and sequence rows using aliases within this ZIP only.
            Retired samples support past reports. Source references were not reopened. Integrity is as recorded.
            Intervals use sample timestamps when available. Unknown times sort last. Ties use insertion order.
            No response, field meaning, universal validity or real traffic follows from a synthetic example.
            Timing, sizes and structural details may identify a protocol. Please review before sharing.
            """);
        var modules=new ArrayList<Object>((List<?>)manifest.get("modules"));
        modules.add("protocol_lab");
        manifest.put("modules",modules);
        manifest.put("protocol_lab",overview);
    }
}
