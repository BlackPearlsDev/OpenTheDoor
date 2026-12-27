package openthedoor.storage;

import java.sql.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import openthedoor.android.AndroidResolver;
import openthedoor.discovery.AndroidPcap;

import static openthedoor.storage.Database.*;

/** Private per-capture counts. No labels, addresses or bytes of excluded frames ever enter these counters. */
public final class CaptureDiagnostics {
    private CaptureDiagnostics(){}
    static void migrate(Statement s)throws SQLException{
        s.execute("""
                CREATE TABLE capture_diagnostics(
                    capture INTEGER REFERENCES captures ON DELETE CASCADE,
                    metric TEXT NOT NULL, total INTEGER NOT NULL CHECK(total>=0),
                    PRIMARY KEY(capture,metric)
                ) WITHOUT ROWID,STRICT""");
    }
    static final class Counter {
        private final Map<String,LongAdder> counts=new ConcurrentHashMap<>();
        void mark(String key){counts.computeIfAbsent(key,k->new LongAdder()).increment();}
        Map<String,Long> snapshot(AndroidResolver resolver,AndroidPcap receiver){
            var result=new HashMap<String,Long>();
            counts.forEach((key,value)->result.put(key,value.sum()));
            result.put("VERSION",1L);
            result.put("RESOLVER",resolver!=null?1L:0L);
            if(resolver!=null){
                result.put("CHECKS",(long)resolver.socketChecks());
                result.put("CHECK_ERRORS",(long)resolver.socketErrors());
            }
            if(receiver.cutRecord())result.put("CUT",1L);
            if(receiver.invalidRecord())result.put("READER_INVALID",1L);
            return result;
        }
    }
    static void save(Connection db,CaptureJob job)throws SQLException{
        if(!job.source.equals("ANDROID"))return;
        try(var insert=db.prepareStatement("""
                INSERT INTO capture_diagnostics VALUES(?,?,?)
                ON CONFLICT(capture,metric) DO UPDATE SET total=excluded.total""")){
            for(var entry:job.measurements().entrySet()){
                insert.setString(1,job.id);
                insert.setString(2,entry.getKey());
                insert.setLong(3,entry.getValue());
                insert.addBatch();
            }
            insert.executeBatch();
        }
    }

    public record Report(Map<String,Long> counts,boolean historic,boolean active){
        public Report{counts=Map.copyOf(counts);}
        public long count(String key){return counts.getOrDefault(key,0L);}
    }

    static Report read(Connection db,String id,CaptureJob current)throws SQLException{
        var values=new HashMap<String,Long>();
        try(var stmt=prepare(db,"SELECT metric,total FROM capture_diagnostics WHERE capture=?",id);
            var results=stmt.executeQuery()){
            while(results.next())values.put(results.getString(1),results.getLong(2));
        }
        boolean active=current!=null && current.progress().active();
        if(active)values.putAll(current.measurements());
        boolean historic=!values.containsKey("VERSION");
        try(var stmt=prepare(db,"""
                SELECT delivered,accepted,rejected,stored,incomplete,pressure,truncated,flows,observed,dropped,source='ANDROID' android,
                (SELECT snaplen FROM capture_interfaces i WHERE i.capture=c.id LIMIT 1) snaplen,
                (SELECT link FROM capture_interfaces i WHERE i.capture=c.id LIMIT 1) link,
                EXISTS(SELECT 1 FROM capture_issues i WHERE i.capture=c.id AND code='ANDROID_OUT_OF_SCOPE') excluded
                FROM captures c WHERE id=?""",id);var r=stmt.executeQuery()){
            if(!r.next())throw new SQLException("MISSING");
            for(String key:List.of("delivered","accepted","rejected","stored","incomplete","pressure","truncated",
                    "flows","observed","dropped","snaplen","link","excluded","android"))
                if(r.getObject(key)!=null)values.put(key,r.getLong(key));
        }
        if(active){
            var p=current.progress();
            values.put("delivered",p.delivered());values.put("accepted",p.accepted());values.put("rejected",p.rejected());
            values.put("stored",p.stored());values.put("incomplete",p.incomplete());values.put("pressure",p.pressure());
        }
        try(var stmt=prepare(db,"""
                SELECT count(*),coalesce(sum(confidence<>'UNKNOWN'),0),coalesce(sum(uid=-1 AND origin='PCAPDROID'),0),
                       coalesce(sum(origin='PCAPDROID_UID'),0),coalesce(sum(origin IN ('PCAPDROID_UID','PCAPDROID')),0)
                FROM capture_identity WHERE capture=?""",id);var r=stmt.executeQuery()){
            r.next();
            values.put("identities",r.getLong(1));values.put("owners",r.getLong(2));
            if(historic){
                values.put("UID_MINUS_ONE",r.getLong(3));values.put("MATCH",r.getLong(4));values.put("VALID",r.getLong(5));
            }
        }
        return new Report(values,historic,active);
    }
}
