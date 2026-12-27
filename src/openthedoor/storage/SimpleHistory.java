package openthedoor.storage;

import java.util.List;
import java.util.Optional;
import openthedoor.storage.InspectionService.Source;

import static openthedoor.storage.Database.*;

/** Project-private, passive bookmarks. Counts describe the most recent bounded message window. */
public final class SimpleHistory {
    private final ProjectStore store;
    private final Project project;

    public SimpleHistory(ProjectStore store, Project project) {
        this.store = store;
        this.project = project;
    }

    /** Zero run denotes a standalone observation. Zero started asks save to use the source's timestamp. */
    public record Entry(String game, long run, Source source, long started, long count) {
        public Entry {
            if (source == null || run < 0 || count < 0 || count > AutoWindow.LIMIT
                    || started < 0 || started > 253402300799999L
                    || !source.id().matches(source.capture() ? "[1-9][0-9]{0,18}" : "[A-Za-z0-9_.-]{1,80}"))
                throw new IllegalArgumentException("Invalid observation bookmark");
            game = Project.checked(game, 512).replaceAll("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]", " ").strip();
            if (game.isEmpty()) game = "…";
        }
    }

    public void save(Entry entry) {
        store.write(project, db -> {
            var source = entry.source();
            String subject = source.capture() ? "simple.capture" : "simple.session";
            if (entry.run() != 0 && number(db, "SELECT count(*) FROM research_runs WHERE run=?", entry.run()) != 1)
                throw new IllegalArgumentException("Unknown analysis");
            long started = number(db, source.capture()
                    ? "SELECT coalesce((SELECT started FROM captures WHERE id=?),-1)"
                    : "SELECT coalesce((SELECT started_at FROM sessions WHERE id=? AND project_id=(SELECT id FROM projects)),-1)",
                    source.id());
            if (started < 0 || entry.started() != 0 && entry.started() != started)
                throw new IllegalArgumentException("Unknown observation");

            // Share the private GUIDE namespace, leaving the tutorial's v1 bookmark untouched.
            // Source type, id and actual start time identify this generation. Never reassign it to a new run.
            if (number(db, """
                    SELECT EXISTS(SELECT 1 FROM research_history WHERE kind='GUIDE' AND subject=?
                                  AND previous=? AND at=? AND ref<>?)
                    """, subject, source.id(), started, entry.run()) != 0)
                throw new IllegalArgumentException("Wrong analysis");
            int updated = execute(db, """
                    UPDATE research_history SET current=?
                    WHERE kind='GUIDE' AND subject=? AND previous=? AND at=? AND ref=?
                    """, Long.toString(entry.count()), subject, source.id(), started, entry.run());
            if (updated == 0) execute(db, """
                    INSERT INTO research_history(at,kind,ref,subject,previous,current,detail)
                    VALUES(?,'GUIDE',?,?,?,?,?)
                    """, started, entry.run(), subject, source.id(), Long.toString(entry.count()), entry.game());
            return null;
        });
    }

    /** No client file access, execution, capture startup or retained consent on reopen. */
    public List<Entry> list() {
        return store.query(project, db -> rows(db, """
                SELECT h.detail,h.ref,h.subject,h.previous,h.at,h.current
                FROM research_history h
                WHERE h.kind='GUIDE' AND h.subject IN ('simple.capture','simple.session')
                  AND length(CAST(h.detail AS BLOB)) BETWEEN 1 AND 2048
                  AND length(CAST(h.previous AS BLOB)) BETWEEN 1 AND 80
                  AND length(CAST(h.current AS BLOB)) BETWEEN 1 AND 19
                  AND (h.ref=0 OR EXISTS(SELECT 1 FROM research_runs r WHERE r.run=h.ref))
                  AND ((h.subject='simple.capture' AND EXISTS(
                          SELECT 1 FROM captures c WHERE c.id=h.previous AND c.started=h.at))
                    OR (h.subject='simple.session' AND EXISTS(
                          SELECT 1 FROM sessions s WHERE s.id=h.previous AND s.started_at=h.at
                          AND s.project_id=(SELECT id FROM projects))))
                ORDER BY h.at DESC,h.id DESC LIMIT 1000
                """, row -> {
            try {
                var source = new Source("simple.capture".equals(row.getString(3)), row.getString(4));
                return Optional.of(new Entry(row.getString(1), row.getLong(2), source,
                        row.getLong(5), Long.parseLong(row.getString(6))));
            } catch (IllegalArgumentException damaged) {
                // A malformed bookmark in a restored project cannot block valid observations.
                return Optional.<Entry>empty();
            }
        }).stream().flatMap(Optional::stream).toList());
    }
}
