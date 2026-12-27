package openthedoor.storage;

import java.io.IOException;
import java.sql.*;
import java.util.*;
import openthedoor.discovery.ApplicationIdentity;
import openthedoor.storage.InspectionService.Source;
import static openthedoor.storage.Database.*;

/** One short read snapshot of committed events, never a second subscription to the receiver. */
record AutoWindow(List<Item> items, boolean incomplete, boolean clipped, AutoProfiles profiles,
                  long oldest,long newest,int pageSize,Set<Long> limitedFlows) {
    // These are view limits. TCP context has independent limits in both directions of the cursor.
    boolean visible(long seq) { return seq>=oldest && seq<=newest; }
    static final int LIMIT = 512;
    static final int BLOCK = 1 << 20;
    private static final String FRAMES = """
        SELECT p.seq, p.at, p.flow, p.transport, p.size, p.original, p.position, p.section, p.iface, p.vlan,
          p.src,p.dst,p.dport,p.sport,p.app,f.app flow_app,i.link,f.domain,f.host_seq,f.dns_seq,
          f.dst flow_dst,f.dport flow_port,b.flags first_flags,b.app first_app,b.status first_status,h.app host_app,
          a.device,a.display,a.package_name,a.uid,a.process,a.pid,a.instance,a.origin,a.confidence,a.observed,
          a.side,a.category,a.version,w.at legacy_at,w.pid legacy_pid,w.name legacy_name,
          w.source legacy_source,w.confidence legacy_confidence,
          EXISTS(SELECT 1 FROM capture_tls t WHERE t.capture=p.capture AND t.seq IN (p.seq,f.host_seq)
                 AND t.seq<=p.seq AND t.kind IN ('CLIENT_HELLO','SERVER_HELLO','HELLO_RETRY')) tls_proof,
          CASE WHEN f.id IS NULL THEN 'UNKNOWN'
               WHEN p.src=f.src AND p.sport=f.sport THEN 'FORWARD' ELSE 'REVERSE' END direction,
          CASE WHEN length(p.body)<=1048576 THEN p.body END body
        FROM capture_packets p
        JOIN capture_interfaces i USING(capture,section,iface)
        LEFT JOIN capture_flows f ON f.capture=p.capture AND f.id=p.flow
        LEFT JOIN capture_packets b ON b.capture=p.capture AND b.seq=p.flow
        LEFT JOIN capture_packets h ON h.capture=p.capture AND h.seq=f.host_seq
        LEFT JOIN capture_identity a ON a.capture=p.capture AND a.seq=p.seq
        LEFT JOIN capture_processes w ON w.capture=p.capture AND w.seq=p.seq
        WHERE p.capture=?""";
    private static final String EVENTS = """
        SELECT e.seq,e.at,e.connection_id flow,e.size,e.direction,e.kind,s.mode,substr(d.metadata,1,16) meta,
               coalesce(l.transport,'') transport,coalesce(l.host,'') host,l.port,
               coalesce(peer.local,'') local,coalesce(peer.remote,'') remote,
               CASE WHEN length(e.payload)<=1048576 THEN e.payload END body
        FROM network_events e JOIN sessions s ON s.id=e.session_id
        LEFT JOIN listener_sessions l ON l.session_id=e.session_id
        LEFT JOIN peer_details peer ON peer.session_id=e.session_id AND peer.id=e.connection_id
        LEFT JOIN event_details d ON d.session_id=e.session_id AND d.seq=e.seq
        WHERE e.session_id=?""";
    private static final String PAGE_FRAMES=FRAMES+" AND p.seq<? ORDER BY p.seq DESC LIMIT ?";
    private static final String PAGE_EVENTS=EVENTS+" AND e.seq<? ORDER BY e.seq DESC LIMIT ?";

    record Item(long seq, long flow, Long time, String direction, RemoteServer server, ApplicationIdentity identity, String transport,
                String hint, int size, int link, int original, String point, byte[] bytes, String issue, String summary) {
        boolean reverse() { return direction.equals("REVERSE") || direction.equals("SENT"); }
    }

    private static Item frame(ResultSet r, InspectionService.Bytes input, int size, Long time)
            throws SQLException, IOException {
        String transport = r.getString("transport");
        String hint = r.getString("flow_app");
        if (hint == null || hint.isEmpty()) hint = r.getString("app");
        if ("TLS".equals(hint) && !r.getBoolean("tls_proof"))hint=transport;
        if (r.getInt("dport") == 53 || r.getInt("sport") == 53) {
            if (!"TLS".equals(hint)) hint = transport.equals("TCP") ? "DNS_TCP" : "DNS";
        }
        // A flow-level upgrade indicator alone does not establish a WebSocket frame boundary.
        if (hint.isEmpty() || hint.equals("WEBSOCKET")) hint = transport;
        String point = r.getInt("section") + "/" + r.getInt("iface") + "/" + r.getString("vlan");
        byte[] bytes = input != null && size <= BLOCK ? input.part(r,size) : null;
        var identity=ApplicationEvidence.read(r);
        return new Item(r.getLong("seq"), r.getLong("flow"), time, r.getString("direction"),
                RemoteServer.frame(r,identity),identity,transport,hint,size,
                r.getInt("link"), r.getInt("original"), point, bytes, size > BLOCK ? "TRUNCATED" : "NO_BYTES","");
    }

    private static Item event(ResultSet r, boolean raw, int size, Long time) throws SQLException {
        String direction = switch (r.getString("direction")) {
            case "CLIENT_TO_SERVER", "CLIENT_TO_LISTENER", "HTTP_REQUEST" -> "RECEIVED";
            case "SERVER_TO_CLIENT", "HTTP_RESPONSE" -> "SENT";
            default -> "UNKNOWN";
        };
        String local=r.getString("local");
        if(local.isEmpty())local=RemoteServer.endpoint(r.getString("host"),r.getInt("port"));
        var server=RemoteServer.local(local,r.getString("remote"),direction.equals("SENT"));
        String transport = r.getString("transport");
        if (transport.isEmpty()) transport = switch (r.getString("mode")) {
            case "tcp-listen", "tcp-proxy" -> "TCP";
            case "http-listen" -> "HTTP";
            default -> "UNKNOWN";
        };
        // HTTPS/WSS listeners log their own application payloads after transport handling.
        String hint = transport.equals("TCP") || transport.equals("UDP") ? transport : "UNKNOWN";
        byte[] bytes = raw && size <= BLOCK ? r.getBytes("body") : null;
        if (bytes != null && bytes.length != size) bytes = null;
        String summary = "";
        String[] parts = Objects.toString(r.getString("meta"),"").split(" ",3);
        if ("HTTP_REQUEST".equals(r.getString("kind")) && openthedoor.network.MockRoute.METHODS.contains(parts[0]))
            summary = parts[0];
        if ("HTTP_RESPONSE".equals(r.getString("kind")) && parts.length>1 && parts[0].equals("HTTP/1.1")
                && parts[1].matches("[1-5][0-9]{2}")) summary = "HTTP "+parts[1];
        return new Item(r.getLong("seq"), r.getLong("flow"), time, direction, server,ApplicationIdentity.UNKNOWN,transport,hint,
                size, -1, size, "", bytes, size > BLOCK ? "TRUNCATED" : "NO_BYTES",summary);
    }

    static AutoWindow read(ProjectStore store, Project project, Source source,long before) throws Exception {
        try (var db = store.connect(project)) {
            db.setAutoCommit(false);
            var window=read(db,project,source,before);
            db.rollback();
            return window;
        }
    }

    static AutoWindow read(Connection db,Project project,Source source,long before) throws Exception {
        if(before<0)throw new IllegalArgumentException("Invalid page");
        boolean capture = source.capture();
        String sql = capture ? """
                SELECT keep_bytes OR (source='FILE' AND length(digest)=64 AND issue<>'CHANGED' AND state<>'ACTIVE')
                FROM captures WHERE id=?""" : """
                SELECT raw, incomplete+rejected>0 OR status NOT IN ('COMPLETE','ACTIVE')
                FROM sessions WHERE id=?""";
        // A capture rejection, including another UID outside scope, proves no TCP gap.
        // TCP sequence numbers establish holes. Unnumbered socket reads need a stricter rule.
        boolean raw, incomplete;
        try (var q=prepare(db,sql,source.id()); var result=q.executeQuery()) {
            if (!result.next()) throw new IOException("MISSING");
            raw = result.getBoolean(1);
            incomplete = !capture && result.getBoolean(2);
        }
        boolean clipped = false;
        var items = new ArrayList<Item>();
        long previous = 0;
        int budget = BLOCK * 2;
        int pageSize;
        long oldest,newest;
        var limited=new HashSet<Long>();
        try (var input = capture && raw ? new InspectionService.Bytes(db,source,()->false) : null;
             var q = prepare(db,capture ? PAGE_FRAMES : PAGE_EVENTS,source.id(),before==0?Long.MAX_VALUE:before,LIMIT + 1);
             var result = q.executeQuery()) {
            while (result.next()) {
                InspectionService.check(()->false);
                int size = result.getInt("size");
                if (size < 0) throw new IOException("SIZE");
                if (items.size() >= LIMIT || (raw && size <= BLOCK && size > budget)) {
                    clipped = true;
                    break;
                }
                Long at = result.getObject("at") == null ? null : result.getLong("at");
                var item = capture ? frame(result,input,size,at) : event(result,raw,size,at);
                if (previous != 0 && previous != item.seq + 1) incomplete = true;
                if (raw && size > 0 && (item.bytes == null || item.direction.equals("UNKNOWN"))) incomplete = true;
                previous = item.seq;
                if (item.bytes != null) budget -= item.bytes.length;
                items.add(item);
            }
            pageSize=items.size();
            newest=pageSize==0?0:items.getFirst().seq();
            oldest=pageSize==0?0:items.getLast().seq();
            if (raw && pageSize>0 && (clipped || before!=0)) {
                var flows=new LinkedHashSet<Long>();
                for (var item:items) {
                    if (item.flow()>0 && item.transport().equals("TCP") && item.bytes()!=null &&
                            !item.direction().equals("UNKNOWN")) flows.add(item.flow());
                }
                if (!flows.isEmpty()) {
                    var context=new Context(db,source,input,items,limited);
                    if(clipped) context.extend(flows,oldest,true);
                    if(before!=0) context.extend(flows,newest,false);
                    items.sort(Comparator.comparingLong(Item::seq).reversed());
                    incomplete|=context.unsafe;
                }
            }
            if (input != null) input.verify();
        }
        AutoProfiles profiles = AutoProfiles.read(db,source,project.id(),items);
        Collections.reverse(items);
        return new AutoWindow(List.copyOf(items),incomplete,clipped,profiles,oldest,newest,pageSize,Set.copyOf(limited));
    }

    /** Keep the snapshot and verified reference open while looking on either side of the page.
     * Passive captures have a (capture,flow,seq) index. Listener events have only a (session,seq)
     * key, so scan each adjacent slice once and filter by connection before loading bodies. */
    private static final class Context {
        private static final int RECORDS=4096, BYTES=4*BLOCK;
        private final Connection db;
        private final Source source;
        private final InspectionService.Bytes input;
        private final List<Item> items;
        private final Set<Long> limited;
        private boolean unsafe;
        private int budget,remaining;

        Context(Connection db,Source source,InspectionService.Bytes input,List<Item> items,Set<Long> limited){
            this.db=db;
            this.source=source;
            this.input=input;
            this.items=items;
            this.limited=limited;
        }

        void extend(Set<Long> flows,long bound,boolean earlier)throws SQLException,IOException {
            budget=BYTES;
            remaining=RECORDS;
            String field=source.capture()?"p.seq":"e.seq";
            String base=source.capture()?FRAMES+" AND p.flow=?":EVENTS;
            String sql=base+" AND "+field+(earlier?"<?":">?")+" ORDER BY "+field+(earlier?" DESC":" ASC")+" LIMIT ?";
            try(var q=db.prepareStatement(sql)) {
                q.setString(1,source.id());
                if (source.capture()) {
                    for(long flow:flows) {
                        if(earlier && flow>=bound) continue; // Flow ID is the first packet number.
                        q.setLong(2,flow);
                        q.setLong(3,bound);
                        q.setInt(4,remaining+1);
                        if(!read(q,flows,bound,earlier))limited.add(flow);
                    }
                } else {
                    q.setLong(2,bound);
                    q.setInt(3,remaining+1);
                    if(!read(q,flows,bound,earlier))limited.addAll(flows);
                }
            }
        }

        private boolean read(PreparedStatement q,Set<Long> flows,long previous,boolean earlier)
                throws SQLException,IOException {
            try(var r=q.executeQuery()) {
                while(r.next()) {
                    InspectionService.check(()->false);
                    if(remaining==0)return false;
                    remaining--;
                    if(!source.capture()) {
                        long seq=r.getLong("seq");
                        if(seq!=previous+(earlier?-1:1))unsafe=true;
                        previous=seq;
                        if(!flows.contains(r.getLong("flow")))continue;
                    }
                    int size=r.getInt("size");
                    if(size<0)throw new IOException("SIZE");
                    if(size>budget || size>BLOCK)return false;
                    Long at=r.getObject("at")==null?null:r.getLong("at");
                    var item=source.capture()?frame(r,input,size,at):event(r,true,size,at);
                    if(item.bytes()==null || item.direction().equals("UNKNOWN"))return false;
                    items.add(item);
                    budget-=size;
                }
                return true;
            }
        }
    }
}
