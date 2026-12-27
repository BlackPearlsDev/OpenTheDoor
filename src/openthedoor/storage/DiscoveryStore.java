package openthedoor.storage;

import java.io.*;
import java.util.*;
import java.nio.file.Path;
import java.sql.*;
import java.util.concurrent.Callable;
import openthedoor.discovery.*;
import openthedoor.discovery.Discovery.*;
import openthedoor.discovery.nativecap.Npcap;
import static openthedoor.storage.Database.*;

/** Project-scoped metadata queries and lifecycle transactions. No live source is restored automatically. */
public final class DiscoveryStore {
    final ProjectStore store;
    final Project project;
    final CaptureProvider provider;
    public DiscoveryStore(ProjectStore store,Project project){this(store,project,Npcap::capture);}
    DiscoveryStore(ProjectStore store,Project project,CaptureProvider provider){
        this.store=store;this.project=project;this.provider=provider;
    }
    public CaptureJob start(String mode,Path file,String device,String filter,Options options,String resume){
        if(!Set.of("DEMO","FILE","LIVE").contains(mode) || mode.equals("LIVE") && (device.isBlank()||filter.isBlank()))
            throw new IllegalArgumentException("SOURCE");
        return new CaptureJob(this,mode,file,device,filter,options,resume).start();
    }
    public CaptureJob withProcessNames(String device,String filter,Options options,Path selected){
        if(!options.processes() || device.isBlank() || filter.isBlank())throw new IllegalArgumentException("SOURCE");
        var job=new CaptureJob(this,"LIVE",null,device,filter,options,"");
        job.selectedExecutable=selected;
        return job.start();
    }
    public CaptureJob android(String deviceKey,String packageName,Options options,Callable<InputStream> connect){
        if(!deviceKey.matches("[a-f0-9]{64}") || packageName.length()>255
                || !packageName.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
                || options.processes())throw new IllegalArgumentException("SOURCE");
        return new CaptureJob(this,"ANDROID",null,deviceKey,packageName,options,"",new AndroidPcap(connect)).start();
    }
    void begin(CaptureJob job){
        store.write(project,db->{
            if(number(db,"SELECT archived FROM projects")!=0)throw new SQLException("ARCHIVED");
            if(job.resuming){
                if(execute(db,"""
                        UPDATE captures SET state='ACTIVE',issue='',incomplete=0,rejected=0,accepted=stored,delivered=stored,
                        warnings=0,started=? WHERE id=? AND source='FILE' AND digest=? AND state IN ('CANCELLED','INTERRUPTED','ERROR')""",
                        job.started,job.id,job.digest)!=1)throw new SQLException("BUSY");
                execute(db,"DELETE FROM capture_issues WHERE capture=?",job.id);
                clearDerived(db,job.id);
            }else{
                execute(db,"""
                        INSERT INTO captures(id,source,state,started,name,path,filter,keep_bytes,total,part_size)
                        VALUES(?,?,'ACTIVE',?,?,?,?,?,?,?)""",job.id,job.source,job.started,
                        job.file!=null?job.file.getFileName().toString():job.source.equals("DEMO")?(job.device.equals("INSPECT")?"DEMO V2":"DEMO"):job.device,
                        job.file==null?"":job.file.toString(),job.filter,job.options.keepBytes()?1:0,job.total,job.options.partBytes());
            }
            return null;
        });
    }
    void identify(CaptureJob job){
        store.write(project,db->execute(db,"UPDATE captures SET digest=? WHERE id=?",job.digest,job.id));
    }
    public CaptureDiagnostics.Report diagnostics(String capture,CaptureJob current){
        return store.query(project,db->CaptureDiagnostics.read(db,capture,current!=null && current.id.equals(capture)?current:null));
    }
    void finish(CaptureJob job,String state){
        store.write(project,db->{
            CaptureDiagnostics.save(db,job);
            long[] totals=new long[]{job.destinations,job.domains};
            if(job.stored>0){
                totals[0]=number(db,"SELECT count(DISTINCT dst) FROM capture_flows WHERE capture=?",job.id);
                totals[1]=number(db,"""
                        SELECT count(*) FROM (SELECT domain FROM capture_dns WHERE capture=? AND domain<>''
                        UNION SELECT domain FROM capture_flows WHERE capture=? AND domain<>'')""",job.id,job.id);
                correlate(db,job.id);
            }
            job.destinations=totals[0];job.domains=totals[1];
            if(execute(db,"""
                    UPDATE captures SET state=?,format=?,elapsed=?,position=?,delivered=?,accepted=?,rejected=?,
                    incomplete=?,pressure=?,observed=?,dropped=?,warnings=?,issue=?,destinations=?,domains=?
                    WHERE id=? AND state='ACTIVE'""",state,job.format,job.progress().elapsed(),job.position,job.delivered,
                    job.accepted,job.rejected,job.incomplete,job.pressure,job.observed,job.dropped,job.warnings,job.issue,
                    job.destinations,job.domains,job.id)!=1)throw new SQLException("INACTIVE");
            return null;
        });
    }
    void failure(CaptureJob job){
        store.write(project,db->execute(db,"""
                UPDATE captures SET state='ERROR',issue=?,accepted=?,delivered=?,incomplete=?,rejected=? WHERE id=?""",
                job.issue,job.accepted,job.delivered,job.incomplete,job.rejected,job.id));
    }
    private static Long optional(ResultSet r,String column)throws SQLException{
        long n=r.getLong(column);return r.wasNull()?null:n;
    }
    private static Summary summary(ResultSet r)throws SQLException{
        String state=r.getString("state"),source=r.getString("source"),sha=r.getString("digest");
        boolean keep=r.getBoolean("keep_bytes");
        var p=new Progress(r.getString("id"),source,state,r.getLong("started"),r.getLong("elapsed"),r.getLong("position"),
                r.getLong("total"),r.getLong("delivered"),r.getLong("accepted"),r.getLong("stored"),r.getLong("bytes"),
                r.getLong("truncated"),r.getLong("rejected"),r.getLong("incomplete"),optional(r,"observed"),optional(r,"dropped"),
                r.getLong("flows"),r.getLong("destinations"),r.getLong("domains"),0,r.getLong("pressure"),r.getString("issue"));
        boolean trusted=sha.length()==64 && !"CHANGED".equals(p.issue()) && source.equals("FILE");
        return new Summary(p,r.getString("format"),r.getString("name"),sha,r.getString("filter"),keep,
                optional(r,"first"),optional(r,"last"),r.getInt("interfaces"),r.getLong("warnings"),
                trusted && Set.of("CANCELLED","INTERRUPTED","ERROR").contains(state),
                !state.equals("ACTIVE") && p.stored()>0 && (keep||trusted));
    }
    private static final String SUMMARY="""
            SELECT c.*,(SELECT count(*) FROM capture_interfaces i WHERE i.capture=c.id) interfaces FROM captures c
            """;
    public List<Summary> history(){
        return store.query(project,db->rows(db,SUMMARY+" ORDER BY started DESC LIMIT 500",DiscoveryStore::summary));
    }
    public Summary summary(String id){
        return store.query(project,db->one(db,SUMMARY+" WHERE id=?",DiscoveryStore::summary,id));
    }
    public boolean verifyFile(String id)throws IOException{
        var item=summary(id);
        if(!"FILE".equals(item.progress().source()) || item.sha256().isEmpty())return false;
        return item.sha256().equals(CaptureFiles.digest(CaptureFiles.input(sourceFile(id)),()->false,n->{}));
    }
    Path sourceFile(String id){
        return store.query(project,db->one(db,"SELECT path FROM captures WHERE id=? AND source='FILE'",r->Path.of(r.getString(1)),id));
    }
    private static void clearDerived(Connection db,String id)throws SQLException{
        execute(db,"DELETE FROM inspected_streams WHERE capture=1 AND source=?",id);
        execute(db,"DELETE FROM packet_findings WHERE capture=1 AND source=?",id);
    }
    public void delete(String id){
        store.write(project,db->{
            if(execute(db,"DELETE FROM captures WHERE id=? AND state<>'ACTIVE'",id)!=1)throw new SQLException("BUSY");
            clearDerived(db,id);
            return null;
        });
    }
    public List<Row> page(String id,View view,Filter filter,int offset,int limit){
        if(limit<1||limit>500||offset<0)throw new IllegalArgumentException("LIMIT");
        return store.query(project,db->CaptureViews.page(db,id,view,filter,offset,limit));
    }
    public void export(String id,Export format,Path output,boolean explicitRaw)throws IOException,SQLException{
        CaptureExport.write(this,id,format,output,explicitRaw);
    }
    public void correlate(String id){
        store.write(project,db->{
            if(number(db,"SELECT count(*) FROM captures WHERE id=? AND state<>'ACTIVE'",id)!=1)throw new SQLException("BUSY");
            correlate(db,id);return null;
        });
    }
    private static void correlate(Connection db,String id)throws SQLException{
        execute(db,"DELETE FROM capture_matches WHERE capture=?",id);
        // Bound fan-out even when hundreds of static URLs point to the same host.
        String[] matches={
            """
            SELECT f.capture,e.id,f.id,f.host_seq,'VISIBLE_HOST',
                CASE WHEN (e.port IS NULL OR e.port=f.dport)
                    AND e.transport NOT IN ('UDP','MQTT','MQTTS')
                    AND (e.transport NOT IN ('HTTPS','WSS') OR f.app='TLS')
                    AND (e.transport NOT IN ('HTTP','WS') OR f.app='HTTP')
                THEN 'PROBABLE' ELSE 'POSSIBLE' END
            FROM capture_flows f JOIN endpoints e ON lower(rtrim(e.domain,'.'))=f.domain
            WHERE f.capture=? AND f.domain<>'' AND f.host_seq>0""",
            """
            SELECT f.capture,e.id,f.id,f.dns_seq,'DNS_TTL','POSSIBLE'
            FROM capture_flows f JOIN endpoints e ON lower(rtrim(e.domain,'.'))=f.domain
            WHERE f.capture=? AND f.domain<>'' AND f.dns_seq>0""",
            """
            SELECT f.capture,e.id,f.id,f.id,'ADDRESS','POSSIBLE'
            FROM capture_flows f JOIN endpoints e ON lower(rtrim(e.domain,'.'))=f.dst WHERE f.capture=? AND f.dst<>''""",
            """
            SELECT d.capture,e.id,p.flow,d.seq,'DNS_QUERY','POSSIBLE'
            FROM capture_dns d JOIN endpoints e ON lower(rtrim(e.domain,'.'))=lower(rtrim(d.domain,'.'))
            JOIN capture_packets p ON p.capture=d.capture AND p.seq=d.seq
            WHERE d.capture=? AND d.response=0 AND d.domain<>''"""
        };
        execute(db,"DELETE FROM capture_issues WHERE capture=? AND code='MATCH_LIMIT'",id);
        for(var query:matches){
            if(execute(db,"INSERT OR IGNORE INTO capture_matches "+query+" LIMIT 25000",id)>=25000)
                execute(db,"INSERT OR IGNORE INTO capture_issues VALUES(?,'MATCH_LIMIT',0,1)",id);
        }
    }
    public long review(String id,long endpoint,long flow,String status,String note){
        Project.checked(note,10000);
        if(!Inquiries.STATES.contains(status))throw new IllegalArgumentException("STATUS");
        return store.write(project,db->{
            if(number(db,"SELECT count(*) FROM capture_matches WHERE capture=? AND endpoint=? AND flow=?",id,endpoint,flow)==0)
                throw new SQLException("NO_MATCH");
            long inquiry=number(db,"SELECT coalesce(max(inquiry),0) FROM capture_reviews WHERE capture=? AND endpoint=? AND flow=?",id,endpoint,flow);
            long now=System.currentTimeMillis();
            String old="";
            if(inquiry==0){
                execute(db,"INSERT INTO inquiries(title,note,status,pinned,modified) VALUES(?,?,?,1,?)",
                        "PCAP · #"+endpoint+" / "+flow,note,status,now);
                inquiry=number(db,"SELECT last_insert_rowid()");
                execute(db,"INSERT INTO capture_reviews VALUES(?,?,?,?)",id,endpoint,flow,inquiry);
            }else{
                old=one(db,"SELECT status FROM inquiries WHERE id=?",r->r.getString(1),inquiry);
                execute(db,"UPDATE inquiries SET status=?,note=?,modified=? WHERE id=?",status,note,now,inquiry);
            }
            execute(db,"INSERT INTO research_history(at,kind,ref,subject,previous,current,detail) VALUES(?,?,?,?,?,?,?)",
                    now,"CAPTURE",inquiry,id,old,status,"#"+endpoint+" / "+flow);
            return inquiry;
        });
    }
}
