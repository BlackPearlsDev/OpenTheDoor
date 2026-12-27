package openthedoor.storage;

import java.security.*;
import java.sql.*;
import java.util.*;
import openthedoor.scenario.ServerJson;
import static java.nio.charset.StandardCharsets.UTF_8;
import static openthedoor.scenario.Scenario.*;
import static openthedoor.storage.Database.*;

/** Private scenario revisions, execution reports and opt-in simulation data for one project. */
public final class ServerStore {
    private static final int MIB=1<<20;
    private static final Set<String> TYPES=Set.of("BOOLEAN","INTEGER","DECIMAL","STRING","BYTES","LIST","STRUCT","JSON");
    static final List<String> COUNTERS=List.of("received","sent","unknown","errors","rejected","incomplete","nanos");
    private final ProjectStore store;
    private final Project project;

    public ServerStore(ProjectStore store,Project project){
        this.store=store;
        this.project=project;
    }

    private static void require(boolean valid,String code){
        if(!valid)throw new IllegalArgumentException(code);
    }
    private static void active(Connection db,String id)throws SQLException{
        require(number(db,"SELECT count(*) FROM servers WHERE id=? AND archived=0",id)==1,"SERVER_INACTIVE");
    }
    private static byte[] digest(String json){
        try{return MessageDigest.getInstance("SHA-256").digest(json.getBytes(UTF_8));}
        catch(NoSuchAlgorithmException e){throw new AssertionError(e);}
    }
    static Server read(ResultSet row)throws SQLException{
        String json=row.getString("definition");
        require(Arrays.equals(digest(json),row.getBytes("digest")),"SERVER_DIGEST");
        Server server=ServerJson.parse(json);
        require(server.id().equals(row.getString("server"))&&server.version()==row.getInt("version"),"SERVER_REVISION");
        return server;
    }

    public List<Server> servers(boolean archived){
        return store.query(project,db->rows(db,"""
            SELECT v.* FROM servers s JOIN server_versions v ON s.id=v.server
            WHERE s.archived=? AND v.version=(SELECT max(version) FROM server_versions WHERE server=s.id)
            ORDER BY v.created DESC,v.server""",ServerStore::read,archived?1:0));
    }
    public List<Server> versions(String id){
        return store.query(project,db->rows(db,"SELECT * FROM server_versions WHERE server=? ORDER BY version DESC",ServerStore::read,id));
    }
    public Server get(String id,int version){
        return store.query(project,db->get(db,id,version));
    }
    /** A single snapshot includes the active flag and the exact immutable revision. */
    public boolean saved(Server definition){
        return store.query(project,db->rows(db,"""
            SELECT v.* FROM server_versions v JOIN servers s ON s.id=v.server
            WHERE v.server=? AND v.version=? AND s.archived=0""",ServerStore::read,
            definition.id(),definition.version()).contains(definition));
    }
    private static Server get(Connection db,String id,int version)throws SQLException{
        return one(db,"SELECT * FROM server_versions WHERE server=? AND version=?",ServerStore::read,id,version);
    }
    public long created(String id,int version){
        return store.query(project,db->one(db,"SELECT created FROM server_versions WHERE server=? AND version=?",r->r.getLong(1),id,version));
    }
    private static int latest(Connection db,String id)throws SQLException{
        return (int)number(db,"SELECT coalesce(max(version),0) FROM server_versions WHERE server=?",id);
    }

    /** Existing drafts must be based on the latest revision. Imports use create to reject collisions. */
    public Server save(Server server){return store.write(project,db->save(db,server,false));}
    public Server create(Server server){return store.write(project,db->save(db,server,true));}
    public Server restore(String id,int version){
        return store.write(project,db->save(db,get(db,id,version).version(latest(db,id)),false));
    }
    private static Server save(Connection db,Server server,boolean create)throws SQLException{
        String id=server.id();
        int prior=latest(db,id);
        require(prior<128,"SERVER_VERSION_LIMIT");
        if(prior==0){
            require(server.version()==1,"SERVER_REVISION");
        }else{
            active(db,id);
            require(!create&&prior==server.version(),"SERVER_STALE");
        }
        Server next=server.version(prior+1);
        String json=ServerJson.write(next);
        require(next.equals(ServerJson.parse(json)),"SERVER_FORMAT");
        if(prior==0)execute(db,"INSERT INTO servers VALUES(?,0)",id);
        execute(db,"INSERT INTO server_versions VALUES(?,?,?,?,?)",id,next.version(),System.currentTimeMillis(),json,digest(json));
        require(ServerSchema.definitionsFit(db),"SERVER_STORAGE_LIMIT");
        return next;
    }

    public void archive(String id,boolean archived){
        store.write(project,db->{
            require(execute(db,"UPDATE servers SET archived=? WHERE id=?",archived?1:0,id)==1,"SERVER_MISSING");
            return null;
        });
    }
    public void delete(String id){
        store.write(project,db->{
            require(execute(db,"DELETE FROM servers WHERE id=?",id)==1,"SERVER_MISSING");
            return null;
        });
    }

    private static int bytes(String value,int limit){
        require(value!=null&&value.length()<=limit&&UTF_8.newEncoder().canEncode(value),"SERVER_TEXT");
        int size=value.getBytes(UTF_8).length;
        require(size<=limit,"SERVER_TEXT_LIMIT");
        return size;
    }
    public Run record(Run run){return record(run,Map.of());}
    public Run record(Run run,Map<String,Long> measurements){return record(run,measurements,null);}
    /** A null snapshot leaves the private state untouched. An empty snapshot clears it. */
    public Run record(Run run,Map<String,Long> measurements,Map<String,String> values){
        var snapshot=values==null?null:snapshot(values);
        var stats=Map.copyOf(measurements);
        require(COUNTERS.containsAll(stats.keySet())&&stats.values().stream().allMatch(n->n>=0),"SERVER_COUNTER");
        require(run.id()==0&&run.at()>=0&&run.results().size()<=1024,"SERVER_RUN");
        int size=bytes(run.note(),MIB/4);
        for(Result r:run.results()){
            size+=bytes(r.name(),4096)+bytes(r.expected(),MIB/4)+bytes(r.actual(),MIB/4)+bytes(r.error(),MIB/4);
            require(r.micros()>=0&&size<=4*MIB,"SERVER_REPORT_LIMIT");
        }
        final int volume=size;
        return store.write(project,db->{
            String id=run.server();
            active(db,id);
            if(snapshot!=null)replaceRuntime(db,id,snapshot);
            require(number(db,"SELECT count(*)<1024 AND coalesce(sum(volume),0)+?<=16777216 FROM server_runs WHERE server=?",
                    volume,id)==1,"SERVER_HISTORY_LIMIT");
            execute(db,"""
                INSERT INTO server_runs(server,version,at,kind,status,note,results,volume,received,sent,unknown,errors,rejected,incomplete,nanos)
                VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
                id,run.version(),run.at(),run.kind(),run.status(),run.note(),run.results().size(),volume,stats.get("received"),
                stats.get("sent"),stats.get("unknown"),stats.get("errors"),stats.get("rejected"),stats.get("incomplete"),stats.get("nanos"));
            long key=number(db,"SELECT last_insert_rowid()");
            int position=0;
            for(Result r:run.results())execute(db,"INSERT INTO server_results VALUES(?,?,?,?,?,?,?,?)",key,position++,
                    r.name(),r.status(),r.micros(),r.expected(),r.actual(),r.error());
            return run.id(key);
        });
    }

    public List<Run> history(String id){return history(id,0);}
    public List<Run> history(String id,int offset){
        require(offset>=0,"SERVER_OFFSET");
        return store.query(project,db->rows(db,"SELECT * FROM server_runs WHERE server=? ORDER BY id DESC LIMIT 100 OFFSET ?",r->{
            long key=r.getLong("id");
            var list=rows(db,"SELECT * FROM server_results WHERE run=? ORDER BY position",
                    x->new Result(x.getString("name"),x.getString("status"),x.getLong("micros"),
                            x.getString("expected"),x.getString("actual"),x.getString("error")),key);
            require(list.size()==r.getInt("results"),"SERVER_REPORT");
            return new Run(key,id,r.getInt("version"),r.getLong("at"),r.getString("kind"),r.getString("status"),r.getString("note"),list);
        },id,offset));
    }

    public List<Item> items(String server){
        return store.query(project,db->rows(db,"""
            SELECT collection,key,type,value FROM simulation_items WHERE server=? ORDER BY collection,key""",
            r->new Item(r.getString(1),r.getString(2),r.getString(3),r.getString(4)),server));
    }
    private static void upsert(Connection db,String server,Item item)throws SQLException{
        for(String name:List.of(item.collection(),item.key())){
            require(!name.isBlank()&&name.indexOf('\0')<0,"SERVER_ITEM");
            bytes(name,256);
        }
        bytes(item.value(),MIB/4);
        require(TYPES.contains(item.type()),"SERVER_ITEM_TYPE");
        execute(db,"""
            INSERT INTO simulation_items VALUES(?,?,?,?,?)
            ON CONFLICT(server,collection,key) DO UPDATE SET type=excluded.type,value=excluded.value""",
            server,item.collection(),item.key(),item.type(),item.value());
    }
    private static void checkItems(Connection db,String server)throws SQLException{
        require(number(db,"""
            SELECT count(*)<=1024 AND coalesce(sum(octet_length(value)),0)<=8388608 FROM simulation_items WHERE server=?""",
            server)==1,"SERVER_ITEMS_LIMIT");
    }
    public void put(String server,Item item){
        require(!item.collection().equals("_runtime"),"SERVER_RESERVED");
        store.write(project,db->{
            active(db,server);
            upsert(db,server,item);
            checkItems(db,server);
            return null;
        });
    }
    public void remove(String server,String collection,String key){
        require(!collection.equals("_runtime"),"SERVER_RESERVED");
        store.write(project,db->{
            active(db,server);
            return execute(db,"DELETE FROM simulation_items WHERE server=? AND collection=? AND key=?",server,collection,key);
        });
    }
    public void reset(String server){
        store.write(project,db->{
            active(db,server);
            return execute(db,"DELETE FROM simulation_items WHERE server=?",server);
        });
    }

    /** One atomic replacement prevents a retired variable from reappearing on the next launch. */
    public void persist(String server,Map<String,String> values){
        var snapshot=snapshot(values);
        store.write(project,db->{
            active(db,server);
            replaceRuntime(db,server,snapshot);
            return null;
        });
    }

    private static Map<String,String> snapshot(Map<String,String> values){
        require(values.size()<=1024,"SERVER_ITEMS_LIMIT");
        var snapshot=Map.copyOf(values);
        long volume=0;
        for(String value:snapshot.values())require((volume+=bytes(value,MIB/4))<=8*MIB,"SERVER_ITEMS_LIMIT");
        return snapshot;
    }

    private static void replaceRuntime(Connection db,String server,Map<String,String> snapshot)throws SQLException{
        execute(db,"DELETE FROM simulation_items WHERE server=? AND collection='_runtime'",server);
        for(var e:snapshot.entrySet())upsert(db,server,new Item("_runtime",e.getKey(),"STRING",e.getValue()));
        checkItems(db,server);
    }
}
