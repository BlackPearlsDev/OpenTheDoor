package openthedoor.storage;

import static openthedoor.storage.Database.*;
import openthedoor.storage.InspectionService.*;

/** Read-only joins. The receiver has no dependency on Protocol Lab. */
public final class LabLinks {
    private LabLinks(){}
    public static String listener(ProjectStore store,Project p,Source source){
        if(source.capture())return "";
        return store.query(p,db->one(db,"SELECT coalesce((SELECT listener FROM listener_sessions WHERE session_id=?),'')",
                r->r.getString(1),source.id()));
    }
    public static boolean encrypted(ProjectStore store,Project p,Slice range) {
        Source src=range.source();
        if(range.flow()==0)return false;
        return store.query(p,db->number(db,src.capture()?
                "SELECT EXISTS(SELECT 1 FROM capture_flows WHERE capture=? AND id=? AND app IN ('TLS','QUIC','DTLS'))":
                """
                SELECT EXISTS(SELECT 1 FROM network_events e JOIN event_details d USING(session_id,seq)
                WHERE session_id=? AND connection_id=? AND format IN ('TLS','QUIC','DTLS'))""",src.id(),range.flow())!=0);
    }
}
