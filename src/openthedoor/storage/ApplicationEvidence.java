package openthedoor.storage;

import java.sql.*;
import openthedoor.android.AndroidResolver;
import openthedoor.android.Pcapdroid;
import openthedoor.discovery.ApplicationIdentity;
import openthedoor.discovery.Wire;
import openthedoor.discovery.Wire.Packet;
import openthedoor.discovery.nativecap.WindowsAttribution;

/** Schema 11. Private per-packet observations, independent of the requested package filter. */
final class ApplicationEvidence {
    private ApplicationEvidence(){}
    static void migrate(Statement s)throws SQLException{
        s.execute("""
                CREATE TABLE capture_identity(
                    capture INTEGER,seq INTEGER,device TEXT NOT NULL,display TEXT NOT NULL,package_name TEXT NOT NULL,
                    uid INTEGER NOT NULL,process TEXT NOT NULL,pid INTEGER NOT NULL,instance TEXT NOT NULL,
                    origin TEXT NOT NULL,confidence TEXT NOT NULL,observed INTEGER NOT NULL,side TEXT NOT NULL,
                    category TEXT NOT NULL,version TEXT NOT NULL,
                    PRIMARY KEY(capture,seq),
                    FOREIGN KEY(capture,seq) REFERENCES capture_packets(capture,seq) ON DELETE CASCADE
                ) WITHOUT ROWID,STRICT""");
    }

    /** The vendor trailer stays in the original frame. IP and transport lengths bound the decoders. */
    static ApplicationIdentity fromPacket(Packet packet,AndroidResolver resolver){
        if(!packet.identity().origin().equals("UNKNOWN"))return packet.identity();
        if(packet.link().type()!=1)return ApplicationIdentity.UNKNOWN;
        var extra=Pcapdroid.trailer(packet.link().type(),packet.original(),packet.bytes());
        if(extra.isEmpty())return ApplicationIdentity.UNKNOWN;
        var t=extra.get();
        Long time=Wire.millis(packet.link(),packet.ticks());
        long at=time==null?-1:time;
        if(resolver==null){
            // An offline label is a statement by the file, never a lookup against today's device.
            return new ApplicationIdentity("",t.uid()<0?"":t.label(),"",t.uid(),"",-1,"","PCAPDROID",
                    t.uid()<0 || t.label().isBlank()?"UNKNOWN":"LOW",at,"UNKNOWN","UNKNOWN","");
        }
        var app=resolver.resolve(t.uid(),t.label());
        return new ApplicationIdentity(app.device(),app.label(),app.packageName(),app.uid(),"",-1,app.instance(),
                app.packageName().isBlank()?"PCAPDROID":"PCAPDROID_UID",app.confidence(),at,t.side(),app.group(),app.version());
    }

    static ApplicationIdentity fromLive(Packet packet,AndroidResolver resolver,CaptureDiagnostics.Counter counters){
        var bytes=packet.bytes();
        int link=packet.link().type();
        var parsed=Pcapdroid.trailer(link,packet.original(),bytes);
        Long time=Wire.millis(packet.link(),packet.ticks());
        long at=time==null?-1:time;
        if(parsed.isEmpty()){
            String failure=Pcapdroid.failure(link,packet.original(),bytes);
            counters.mark(failure);
            return new ApplicationIdentity("","","",-1,"",-1,"","ANDROID_"+failure,"UNKNOWN",at,"UNKNOWN","UNKNOWN","");
        }
        var extra=parsed.get();
        counters.mark("VALID");
        counters.mark(Pcapdroid.labelState(bytes,extra));
        int uid=extra.uid();
        if(uid<0)counters.mark("UID_MINUS_ONE");
        if(resolver==null){
            counters.mark("ADB");
            return new ApplicationIdentity("","","",uid,"",-1,"","ANDROID_ADB","UNKNOWN",at,extra.side(),"UNKNOWN","");
        }
        if(resolver.excludes(uid)){
            counters.mark("FOREIGN");
            counters.mark(uid<10000?"OTHER_SYSTEM_RANGE":"OTHER_APP_RANGE");
            return null;
        }
        boolean socket=uid<0 && resolver.socketOwner(bytes,extra.side(),at);
        var app=resolver.resolve(socket?resolver.selectedUid():uid,socket?"":extra.label());
        String reason=resolver.missingReason(uid);
        String origin;
        if(app.packageName().isBlank()){
            if(uid>=0)counters.mark(reason);
            origin=uid<0?"PCAPDROID":"ANDROID_"+reason;
        }else{
            origin=socket?"ANDROID_SOCKET":"PCAPDROID_UID";
            counters.mark(socket?"SOCKET":"MATCH");
            if(app.label().equals(app.packageName()))counters.mark("PACKAGE_ONLY");
        }
        return new ApplicationIdentity(app.device(),app.label(),app.packageName(),app.uid(),"",-1,app.instance(),origin,
                socket?"MEDIUM":app.confidence(),at,extra.side(),app.group(),app.version());
    }

    static ApplicationIdentity windows(WindowsAttribution.Match m,String relation){
        return new ApplicationIdentity("Windows",m.display(),"",-1,m.name(),m.pid(),m.instance(),
                m.source().equals("GetExtendedTcpTable")?"WINDOWS_TCP":"WINDOWS_UDP",m.confidence(),
                m.at(),m.side(),m.pid()==4?"SYSTEM":relation,"");
    }

    static ApplicationIdentity read(ResultSet r)throws SQLException{
        if(r.getString("origin")!=null){
            return new ApplicationIdentity(r.getString("device"),r.getString("display"),r.getString("package_name"),
                    r.getLong("uid"),r.getString("process"),r.getLong("pid"),r.getString("instance"),r.getString("origin"),
                    r.getString("confidence"),r.getLong("observed"),r.getString("side"),r.getString("category"),r.getString("version"));
        }
        // Older Windows snapshots recorded a process, without a verified endpoint side.
        if(r.getString("legacy_name")!=null){
            return new ApplicationIdentity("Windows",r.getString("legacy_name"),"",-1,r.getString("legacy_name"),
                    r.getLong("legacy_pid"),"",r.getString("legacy_source").equals("GetExtendedTcpTable")?
                    "WINDOWS_TCP":"WINDOWS_UDP",r.getString("legacy_confidence"),r.getLong("legacy_at"),
                    "UNKNOWN","UNKNOWN","");
        }
        return ApplicationIdentity.UNKNOWN;
    }
}
