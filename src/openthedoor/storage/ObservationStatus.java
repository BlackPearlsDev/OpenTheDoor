package openthedoor.storage;

import java.sql.*;
import java.util.*;
import openthedoor.discovery.CaptureService;
import openthedoor.discovery.Discovery.Progress;
import openthedoor.network.NetworkService;
import static openthedoor.storage.Database.*;

/** Project-local dashboard. Only committed metadata can become a link to the inspector. */
public record ObservationStatus(String id, String listenerId, String source, String state,
        boolean active, long elapsed, long flows, long packets, long bytes, long destinations,
        Long last, long saved, long pending, Long dropped, String issue, List<Event> recent) {
    public record Event(long seq, long flow, Long time, String destination, String transport,
                        String protocol, long bytes) {}
    public enum Diagnosis { FAILED, WAITING, EMPTY, RECEIVING, SAVING }

    public ObservationStatus {
        recent = List.copyOf(recent);
    }

    public Diagnosis diagnosis() {
        if (Set.of("ERROR", "FAILED", "INTERRUPTED").contains(state)) return Diagnosis.FAILED;
        if ("ANDROID".equals(source) && "PARTIAL".equals(state) && issue.startsWith("ANDROID_"))
            return Diagnosis.FAILED;
        if (pending > 0 || state.equals("SAVING") || state.equals("STOPPING")) return Diagnosis.SAVING;
        if (!recent.isEmpty()) return Diagnosis.RECEIVING;
        return active ? Diagnosis.WAITING : Diagnosis.EMPTY;
    }

    private static String destination(String host, int port) {
        if (host == null || host.isBlank()) return "";
        if (port < 0) return host;
        return (host.contains(":") ? "[" + host + "]" : host) + ":" + port;
    }

    private static Event event(ResultSet row) throws SQLException {
        return new Event(row.getLong(1), row.getLong(2), row.getObject(3) == null ? null : row.getLong(3),
                destination(row.getString(4), row.getInt(5)), row.getString(6), row.getString(7), row.getLong(8));
    }

    // Local receive counts are fragments/messages, not IP packets. Do not count a sent response
    // as another client message. The writer's saved/pending counters cover both directions.
    private static List<Event> incoming(Connection db, String id) throws SQLException {
        return rows(db, """
                SELECT e.seq,e.connection_id,e.at,l.host,l.port,l.transport,coalesce(d.format,''),e.size
                FROM network_events e JOIN listener_sessions l ON l.session_id=e.session_id
                LEFT JOIN event_details d ON d.session_id=e.session_id AND d.seq=e.seq
                WHERE e.session_id=? AND e.direction IN ('CLIENT_TO_SERVER','HTTP_REQUEST')
                ORDER BY e.seq DESC LIMIT 25""", ObservationStatus::event, id);
    }

    private static Long latest(List<Event> events) {
        return events.isEmpty() ? null : events.getFirst().time();
    }

    private static String issue(String error, long rejected, long incomplete) {
        if (error != null && !error.isBlank()) return error;
        return rejected > 0 || incomplete > 0 ? "INCOMPLETE" : "";
    }

    public static ObservationStatus local(NetworkService service, String listenerId) {
        var view = service.listener(listenerId);
        var stats = view.stats();
        boolean active = switch (view.state()) {
            case STARTING, RUNNING, STOPPING -> true;
            default -> false;
        };
        long end = System.currentTimeMillis();
        List<Event> events = List.of();
        if (!view.session().isEmpty() && (!active || stats.recorded() > 0)) {
            try (var db = ProjectStore.connectExisting(service.project())) {
                if (!active) end = new Sessions(service.project()).get(db, view.session()).ended();
                events = incoming(db, view.session());
            } catch (SQLException ex) {
                throw new IllegalStateException("STORAGE", ex);
            }
        }
        return new ObservationStatus(view.session(), listenerId, "LOCAL", view.state().name(), active,
                view.started() == 0 ? 0 : Math.max(0, end - view.started()), stats.connections(),
                view.received(), view.bytesIn(), events.isEmpty() ? 0 : 1, latest(events),
                stats.recorded(), stats.pending(), null, issue(view.error(), stats.rejected(), stats.incomplete()), events);
    }

    /** Reopen exactly one existing generation, even if its port or listener was reused. */
    public static ObservationStatus session(NetworkService service, String sessionId) {
        try (var db = ProjectStore.connectExisting(service.project())) {
            var summary = new Sessions(service.project()).get(db, sessionId);
            var listener = one(db, "SELECT listener FROM listener_sessions WHERE session_id=?",
                    row -> row.getString(1), sessionId);
            var events = incoming(db, sessionId);
            var counts = one(db, """
                    SELECT count(*),coalesce(sum(size),0) FROM network_events
                    WHERE session_id=? AND direction IN ('CLIENT_TO_SERVER','HTTP_REQUEST')""",
                    row -> new long[]{row.getLong(1), row.getLong(2)}, sessionId);
            return new ObservationStatus(sessionId, listener, "LOCAL", summary.status(), false,
                    Math.max(0, summary.ended() - summary.started()), summary.connections(), counts[0], counts[1],
                    events.isEmpty() ? 0 : 1, latest(events), summary.recorded(), 0, null,
                    issue(summary.error(), summary.rejected(), summary.incomplete()), events);
        } catch (SQLException ex) {
            throw new IllegalStateException("STORAGE", ex);
        }
    }

    public static ObservationStatus capture(CaptureService service, CaptureJob job) {
        if (job.data != service.data()) throw new IllegalArgumentException("SOURCE");
        var progress = job.progress();
        // The producer thread exists before Npcap activates the interface and installs the filter.
        // The provider announces its format only after both operations succeeded.
        String state = progress.source().equals("LIVE") && progress.state().equals("RUNNING")
                && job.format.isEmpty() ? "STARTING" : progress.state();
        return snapshot(service.data(), progress, job.last, state);
    }

    public static ObservationStatus stored(CaptureService service, long captureId) {
        return stored(service, Long.toString(captureId));
    }

    public static ObservationStatus stored(CaptureService service, String captureId) {
        var summary = service.data().summary(captureId);
        return snapshot(service.data(), summary.progress(), summary.last(), summary.progress().state());
    }

    private static ObservationStatus snapshot(DiscoveryStore data, Progress p, Long last, String state) {
        List<Event> events = p.stored() == 0 ? List.of() : data.store.query(data.project, db -> rows(db, """
                SELECT seq,flow,at,dst,dport,transport,app,size FROM capture_packets
                WHERE capture=? AND seq<=? ORDER BY seq DESC LIMIT 25""",
                ObservationStatus::event, p.id(), p.stored()));
        return new ObservationStatus(p.id(), "", p.source(), state, p.active(), p.elapsed(),
                p.flows(), p.delivered(), p.bytes(), p.destinations(), last, p.stored(), p.pending(),
                p.dropped(), issue(p.issue(), p.rejected(), p.incomplete()), events);
    }

    /** Bounded historical hints from real project sources. No DNS queries or demo flows. */
    public record Contact(String host, String domain, int port, String transport) {}
    /** Current observation only, even when its project also holds earlier or synthetic sessions. */
    public static List<Contact> contacts(CaptureService service, String id) {
        var data=service.data();
        return data.store.query(data.project,db->rows(db, """
                SELECT dst,domain,dport,transport FROM capture_flows
                WHERE capture=? AND dport>0 ORDER BY id DESC LIMIT 256""",
                r->new Contact(r.getString(1),r.getString(2),r.getInt(3),r.getString(4)),id));
    }

    public static List<Contact> contacts(CaptureService service) {
        var data = service.data();
        return data.store.query(data.project, db -> rows(db, """
                SELECT f.dst,f.domain,f.dport,f.transport FROM
                    (SELECT id FROM captures WHERE source IN ('FILE','LIVE','ANDROID') AND stored>0
                     AND state IN ('COMPLETE','PARTIAL','LIMIT') ORDER BY started DESC LIMIT 16) history
                CROSS JOIN capture_flows f ON f.capture=history.id
                WHERE f.dport>0 LIMIT 4096""",
                row -> new Contact(row.getString(1), row.getString(2), row.getInt(3), row.getString(4))));
    }
}
