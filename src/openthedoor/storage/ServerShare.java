package openthedoor.storage;

import java.io.*;
import java.sql.*;
import java.util.*;
import java.util.zip.*;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.stream.JsonWriter;
import openthedoor.core.Workbench;
import openthedoor.scenario.ScenarioEngine;
import static java.nio.charset.StandardCharsets.UTF_8;
import static openthedoor.scenario.Scenario.*;
import static openthedoor.storage.ShareArchive.allowed;

/** V8 projects a safe graph. Never serialize a private record, a parameter map or a diagnostic verbatim. */
final class ServerShare {
    private static final Gson JSON=new GsonBuilder().serializeNulls().create();
    private static final String VERSIONS="SELECT * FROM server_versions ORDER BY server,version";
    private static final List<String> EXCLUDED=List.of("names","authors","IDs","paths","addresses","credentials",
            "certificates","keys","routes","headers","query strings","test inputs","raw messages","response bodies",
            "templates","comparison literals","values","local simulation data","notes","diagnostic text","digests");
    private static final List<String> LIMITS=List.of("Saved revisions only. No live session state.",
            "Static validation uses this build. Saved trials are historical.",
            "Results count individual test executions including repeated runs.",
            "Structural details may identify a protocol. Review before sharing.");
    private final Connection db;
    private final ZipOutputStream zip;
    private final CaptureExport.Aliases labels;
    private final Map<String,String> validation=new HashMap<>();

    ServerShare(Connection db,ZipOutputStream zip,CaptureExport.Aliases labels){
        this.db=db;
        this.zip=zip;
        this.labels=labels;
    }

    private String alias(String kind,Object key){return labels.of(kind,kind+"/"+key);}
    private String flow(String id,String key){return alias("scenario",id+"/"+key);}
    private String state(String id,String key){return alias("state",id+"/"+key);}
    private String node(String flow,String key){return alias("node",flow+"/"+key);}
    private Map<String,Object> version(String id,int version){
        var m=new LinkedHashMap<String,Object>();
        m.put("server",alias("server",id));
        m.put("version",version);
        return m;
    }
    private Map<String,Object> version(Server s){return version(s.id(),s.version());}
    private static void emit(JsonWriter out,Map<String,?> row){JSON.toJson(row,Map.class,out);}

    @FunctionalInterface private interface Row {
        void write(ResultSet r,JsonWriter writer)throws SQLException,IOException;
    }
    private JsonWriter start(String name)throws IOException{
        zip.putNextEntry(new ZipEntry(name+".json"));
        return new JsonWriter(new BufferedWriter(new OutputStreamWriter(zip,UTF_8)));
    }
    private void rows(String sql,JsonWriter out,Row render)throws SQLException,IOException{
        out.beginArray();
        try(var q=db.createStatement();var r=q.executeQuery(sql)){
            while(r.next())render.write(r,out);
        }
        out.endArray();
    }
    private void array(String name,String sql,Row render)throws SQLException,IOException{
        var out=start(name);
        rows(sql,out,render);
        out.flush();
        zip.closeEntry();
    }

    private void definitions()throws IOException,SQLException{
        array("SERVER_INVENTORY","""
            SELECT s.id,s.archived,max(v.version) current,(SELECT count(*) FROM simulation_items WHERE server=s.id) items
            FROM servers s JOIN server_versions v ON v.server=s.id GROUP BY s.id ORDER BY s.id""",(r,w)->{
            var row=version(r.getString("id"),r.getInt("current"));
            row.put("archived",r.getBoolean("archived"));
            row.put("simulation_items",r.getInt("items"));
            emit(w,row);
        });
        array("SERVER_DEFINITIONS",VERSIONS,(r,w)->{
            Server s=ServerStore.read(r);
            var row=version(s);
            var l=s.limits();
            row.put("format",FORMAT);
            row.put("limits",Map.of("steps",l.steps(),"replies",l.replies(),"bytes",l.bytes(),"delay_ms",l.delay(),"sessions",l.sessions()));
            row.put("listeners",s.listeners().stream().map(e->{
                var listener=new LinkedHashMap<String,Object>();
                listener.put("listener",alias("binding",s.id()+"/"+e.id()));
                listener.put("transport",allowed(e.transport(),"TCP","UDP","HTTP","HTTPS","WS","WSS"));
                listener.put("ephemeral",e.port()==0);
                listener.put("timeout_seconds",e.timeout());
                listener.put("framing",allowed(e.framing().kind(),"SINGLE","FIXED","DELIMITER","NUL","CRLF","LENGTH","VARINT","JSON"));
                if(!e.profile().isEmpty()){
                    listener.put("profile",alias("profile",e.profile()));
                    listener.put("revision",e.revision());
                }
                return listener;
            }).toList());
            row.put("fixtures",s.tests().stream().map(t->Map.of("test",alias("test",s.id()+"/"+t.name()),
                    "events",t.events().size(),"checks",t.checks().size(),"timeout_ms",t.maxMillis())).toList());
            emit(w,row);
        });
        array("SCENARIO_DEFINITIONS",VERSIONS,(r,w)->{
            Server s=ServerStore.read(r);
            for(Flow f:s.flows()){
                var row=version(s);
                row.put("scenario",flow(s.id(),f.id()));
                row.put("listener",alias("binding",s.id()+"/"+f.listener()));
                row.put("priority",f.priority());
                row.put("nodes",f.nodes().size());
                row.put("edges",f.edges().size());
                emit(w,row);
            }
        });
        array("STATE_MACHINES",VERSIONS,(r,w)->{
            Server s=ServerStore.read(r);
            var row=version(s);
            row.put("states",s.states().stream().map(k->state(s.id(),k)).toList());
            row.put("initial",state(s.id(),s.initial()));
            row.put("terminal",s.terminal().stream().map(k->state(s.id(),k)).toList());
            emit(w,row);
        });
        array("VARIABLE_DEFINITIONS",VERSIONS,(r,w)->{
            Server s=ServerStore.read(r);
            for(Variable v:s.variables()){
                var row=version(s);
                row.put("variable",alias("variable",s.id()+"/"+v.name()));
                row.put("scope",allowed(v.scope(),"MESSAGE","SESSION","GLOBAL","PERSISTENT"));
                row.put("type",allowed(v.type(),"BOOLEAN","INTEGER","DECIMAL","STRING","BYTES","LIST","STRUCT"));
                row.put("initialized",!v.initial().isEmpty());
                emit(w,row);
            }
        });
        array("SCENARIO_GRAPHS",VERSIONS,(r,w)->{
            Server s=ServerStore.read(r);
            var bindings=new HashMap<String,String>();
            for(Endpoint e:s.listeners())if(e.profile().length()==36)bindings.put(e.id(),e.profile());
            for(Flow f:s.flows()){
                String key=flow(s.id(),f.id());
                String profile=bindings.get(f.listener());
                var row=version(s);
                row.put("scenario",key);
                row.put("nodes",f.nodes().stream().map(b->block(s.id(),key,b,profile)).toList());
                row.put("edges",f.edges().stream().map(e->Map.of("from",node(key,e.from()),"to",node(key,e.to()),
                        "port",allowed(e.port(),"NEXT","YES","NO"))).toList());
                emit(w,row);
            }
        });
    }

    private Map<String,Object> block(String id,String flow,Block b,String profile){
        var row=new LinkedHashMap<String,Object>();
        String kind=ScenarioEngine.kinds().contains(b.kind())?b.kind():"UNKNOWN";
        row.put("node",node(flow,b.id()));
        row.put("kind",kind);
        row.put("x",b.x());
        row.put("y",b.y());
        Map<String,String> p=b.params();
        if(!kind.equals("UNKNOWN"))row.put("parameters",ScenarioEngine.parameters(kind).stream().filter(p::containsKey).toList());
        if(kind.equals("SEND")){
            row.put("format",allowed(p.get("format"),"PROFILE","ECHO","TEXT","HEX","JSON","XML"));
            row.put("fields",p.keySet().stream().filter(k->k.startsWith("field.")).count());
        }
        if(kind.equals("IF"))row.put("operator",allowed(p.get("op"),"EQ","NE","GT","GE","LT","LE","PRESENT","ABSENT","CONTAINS","STARTS","ENDS"));
        if(p.containsKey("state"))row.put("requires_state",state(id,p.get("state")));
        if(kind.equals("STATE")&&p.containsKey("name"))row.put("to_state",state(id,p.get("name")));
        if(Set.of("SET","ADD","RESET").contains(kind)&&p.containsKey("name"))row.put("variable",alias("variable",id+"/"+p.get("name")));
        if(profile!=null&&p.containsKey("message"))row.put("message",alias("message",profile+"/"+p.get("message")));
        return row;
    }

    private void trials()throws SQLException,IOException{
        array("SCENARIO_VALIDATION",VERSIONS,(r,w)->{
            Server s=ServerStore.read(r);
            var row=version(s);
            var problems=ScenarioEngine.validate(s);
            String result=problems.stream().anyMatch(p->"ERROR".equals(p.severity()))?"FAIL":"PASS";
            validation.put(s.id()+"/"+s.version(),result);
            row.put("status",result);
            row.put("issues",problems.stream().limit(512).map(p->{
                var issue=new LinkedHashMap<String,Object>();
                issue.put("severity",allowed(p.severity(),"ERROR","WARNING","INFORMATION"));
                issue.put("code",allowed(p.code(),"LIMIT","SERVER","STATE","VARIABLE","TYPE","PROFILE","ID","LISTENER",
                    "PORT","FRAMING","VERSION","TRIGGER","SHADOWED","AMBIGUOUS","UNUSED","KIND","PARAM","EDGE",
                    "EXIT","UNREACHABLE","CYCLE","CONDITION","REFERENCE","TRANSPORT","REQUIRED","FORMAT","RESPONSE","TEST","VALID"));
                if(!p.flow().isEmpty()){
                    String key=flow(s.id(),p.flow());
                    issue.put("scenario",key);
                    if(!p.node().isEmpty())issue.put("node",node(key,p.node()));
                }
                return issue;
            }).toList());
            row.put("issues_total",problems.size());
            emit(w,row);
        });
        array("SCENARIO_TEST_RESULTS","""
            SELECT h.server,h.version,r.run,r.position,r.name,r.status,r.micros FROM server_results r
            JOIN server_runs h ON h.id=r.run ORDER BY r.run,r.position""",(r,w)->{
            String id=r.getString("server");
            var row=version(id,r.getInt("version"));
            row.put("run",alias("server_run",r.getLong("run")));
            row.put("test",alias("test",id+"/"+r.getString("name")));
            row.put("position",r.getInt("position"));
            row.put("status",allowed(r.getString("status"),"PASS","FAIL","NOT TESTED"));
            row.put("micros",r.getLong("micros"));
            emit(w,row);
        });
        array("SERVER_RUNTIME_SUMMARY","SELECT * FROM server_runs ORDER BY id",(r,w)->{
            var row=version(r.getString("server"),r.getInt("version"));
            row.put("run",alias("server_run",r.getLong("id")));
            row.put("kind",allowed(r.getString("kind"),"VALIDATION","TEST","SIMULATION","LIVE"));
            row.put("status",allowed(r.getString("status"),"PASS","FAIL","NOT TESTED","OK","ERROR","PARTIAL","ACTIVE","STOPPED"));
            row.put("results",r.getInt("results"));
            for(String field:ServerStore.COUNTERS){
                long n=r.getLong(field);
                row.put(field,r.wasNull()?null:n);
            }
            emit(w,row);
        });
    }

    private Map<String,Block> nodes(Server s){
        var nodes=new TreeMap<String,Block>();
        for(Flow f:s.flows()){
            String key=flow(s.id(),f.id());
            for(Block b:f.nodes())nodes.put(node(key,b.id()),b);
        }
        return nodes;
    }
    private void diff()throws IOException,SQLException{
        array("SCENARIO_VERSION_DIFF",VERSIONS,(r,w)->{
            int version=r.getInt("version");
            if(version==1)return;
            Server s=ServerStore.read(r);
            Server old=Database.one(db,"SELECT * FROM server_versions WHERE server=? AND version=?",ServerStore::read,s.id(),version-1);
            var row=version(s);
            row.put("previous",version-1);
            row.put("listeners_changed",!s.listeners().equals(old.listeners()));
            row.put("profiles_changed",!s.profiles().equals(old.profiles()));
            row.put("limits_changed",!s.limits().equals(old.limits()));
            row.put("tests_changed",!s.tests().equals(old.tests()));
            row.put("variables_changed",!s.variables().equals(old.variables()));
            row.put("states_changed",!s.states().equals(old.states())||!s.initial().equals(old.initial())||!s.terminal().equals(old.terminal()));
            row.put("edges_changed",!edges(s).equals(edges(old)));
            var prior=nodes(old);
            var next=nodes(s);
            var changes=new TreeMap<String,List<String>>();
            for(String key:prior.keySet())if(!next.containsKey(key))changes.put(key,List.of("REMOVED"));
            for(var entry:next.entrySet()){
                Block before=prior.get(entry.getKey()),after=entry.getValue();
                var updates=new ArrayList<String>();
                if(before==null)updates.add("ADDED");
                else{
                    if(before.x()!=after.x()||before.y()!=after.y())updates.add("MOVED");
                    if(!before.kind().equals(after.kind()))updates.add("KIND");
                    if(!before.params().equals(after.params())){
                        updates.add("PARAMETERS");
                        if("IF".equals(after.kind()))updates.add("CONDITION");
                        if("SEND".equals(after.kind()))updates.add("RESPONSE");
                        if("STATE".equals(after.kind()))updates.add("TRANSITION");
                    }
                }
                if(!updates.isEmpty())changes.put(entry.getKey(),updates);
            }
            row.put("node_changes",changes);
            emit(w,row);
        });
    }
    private static Map<String,List<Edge>> edges(Server s){
        var out=new HashMap<String,List<Edge>>();
        for(Flow f:s.flows())out.put(f.id(),f.edges());
        return out;
    }

    void write(Map<String,Object> manifest)throws SQLException,IOException{
        if(!ServerSchema.definitionsFit(db))throw new SQLException("SERVER_STORAGE_LIMIT");
        definitions();
        trials();
        diff();
        var summary=new LinkedHashMap<String,Object>();
        summary.put("producer",Workbench.VERSION);
        summary.put("schema","openthedoor.codex/8");
        summary.put("format",FORMAT);
        summary.put("servers",Database.number(db,"SELECT count(*) FROM servers"));
        summary.put("versions",validation.size());
        summary.put("runs",Database.number(db,"SELECT count(*) FROM server_runs"));
        summary.put("passed",Database.number(db,"SELECT count(*) FROM server_results WHERE status='PASS'"));
        summary.put("failed",Database.number(db,"SELECT count(*) FROM server_results WHERE status='FAIL'"));
        summary.put("not_tested",Database.number(db,"SELECT count(*) FROM server_results WHERE status='NOT TESTED'"));
        summary.put("limitations",LIMITS);
        summary.put("excluded",EXCLUDED);
        var out=start("SERVER_EXPORT_MANIFEST");
        out.beginObject();
        for(var e:summary.entrySet())JSON.toJson(e.getValue(),Object.class,out.name(e.getKey()));
        out.name("revisions");
        rows(VERSIONS,out,(r,w)->{
            Server s=ServerStore.read(r);
            var row=version(s);
            row.put("validation",validation.get(s.id()+"/"+s.version()));
            row.put("scenarios",s.flows().stream().map(f->flow(s.id(),f.id())).toList());
            row.put("profiles",s.profiles().stream().map(p->Map.of("profile",alias("profile",p.id()),"version",p.version())).toList());
            emit(w,row);
        });
        out.endObject();
        out.flush();
        zip.closeEntry();
        var modules=new ArrayList<Object>((List<?>)manifest.get("modules"));
        modules.add("server_builder");
        manifest.put("modules",modules);
        manifest.put("server_builder",summary);
        ShareArchive.entry(zip,"SERVER_LIMITATIONS.md","""
            # Local scenarios

            Join by server alias and revision number. The inventory includes archived servers with their current revision.
            Match listener bindings to scenarios, then follow graph edges by node alias and NEXT, YES or NO port.
            A state filter guards a trigger. STATE nodes change the session state. Empty fields can belong to drafts.
            Message and profile aliases can be joined to Lab rows if the corresponding version is still present.
            A matching alias alone cannot establish equal embedded content. Compare privately before relying on it.
            Static validation runs at export. Only the first 512 diagnostics are included per revision.
            Invalid drafts can have duplicate identifiers. Their aliases and diffs may be ambiguous.
            Changes compare consecutive revisions. Layout is retained. Private labels and literal values are withheld.
            Join trial results by run. Null counters were unavailable. Results omit all test inputs and expected values.
            Runs are historical snapshots. They cannot establish current activity or behavior on real clients.
            Sharing still reveals shapes, timings and test patterns. Review before sending.
            """);
    }
}
