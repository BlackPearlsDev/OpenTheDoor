package openthedoor.storage;

import com.google.gson.Gson;
import openthedoor.network.*;
import java.util.*;
import java.sql.*;

import static openthedoor.storage.Database.*;

/** Project-owned configuration and private event detail. No tool or application startup on load. */
public final class NetworkData {
    private static final Gson JSON=new Gson();
    private final ProjectStore store;
    private final Project project;
    public NetworkData(ProjectStore store,Project project){this.store=store;this.project=project;}

    static void migrate(Statement s)throws SQLException {
        s.execute("CREATE TABLE listener_settings(id TEXT PRIMARY KEY, config TEXT NOT NULL) STRICT");
        s.execute("""
                CREATE TABLE listener_sessions(session_id TEXT PRIMARY KEY REFERENCES sessions(id) ON DELETE CASCADE,
                listener TEXT NOT NULL, transport TEXT NOT NULL, port INTEGER NOT NULL, host TEXT NOT NULL) STRICT""");
        s.execute("CREATE INDEX listener_history ON listener_sessions(listener)");
        s.execute("""
                CREATE TABLE peer_details(session_id TEXT NOT NULL,id INTEGER NOT NULL,
                remote TEXT NOT NULL,local TEXT NOT NULL,tls TEXT NOT NULL,cipher TEXT NOT NULL,error TEXT NOT NULL,
                PRIMARY KEY(session_id,id),FOREIGN KEY(session_id,id) REFERENCES connections(session_id,id)
                ON DELETE CASCADE) WITHOUT ROWID,STRICT""");
        s.execute("""
                CREATE TABLE event_details(session_id TEXT NOT NULL,seq INTEGER NOT NULL,metadata TEXT NOT NULL,
                format TEXT NOT NULL, confidence TEXT NOT NULL, reason TEXT NOT NULL, alternatives TEXT NOT NULL,
                PRIMARY KEY(session_id,seq), FOREIGN KEY(session_id,seq) REFERENCES network_events(session_id,seq)
                ON DELETE CASCADE) WITHOUT ROWID,STRICT""");
        s.execute("""
                CREATE TABLE inquiry_events(inquiry INTEGER NOT NULL,session TEXT NOT NULL,seq INTEGER NOT NULL,
                PRIMARY KEY(inquiry,session,seq), FOREIGN KEY(inquiry,session) REFERENCES inquiry_sessions(inquiry,session)
                ON DELETE CASCADE, FOREIGN KEY(session,seq) REFERENCES network_events(session_id,seq) ON DELETE CASCADE)
                WITHOUT ROWID,STRICT""");
        s.execute("""
                CREATE TABLE listener_checks(listener TEXT NOT NULL, item TEXT NOT NULL, result TEXT NOT NULL,
                detail TEXT NOT NULL, at INTEGER NOT NULL,PRIMARY KEY(listener,item)) WITHOUT ROWID,STRICT""");
    }

    public List<ListenerConfig> load(){
        return store.query(project,db->rows(db,"SELECT id,config FROM listener_settings ORDER BY rowid LIMIT 65",r->{
            var json=r.getString(2);
            if(json.length()>6_000_000)throw new SQLException("Listener settings too large");
            var c=JSON.fromJson(json,ListenerConfig.class);
            if(!c.id().equals(r.getString(1)))throw new SQLException("Listener ID mismatch");
            return c;
        }));
    }
    public void save(ListenerConfig c){
        store.write(project,db->{
            if(number(db,"SELECT count(*) FROM listener_settings WHERE id<>?",c.id())>=64)
                throw new SQLException("Listener limit");
            execute(db,"DELETE FROM listener_checks WHERE listener=?",c.id());
            return execute(db,"INSERT INTO listener_settings VALUES(?,?) ON CONFLICT(id) DO UPDATE SET config=excluded.config",
                    c.id(),JSON.toJson(c));
        });
    }
    public void remove(String id){
        store.write(project,db->{
            execute(db,"DELETE FROM listener_checks WHERE listener=?",id);
            return execute(db,"DELETE FROM listener_settings WHERE id=?",id);
        });
    }
    public void begin(String session,ListenerConfig c){
        store.write(project,db->{
            execute(db,"INSERT INTO listener_sessions VALUES(?,?,?,?,?)",
                    session,c.id(),c.transport().name(),c.port(),c.host());
            if(c.isNovaDemo() && execute(db,"""
                    UPDATE sessions SET name=? || ' ' || substr(id,1,8)
                    WHERE id=? AND project_id=? AND status='ACTIVE' AND mode='tcp-listen'""",
                    c.name(),session,project.id())!=1)throw new SQLException("Missing demo session");
            return null;
        });
    }
    public void bound(String session,int port){
        store.write(project,db->execute(db,"UPDATE listener_sessions SET port=? WHERE session_id=?",port,session));
    }
    public List<Sessions.Summary> history(String id){
        return store.query(project,db->rows(db,"""
                SELECT s.* FROM sessions s JOIN listener_sessions l ON l.session_id=s.id
                WHERE l.listener=? AND s.project_id=? ORDER BY s.started_at DESC LIMIT 1000""",
                Sessions::summary,id,project.id()));
    }
    public void link(long inquiry,String session,long seq){
        store.write(project,db->{
            execute(db,"INSERT OR IGNORE INTO inquiry_sessions VALUES(?,?)",inquiry,session);
            if(execute(db,"INSERT OR IGNORE INTO inquiry_events VALUES(?,?,?)",inquiry,session,seq)>0)
                execute(db,"INSERT INTO research_history(at,kind,ref,subject,previous,current,detail) VALUES(?,?,?,?,?,?,?)",
                        System.currentTimeMillis(),"OBSERVATION",inquiry,session,"",Long.toString(seq),"");
            return null;
        });
    }
    public List<ObservationLink> links(long inquiry){
        return store.query(project,db->rows(db,"SELECT session,seq FROM inquiry_events WHERE inquiry=? ORDER BY session,seq",
                r->new ObservationLink(inquiry,r.getString(1),r.getLong(2)),inquiry));
    }
    public void checks(String id,List<Check> checks){
        store.write(project,db->{
            execute(db,"DELETE FROM listener_checks WHERE listener=?",id);
            for(var c:checks)execute(db,"INSERT INTO listener_checks VALUES(?,?,?,?,?)",id,c.key(),c.status(),
                    c.detail(),System.currentTimeMillis());
            return null;
        });
    }

    /** Seek by the last visible sequence. Payload pages have a separate query and hard cap. */
    public List<NetworkEvent> events(String session,long connection,long after){
        return store.query(project,db->rows(db,"""
                SELECT e.at,coalesce(l.listener,'legacy'),e.connection_id,
                       coalesce(l.transport,case when e.direction in ('HTTP_REQUEST','HTTP_RESPONSE') then 'HTTP'
                           when s.mode in ('tcp-listen','tcp-proxy') then 'TCP' end),e.direction,e.kind,
                       coalesce(d.metadata,'legacy'),e.size,e.seq,coalesce(d.format,'UNKNOWN'),
                       coalesce(d.confidence,'UNKNOWN'),coalesce(d.reason,'UNKNOWN'),coalesce(d.alternatives,'')
                FROM network_events e JOIN sessions s ON s.id=e.session_id
                LEFT JOIN listener_sessions l ON e.session_id=l.session_id
                LEFT JOIN event_details d ON d.session_id=e.session_id AND d.seq=e.seq
                WHERE e.session_id=? AND e.seq>? AND (?=0 OR e.connection_id=?) ORDER BY e.seq LIMIT 250""",
                r->new NetworkEvent(r.getLong(1),r.getString(2),session,r.getLong(3),r.getString(4)==null?null:Transport.valueOf(r.getString(4)),
                        Set.of("SERVER_TO_CLIENT","HTTP_RESPONSE").contains(r.getString(5)),r.getString(6),r.getString(7),r.getInt(8),
                        r.getLong(9),r.getString(10),r.getString(11),r.getString(12),r.getString(13),null),
                session,after,connection,connection));
    }
    public byte[] payload(String session,long seq,int offset,int size){
        if(offset<0 || size<1 || size>65536)throw new IllegalArgumentException("Invalid range");
        return store.query(project,db->{
            try(var stmt=prepare(db,"""
                    SELECT substr(payload,?,?) FROM network_events WHERE session_id=? AND seq=?""",
                    (long)offset+1,size,session,seq);var rs=stmt.executeQuery()){
                return rs.next()?rs.getBytes(1):null;
            }
        });
    }
}
