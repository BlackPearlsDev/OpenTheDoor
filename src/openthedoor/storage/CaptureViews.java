package openthedoor.storage;

import java.sql.*;
import java.util.*;
import openthedoor.discovery.Discovery.*;
import static openthedoor.storage.Database.*;

/** Fixed projections only. Search text is always a literal bound value. No BLOBs on display queries. */
final class CaptureViews {
    private CaptureViews(){}
    private static String projection(View view){
        return switch(view){
            case PACKETS -> """
                    SELECT p.seq,p.flow,0,0,p.part,p.seq,p.at,p.section||'/'||p.iface,i.link,p.network,p.transport,p.src,
                        nullif(p.sport,-1),p.dst,nullif(p.dport,-1),p.size,p.original,p.app,p.status,nullif(p.flow,0),
                        p.vlan,p.part,p.issue
                    FROM capture_packets p JOIN capture_interfaces i USING(capture,section,iface) WHERE p.capture=?""";
            case FLOWS -> """
                    SELECT id,id,0,0,0,id,src,sport,dst,dport,transport,app,domain,first,last,
                        CASE WHEN first IS NOT NULL AND last IS NOT NULL THEN last-first END,
                        packets,sent,received,state,section||'/'||iface FROM capture_flows WHERE capture=?""";
            case DESTINATIONS -> """
                    SELECT min(id),0,0,0,0,dst,dport,transport,count(*),sum(packets),sum(sent+received),
                        CASE WHEN min(domain)=max(domain) THEN min(domain) ELSE '' END
                    FROM capture_flows WHERE capture=? GROUP BY dst,dport,transport""";
            case DNS -> """
                    SELECT d.seq,p.flow,0,0,p.part,d.seq,p.at,d.domain,d.type,d.value,nullif(d.ttl,-1),d.response,
                        d.rcode,nullif(d.request,0),nullif(p.flow,0)
                    FROM capture_dns d JOIN capture_packets p USING(capture,seq) WHERE d.capture=?""";
            case TLS -> """
                    SELECT t.seq,p.flow,0,0,p.part,t.seq,p.at,t.kind,t.offered,t.negotiated,t.sni,t.alpn,t.ech,t.hint,nullif(p.flow,0)
                    FROM capture_tls t JOIN capture_packets p USING(capture,seq) WHERE t.capture=?""";
            case PROCESSES -> """
                    SELECT t.seq,p.flow,0,0,p.part,t.seq,t.at,t.pid,t.name,t.source,t.confidence,nullif(p.flow,0)
                    FROM capture_processes t JOIN capture_packets p USING(capture,seq) WHERE t.capture=?""";
            case PROTOCOLS -> """
                    SELECT min(seq),0,0,0,0,network,transport,app,status,count(*),sum(size)
                    FROM capture_packets WHERE capture=? GROUP BY network,transport,app,status""";
            case INTERFACES -> """
                    SELECT 0,0,0,0,0,section||'/'||iface,name,description,link,snaplen,resolution,offset,observed,dropped
                    FROM capture_interfaces WHERE capture=?""";
            case CORRELATIONS -> """
                    SELECT m.seq,m.flow,m.endpoint,coalesce(r.inquiry,0),0,e.value,e.domain,m.reason,m.confidence,
                        m.seq,m.flow,e.transport,e.annotation,coalesce(q.status,'UNKNOWN'),r.inquiry
                    FROM capture_matches m JOIN endpoints e ON m.endpoint=e.id
                    LEFT JOIN capture_reviews r USING(capture,endpoint,flow) LEFT JOIN inquiries q ON q.id=r.inquiry
                    WHERE m.capture=?""";
            case NAMES -> "SELECT 0,0,0,0,0,section,name,address FROM capture_names WHERE capture=?";
            case ERRORS -> """
                    SELECT seq,0,0,0,0,nullif(seq,0),code,count FROM capture_issues WHERE capture=?
                    UNION ALL SELECT 0,0,0,0,0,NULL,issue,1 FROM captures WHERE id=? AND issue<>''""";
            case MAP -> """
                    SELECT f.id,f.id,0,0,0,f.src,f.dst,f.transport,f.app,f.domain,f.packets,f.sent+f.received,
                      (SELECT max(m.confidence) FROM capture_matches m WHERE m.capture=f.capture AND m.flow=f.id),f.id
                    FROM capture_flows f WHERE f.capture=?""";
        };
    }

    static List<Row> page(Connection db,String id,View view,Filter filter,int offset,int limit)throws SQLException{
        var keys=new ArrayList<String>();
        for(int i=0;i<view.columns.size();i++)keys.add("v"+i);
        var params=new ArrayList<Object>();params.add(id);
        if(view==View.ERRORS)params.add(id);
        var sql=new StringBuilder("WITH items(s,f,e,q,b,").append(String.join(",",keys))
                .append(") AS (").append(projection(view)).append(") SELECT * FROM items WHERE 1");
        if(filter.seq()>0){sql.append(" AND s=?");params.add(filter.seq());}
        if(filter.flow()>0){sql.append(" AND f=?");params.add(filter.flow());}
        if(filter.endpoint()>0){sql.append(" AND e=?");params.add(filter.endpoint());}
        if(filter.part()>0){sql.append(" AND b=?");params.add(filter.part());}
        if(!filter.text().isEmpty()){
            sql.append(" AND (");
            for(int i=0;i<keys.size();i++){
                if(i!=0)sql.append(" OR ");
                sql.append("instr(lower(").append(keys.get(i)).append("),?)>0");
                params.add(filter.text().toLowerCase(Locale.ROOT));
            }
            sql.append(')');
        }
        sql.append(" ORDER BY s LIMIT ? OFFSET ?");params.add(limit);params.add(offset);
        return rows(db,sql.toString(),r->{
            var fields=new ArrayList<String>();
            for(int i=0;i<keys.size();i++)fields.add(Objects.toString(r.getString(i+6),""));
            return new Row(r.getLong(1),r.getLong(2),r.getLong(3),r.getLong(4),List.copyOf(fields));
        },params.toArray());
    }
}
