package openthedoor.desktop;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.StringJoiner;
import openthedoor.discovery.Discovery.*;
import static openthedoor.desktop.DiscoveryPane.size;

record DiscoveryDetails(DiscoveryPane pane) {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
            .withZone(ZoneId.systemDefault());
    static String date(Long time) { return time == null ? "—" : DATE.format(Instant.ofEpochMilli(time)); }

    private String item(String label, Object value) { return pane.t(label) + "  " + value; }

    String describe(Summary entry, Progress p) {
        var lines = new StringJoiner("\n");
        if (entry != null) {
            lines.add(entry.name() + "   ·   " + entry.format() + "   ·   " + item("interfaces", entry.interfaces())
                    + "   ·   " + pane.t(entry.keepBytes() ? "copied" : p.source().equals("LIVE") ? "metadata" : "linked"));
            if (p.source().equals("FILE")) {
                lines.add(item("coverage", size(p.position()) + " / " + size(p.total())) + "   ·   "
                        + item("total", p.total() + " B"));
                lines.add("SHA-256   " + (entry.sha256().isBlank() ? "—" : entry.sha256()));
            }
            if (!entry.filter().isBlank()) lines.add(item("scope", entry.filter()));
            lines.add(item("period", date(entry.first()) + "  →  " + date(entry.last())) + "   ·   "
                    + item("warnings", entry.warnings()));
        }
        lines.add(item("observed", pane.metric(p.observed())) + "   ·   " + item("delivered", p.delivered())
                + "   ·   " + item("accepted", p.accepted()) + "   ·   " + item("stored", p.stored()));
        lines.add(item("truncated", p.truncated()) + "   ·   " + item("rejected", p.rejected()) + "   ·   "
                + item("incomplete", p.incomplete()) + "   ·   " + item("dropped", pane.metric(p.dropped())));
        lines.add(item("queue", p.queue()) + "   ·   " + item("pressure", p.pressure())
                + "   ·   " + item("pending", p.pending()) + "   ·   " + item("id", p.id()));
        lines.add(pane.t("accounting"));
        return lines.toString();
    }
}
