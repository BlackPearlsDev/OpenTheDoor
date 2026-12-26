package openthedoor.storage;

import com.google.gson.Gson;
import com.google.gson.stream.JsonWriter;
import openthedoor.detect.ProtocolGuess;
import openthedoor.network.ListenerConfig;
import java.io.*;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;
import java.util.zip.*;
import static openthedoor.storage.ShareArchive.*;

/** Export only generated aliases, numeric aggregates and known protocol constants. */
final class NetworkShare {
    private static final Gson JSON=new Gson();
    private static final String[] FORMATS=Arrays.stream(ProtocolGuess.values()).map(Enum::name).toArray(String[]::new);
    private static final String[] CIPHERS=javax.net.ssl.SSLSocketFactory.getDefault() instanceof javax.net.ssl.SSLSocketFactory f
            ?f.getSupportedCipherSuites():new String[0];
    private final Map<String,String> ids=new HashMap<>();
    private final Map<String,String> sessions;
    private NetworkShare(Map<String,String> sessions){this.sessions=sessions;}
    private String alias(String key){return ids.computeIfAbsent(key,k->"listener-"+(ids.size()+1));}
    private String session(String key){return sessions.getOrDefault(key,"unavailable");}

    static void write(ZipOutputStream zip,ProjectStore store,Project p,Map<String,String> sessions,
                      Map<Long,String> hypotheses)throws SQLException,IOException {
        var summary=new NetworkShare(sessions);
        try(var db=store.connect(p)){
            db.setAutoCommit(false);
            summary.export(db,zip,hypotheses);
            db.rollback();
        }
    }

    private interface Row { Object read(ResultSet row)throws SQLException,IOException; }
    private static void table(Connection db,ZipOutputStream zip,String name,String sql,Row reader)
            throws SQLException,IOException {
        zip.putNextEntry(new ZipEntry(name+".json"));
        var out=new JsonWriter(new BufferedWriter(new OutputStreamWriter(zip,StandardCharsets.UTF_8)));
        out.beginArray();
        try(var stmt=db.createStatement();var rows=stmt.executeQuery(sql)){
            while(rows.next())JSON.toJson(reader.read(rows),Map.class,out);
        }
        out.endArray();out.flush();zip.closeEntry();
    }
    private void export(Connection db,ZipOutputStream zip,Map<Long,String> hypotheses)throws SQLException,IOException {
        table(db,zip,"NETWORK_CONFIGURATION","SELECT id,config FROM listener_settings ORDER BY rowid",r->{
            var c=JSON.fromJson(r.getString(2),ListenerConfig.class);
            var addr=InetAddress.getByName(c.host());
            return Map.of("listener",alias(r.getString(1)),"transport",c.transport().name(),
                    "interface",addr.isLoopbackAddress()?"LOOPBACK":addr.isAnyLocalAddress()?"ALL":"SPECIFIC",
                    "automatic_port",c.port()==0,"timeout_s",c.timeoutSeconds(),"peer_limit",c.maxConnections(),
                    "message_limit",c.maxBytes(),"mock_count",c.mocks().size(),"tls",c.transport().secure()?c.tlsVersion():"OFF",
                    "echo",c.echo());
        });
        table(db,zip,"LISTENER_INVENTORY","""
                SELECT l.listener,l.transport,s.id,s.status,s.raw FROM listener_sessions l JOIN sessions s
                ON l.session_id=s.id ORDER BY s.started_at,s.id""",r->
                Map.of("listener",alias(r.getString(1)),"transport",allowed(r.getString(2),"TCP","UDP","HTTP","HTTPS","WS","WSS"),
                        "session",session(r.getString(3)),"state",allowed(r.getString(4),"COMPLETE","ERROR","INTERRUPTED","INCOMPLETE","ACTIVE"),
                        "raw_enabled",r.getBoolean(5)));
        table(db,zip,"CONNECTION_SUMMARY","""
                SELECT c.session_id,c.id,c.closed_at-c.opened_at,p.tls,p.cipher,length(p.error)
                FROM connections c JOIN peer_details p USING(session_id,id) ORDER BY c.session_id,c.id""",r->
                Map.of("session",session(r.getString(1)),"peer","peer-"+r.getLong(2),
                        "duration_ms",r.getObject(3)==null?-1:r.getLong(3),
                        "tls",allowed(r.getString(4),"TLSv1.2","TLSv1.3"),"cipher",allowed(r.getString(5),CIPHERS),
                        "error",r.getInt(6)>0));
        table(db,zip,"NETWORK_EVENTS_SUMMARY","""
                SELECT e.session_id,e.connection_id,e.direction,e.kind,count(*),sum(e.size)
                FROM network_events e JOIN listener_sessions l USING(session_id)
                GROUP BY 1,2,3,4""",r->
                Map.of("session",session(r.getString(1)),"peer","peer-"+r.getLong(2),
                        "direction",allowed(r.getString(3),"CLIENT_TO_SERVER","SERVER_TO_CLIENT"),
                        "event",allowed(r.getString(4),"UDP_DATAGRAM","TCP_FRAGMENT","HTTP_REQUEST","HTTP_RESPONSE",
                                "WS_FRAME","WS_TEXT","WS_BINARY","WS_PING","WS_PONG","WS_CLOSE","WS_CONTINUATION"),
                        "count",r.getLong(5),"bytes",r.getLong(6)));
        table(db,zip,"PROTOCOL_OBSERVATIONS","""
                SELECT d.session_id,d.format,d.confidence,d.reason,i.inquiry,count(*)
                FROM event_details d LEFT JOIN inquiry_events i ON i.session=d.session_id AND i.seq=d.seq
                GROUP BY 1,2,3,4,5""",r->
                Map.of("session",session(r.getString(1)),"format_hint",allowed(r.getString(2),FORMATS),
                        "confidence",allowed(r.getString(3),"HIGH","MEDIUM","LOW"),
                        "reason",allowed(r.getString(4),"PREFIX","LIMIT","INSUFFICIENT","UTF8","HEADER","STRUCTURE","ENVELOPE","CHECKSUM"),
                        "hypothesis",hypotheses.getOrDefault(r.getLong(5),"unlinked"),"observations",r.getLong(6)));
        var network=new StringBuilder("# Latest local checks per listener\n\nNo entry means no saved check. Results can be stale.\n\n");
        var tls=new StringBuilder("# TLS checks\n\nSee CONNECTION_SUMMARY.json for negotiated versions and suites after close. UNKNOWN means unavailable or inapplicable.\n\n");
        try(var stmt=db.createStatement();var rows=stmt.executeQuery("SELECT listener,item,result,detail FROM listener_checks ORDER BY 1,2")){
            while(rows.next()){
                String key=allowed(rows.getString(2),"CERTIFICATE","TLS","CONFIG","INTERFACE","LISTENER","STORAGE","CONNECTION","HTTP","WEBSOCKET","ADB","EMULATOR");
                var target=key.equals("TLS")||key.equals("CERTIFICATE")?tls:network;
                target.append("- ").append(alias(rows.getString(1))).append(" / ").append(key).append(" / ")
                        .append(allowed(rows.getString(3),"PASS","WARNING","FAIL","NOT_TESTED")).append(" / ")
                        .append(allowed(rows.getString(4),"CERT_OK","NOT_YET_VALID","EXPIRED","TLS_OK","TLS_HANDSHAKE","CERTIFICATE",
                                "STOPPED","BIND","PORT_IN_USE","RUNNING","AVAILABLE","LOOPBACK","EXPOSED","OVERLOAD","LOSSES","READY",
                                "AUTO_PORT","VALID","INTERFACE","REPLIED","SENT","CONNECTION","RESPONSE","UPGRADE","WS_HANDSHAKE",
                                "ADB_FOUND","DEVICE","NO_ADB","EMULATOR","STORAGE","HTTP 200","HTTP 404")).append('\n');
            }
        }
        entry(zip,"NETWORK_DIAGNOSTICS.md",network.toString());
        entry(zip,"TLS_DIAGNOSTICS.md",tls.toString());
        var integrity=new LinkedHashMap<String,Object>();
        integrity.put("sqlite",Database.integrity(db)?"PASS":"FAIL");
        integrity.put("scope","V2 sessions. Checks structure, counters, row count and stored lengths only. Interrupted and active sessions are provisional.");
        try(var stmt=db.createStatement();var r=stmt.executeQuery("""
                SELECT count(*),coalesce(sum(s.recorded),0),coalesce(sum(s.incomplete),0),coalesce(sum(s.rejected),0),
                coalesce(sum(s.status IN ('INTERRUPTED','ERROR','ACTIVE')),0),
                coalesce(sum(s.received<>s.recorded+s.incomplete+s.rejected),0)
                FROM listener_sessions l JOIN sessions s ON l.session_id=s.id""")){
            r.next();
            String[] keys={"sessions","recorded","incomplete","rejected","unresolved","accounting_mismatches"};
            for(int i=0;i<keys.length;i++)integrity.put(keys[i],r.getLong(i+1));
        }
        integrity.put("event_rows",Database.number(db,"SELECT count(*) FROM network_events JOIN listener_sessions USING(session_id)"));
        integrity.put("detail_rows",Database.number(db,"SELECT count(*) FROM event_details"));
        integrity.put("payload_mismatches",Database.number(db,"""
                SELECT count(*) FROM network_events e JOIN listener_sessions l USING(session_id)
                JOIN sessions s ON s.id=e.session_id WHERE (s.raw AND (payload IS NULL OR length(payload)<>size))
                OR (NOT s.raw AND payload IS NOT NULL)"""));
        entry(zip,"CAPTURE_INTEGRITY.json",JSON.toJson(integrity));
    }
}
