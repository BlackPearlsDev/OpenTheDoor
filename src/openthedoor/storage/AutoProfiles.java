package openthedoor.storage;

import java.sql.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import openthedoor.inspection.auto.AutoDecode.Part;
import openthedoor.lab.LabService;
import openthedoor.lab.Protocol.*;
import openthedoor.storage.AutoWindow.Item;
import openthedoor.storage.InspectionService.Source;
import static openthedoor.storage.Database.*;

/** Explicit Lab associations, pinned revision and latest assessment from the same read snapshot. */
final class AutoProfiles {
    private final Map<Long,Profile> byFlow = new HashMap<>();
    private int attempts;

    static AutoProfiles read(Connection db, Source source, String projectId, List<Item> items) throws SQLException {
        var selected = new AutoProfiles();
        if (items.isEmpty()) return selected;
        String listener = source.capture() ? "" : one(db,
                "SELECT coalesce((SELECT listener FROM listener_sessions WHERE session_id=?),'')",
                rs -> rs.getString(1),source.id());
        String key = LabService.key(source);
        var bindings = new HashMap<String,Binding>();
        for (var b : rows(db,"SELECT * FROM lab_bindings LIMIT 1024",
                rs -> new Binding(rs.getString(1),rs.getString(2),rs.getString(3),rs.getInt(4)))) {
            bindings.put(b.scope()+"/"+b.target(),b);
        }
        if (bindings.isEmpty()) return selected;
        var fallback = bindings.getOrDefault("SESSION/"+key,
                bindings.getOrDefault("LISTENER/"+listener,bindings.get("PROJECT/"+projectId)));
        var resolved = new HashMap<String,Profile>();
        for (var event : items) {
            var b = bindings.getOrDefault("FLOW/"+key+"/"+event.flow(),fallback);
            if (b == null) continue;
            String id = b.profile()+"/"+b.version();
            if (!resolved.containsKey(id)) {
                if (resolved.size() >= 16) continue;
                try (var q=prepare(db,"""
                        SELECT v.* FROM lab_versions v JOIN lab_profiles p ON v.profile=p.id
                        WHERE v.profile=? AND v.version=? AND p.archived=0 AND
                        (SELECT decision FROM lab_reports WHERE profile=v.profile AND version=v.version
                         ORDER BY id DESC LIMIT 1)='VALIDATED_ON_CORPUS'""",b.profile(),b.version());
                     var r=q.executeQuery()) {
                    resolved.put(id,r.next() ? LabStore.read(r) : null);
                } catch (IllegalArgumentException corrupt) {
                    resolved.put(id,null);
                }
            }
            Profile p = resolved.get(id);
            if (p != null && (p.transport().equalsIgnoreCase("ANY") ||
                    p.transport().equalsIgnoreCase(event.transport()))) selected.byFlow.put(event.flow(),p);
        }
        return selected;
    }

    /** A validated profile is still conditional on this block being fully explained. */
    List<Part> decode(Item item,byte[] bytes,boolean complete,boolean sensitive) {
        var p = byFlow.get(item.flow());
        if (p == null || (!complete && p.framing().kind().equals("SINGLE")) || attempts++ >= 32)
            return List.of();
        long deadline = System.nanoTime()+50_000_000L;
        try {
            var trial = LabService.decode(p,"",item.reverse() ? "B" : "A",bytes,
                    complete ? "COMPLETE" : "PARTIAL",()->System.nanoTime()-deadline >= 0);
            if (!Set.of("SUCCESS","PARTIAL").contains(trial.status()) || trial.remaining()!=0 ||
                    trial.messages().size() > 128) return List.of();
            var parts = new ArrayList<Part>();
            for (var result : trial.messages()) {
                var decoded = result.decoded();
                if (!decoded.status().equals("SUCCESS") || decoded.remaining()!=0 || !decoded.issues().isEmpty())
                    return List.of();
                var content = new StringBuilder(decoded.message()).append(" · v").append(p.version());
                for (var field : decoded.fields()) {
                    if (!field.issue().isEmpty()) return List.of();
                    if (content.length() >= 16000) { content.append("\n…"); break; }
                    content.append('\n').append(field.path()).append(" [").append(field.type()).append("] = ");
                    // Field names are user-defined. A profile cannot reliably label private values.
                    if (sensitive) content.append(field.value(),0,Math.clamp(16384-content.length(),0,field.value().length()));
                    else content.append("•••");
                }
                parts.add(new Part(result.offset(),result.length(),"PROFILE","READABLE",
                        "v"+p.version()+" · "+decoded.fields().size(),content.toString(),"PROFILE"));
            }
            return List.copyOf(parts);
        } catch (CancellationException expired) {
            if (Thread.currentThread().isInterrupted()) throw expired;
            return List.of();
        } catch (IllegalArgumentException | IllegalStateException incompatible) {
            return List.of();
        }
    }
}
