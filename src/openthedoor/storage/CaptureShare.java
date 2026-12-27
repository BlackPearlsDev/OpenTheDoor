package openthedoor.storage;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;
import java.util.zip.*;
import com.google.gson.stream.JsonWriter;
import static openthedoor.storage.ShareArchive.allowed;

/** V5 and V6 share a SQLite snapshot across capture and inspection rows. Unknown text is never passed through. */
final class CaptureShare {
    private final CaptureExport.Aliases labels=new CaptureExport.Aliases();
    private final Map<String,String> sessions;
    private final Map<String,String> endpoints;
    private final Map<Long,String> hypotheses;
    private final ZipOutputStream zip;
    private final Connection db;

    CaptureShare(Connection db,ZipOutputStream zip,Map<String,String> endpoints,Map<Long,String> hypotheses,
                 Map<String,String> sessions){
        this.sessions=sessions;
        this.db=db;this.zip=zip;this.endpoints=endpoints;this.hypotheses=hypotheses;
    }

    private String safe(String key,ResultSet r,int i)throws SQLException{
        String v=r.getString(i);
        return switch(key){
            case "origin" -> allowed(v,"DEMO","FILE","LIVE","ANDROID");
            case "format" -> allowed(v,"PCAP","PCAPNG","NPCAP","SYNTHETIC");
            case "state" -> allowed(v,"ACTIVE","INTERRUPTED","CANCELLED","COMPLETE","PARTIAL","ERROR","LIMIT");
            case "transport" -> allowed(v,"TCP","UDP");
            case "app" -> CaptureExport.safeApp(v);
            case "kind" -> allowed(v,"CLIENT_HELLO","SERVER_HELLO","RECORD","HELLO_RETRY");
            case "type" -> allowed(v,"A","AAAA","CNAME","MX","HTTPS","TXT","NS","PTR","SRV","SOA");
            case "reason" -> allowed(v,"VISIBLE_HOST","ADDRESS","DNS_TTL","DNS_QUERY");
            case "verdict" -> allowed(v,"UNKNOWN","POSSIBLE","LIKELY","CONFIRMED","REFUTED");
            case "confidence" -> allowed(v,"POSSIBLE","PROBABLE","LOW","MEDIUM","HIGH");
            case "endpoint" -> endpoints.getOrDefault(v,"UNKNOWN");
            case "hypothesis" -> hypotheses.getOrDefault(r.getLong(i),"UNKNOWN");
            case "scope" -> v==null||v.isEmpty()?"NONE":"TARGETED "+labels.of("filter",v);
            case "src","dst" -> labels.of("ip",v);
            case "sni","domain" -> labels.of("domain",v);
            case "answer" -> labels.of("CNAME".equals(r.getString("type"))?"domain":"ip",v);
            case "capture","process" -> labels.of(key,v);
            case "attribution" -> allowed(v,"TCP","UDP","TCP_TABLE","UDP_TABLE","WINDOWS_TCP","WINDOWS_UDP","GetExtendedTcpTable","GetExtendedUdpTable");
            case "offered","negotiated" -> tokens(v,"SSL3","TLS1.0","TLS1.1","TLS1.2","TLS1.3");
            case "alpn" -> tokens(v,"h2","http/1.1","http/1.0","h3","dot","doq","mqtt","imap","smtp","pop3","ftp","acme-tls/1","webrtc","OTHER");
            default -> "UNKNOWN";
        };
    }

    private static String tokens(String value,String... options){
        if(value.isEmpty())return "";
        if(value.length()>128)return "UNKNOWN";
        var safe=new StringJoiner(",");
        for(var part:value.split(","))safe.add(allowed(part,options));
        return safe.toString();
    }
    private void array(String file,String sql)throws SQLException,IOException{
        zip.putNextEntry(new ZipEntry(file+".json"));
        var out=new JsonWriter(new BufferedWriter(new OutputStreamWriter(zip,StandardCharsets.UTF_8)));
        out.beginArray();
        try(var stmt=db.createStatement();var rs=stmt.executeQuery(sql)){
            var meta=rs.getMetaData();
            while(rs.next()){
                out.beginObject();
                for(int i=1;i<=meta.getColumnCount();i++){
                    String field=meta.getColumnLabel(i);
                    out.name(field);
                    if(rs.getObject(i)==null)out.nullValue();
                    else if(sessions!=null && (field.equals("flow")||field.equals("seq")||field.equals("request"))){
                        String kind=field.equals("flow")?"flow":"packet";
                        out.value(InspectionShare.captureLink(labels,rs.getString("capture"),kind,rs.getLong(i)));
                    }else switch(field){
                        case "first_ms","last_ms","elapsed","bytes","stored","delivered","accepted","truncated","rejected",
                            "incomplete","observed","dropped","pressure","flows","destinations","domains","warnings",
                            "section","iface","link","snaplen","resolution","offset","flow","seq","request","sport","dport",
                            "sent","received","packets","response","rcode","ttl","ech","raw_retained" -> out.value(rs.getLong(i));
                        default -> out.value(safe(field,rs,i));
                    }
                }
                out.endObject();
            }
        }
        out.endArray();out.flush();zip.closeEntry();
    }
    void protocols(Map<String,Object> manifest)throws SQLException,IOException{
        new LabShare(db,zip,labels,new InspectionShare(db,zip,labels,sessions,hypotheses)).write(manifest);
    }
    void servers(Map<String,Object> manifest)throws SQLException,IOException{
        new ServerShare(db,zip,labels).write(manifest);
    }
    void write(Map<String,Object> manifest)throws SQLException,IOException{
        var overview=new LinkedHashMap<String,Object>();
        try(var stmt=db.createStatement();var rs=stmt.executeQuery("""
                SELECT min(first),max(last),count(*),count(observed),count(dropped),count(nullif(filter,'')),
                    sum(source='DEMO'),sum(source IN ('LIVE','ANDROID')),sum(source='FILE') FROM captures""")){
            rs.next();
            String[] keys={"first_ms","last_ms","captures","observed_available","drops_available","filtered","demo","live","import"};
            for(int i=1;i<=keys.length;i++)overview.put(keys[i-1],rs.getObject(i)==null?"UNKNOWN":rs.getLong(i));
            overview.put("observed_unavailable",rs.getLong(3)-rs.getLong(4));
            overview.put("drops_unavailable",rs.getLong(3)-rs.getLong(5));
        }
        overview.put("filters","Capture filters are shown as per-export aliases. All committed rows included regardless of display filters.");
        overview.put("evidence","Packet observations, rule-based associations and manual verdicts are distinct.");
        overview.put("limits","Unknown losses remain null. Time bounds are UTC epoch milliseconds when present. Active data is provisional.");
        manifest.put("discovery",overview);
        manifest.put("modules",List.of("analyzer","investigations","network","diagnostics","integrity","discovery"));
        manifest.put("excluded",List.of("listener labels","routes","headers","credentials","certificates","keys","addresses",
                "payloads","capture files","process names and PIDs","device names","filter literals","notes","paths","DNS names"));
        array("CAPTURE_SUMMARY","SELECT id capture,source origin,format,state,first first_ms,last last_ms,elapsed,filter scope,keep_bytes raw_retained FROM captures");
        array("CAPTURE_INTERFACES","SELECT capture,section,iface,link,snaplen,resolution,offset,observed,dropped FROM capture_interfaces");
        array("CAPTURE_STATISTICS","SELECT id capture,observed,delivered,accepted,stored,bytes,truncated,rejected,incomplete,dropped,pressure,flows,destinations,domains,warnings FROM captures");
        array("NETWORK_FLOWS","SELECT capture,id flow,section,iface,src,sport,dst,dport,transport,app,domain,first first_ms,last last_ms,packets,sent,received FROM capture_flows");
        array("OBSERVED_ENDPOINTS","SELECT capture,dst,dport,transport,count(*) flows,sum(packets) packets,sum(sent+received) bytes FROM capture_flows GROUP BY capture,dst,dport,transport");
        array("DNS_OBSERVATIONS","SELECT capture,seq,domain,type,value answer,ttl,response,rcode,request FROM capture_dns");
        array("TLS_OBSERVATIONS","SELECT capture,seq,kind,offered,negotiated,sni,alpn,ech FROM capture_tls");
        array("PROCESS_OBSERVATIONS","SELECT capture,seq,name process,source attribution,confidence FROM capture_processes");
        array("STATIC_DYNAMIC_CORRELATIONS","""
                SELECT m.capture,e.value endpoint,m.flow,m.seq,m.reason,m.confidence,q.status verdict,r.inquiry hypothesis
                FROM capture_matches m JOIN endpoints e ON e.id=m.endpoint LEFT JOIN capture_reviews r USING(capture,endpoint,flow)
                LEFT JOIN inquiries q ON q.id=r.inquiry""");
        if(sessions!=null)new InspectionShare(db,zip,labels,sessions,hypotheses).write(manifest);
        ShareArchive.entry(zip,"CAPTURE_LIMITATIONS.md","""
                # Capture boundaries

                A monitored interface sees a subset of traffic. Provider counters use provider-specific scopes.
                Null means unavailable. Truncation, rejection, missing accepted records and upstream drops differ.
                A live snapshot can still have pending writes. Only stored rows can be inspected.
                Packet-local decoding misses split messages and encrypted names. NAT and port reuse can obscure ownership.
                Aliases are local to this ZIP. Timing, volumes and port numbers can remain identifying. Review before sharing.
                """);
        ShareArchive.entry(zip,"DISCOVERY_REPORT.md","""
                # Discovery

                Start with CAPTURE_SUMMARY and CAPTURE_STATISTICS. Separate DEMO from FILE, LIVE and ANDROID.
                ANDROID scope records a requested application filter. Packet data alone cannot verify app identity.
                Within each capture, join flow references to NETWORK_FLOWS. A sequence reference identifies a packet.
                DNS_TTL refers to a DNS reply, DNS_QUERY to a question, VISIBLE_HOST to a clear host label.
                Match endpoint aliases to ENDPOINTS and hypothesis aliases to HYPOTHESES for human decisions.
                Inspect counts, directions and times before accepting any association. Traffic alone cannot establish service identity.
                """);
    }
}
