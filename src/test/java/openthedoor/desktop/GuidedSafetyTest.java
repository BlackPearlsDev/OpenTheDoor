package openthedoor.desktop;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import openthedoor.scan.Analysis;
import openthedoor.storage.GuidedInvestigation;
import openthedoor.storage.Project;
import openthedoor.storage.ProjectStore;
import openthedoor.storage.Research;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Storage contracts used by the desktop guide. No JavaFX toolkit or network required. */
final class GuidedSafetyTest {
    @TempDir Path home;

    @Test void rejectedSaveAndAttemptKeepTheLastUsableStep() throws Exception {
        try (var store = new ProjectStore(home.resolve("workspace"))) {
            var project = store.create("Synthetic", "");
            var guide = new GuidedInvestigation(store, project);
            var client = Files.writeString(home.resolve("client.ini"), "game=lab");
            guide.save(2, client, 0, false, "", "", "");
            var initial = guide.attempt("IMPORT", "READY");
            // Fault injection, only on this disposable database. Simulate a project over quota.
            quota(store, project, 1);
            try {
                assertThrows(IllegalStateException.class, () -> guide.save(1, null, 0, false, "", "", ""));
                assertThrows(IllegalStateException.class, () -> guide.attempt("ANALYZE", "OK"));
            } finally {
                quota(store, project, project.quotaBytes());
            }
            assertEquals(initial, guide.load());
            assertTrue(store.integrity(project));
        }
    }

    private static void quota(ProjectStore store, Project project, long bytes) throws Exception {
        try (var db = store.connect(project);
             var sql = db.prepareStatement("UPDATE projects SET quota_bytes=? WHERE id=?")) {
            sql.setLong(1, bytes);
            sql.setString(2, project.id());
            assertEquals(1, sql.executeUpdate());
        }
    }

    @Test void bookmarkRejectsAnUnrelatedClientAndUnresolvedPaths() throws Exception {
        try (var store = new ProjectStore(home.resolve("workspace"))) {
            var project = store.create("Synthetic", "");
            var guide = new GuidedInvestigation(store, project);
            var client = Files.writeString(home.resolve("client.ini"), "game=first");
            var other = Files.writeString(home.resolve("other.ini"), "game=second");
            var run = new Research(store, project).analyze(client, Analysis.Options.DEFAULT, n -> {});
            var initial = guide.save(3, client, run.id(), false, "", "", "");
            assertThrows(IllegalArgumentException.class, () -> guide.save(3, other, run.id(), false, "", "", ""));
            for (var path : List.of(Path.of("client.ini"), home.resolve("sub/../client.ini")))
                assertThrows(IllegalArgumentException.class,
                        () -> new GuidedInvestigation.State(2, path, 0, false, "", "", "", List.of()));
            assertEquals(initial, guide.load());
            assertEquals(client, guide.load().file());
        }
    }
}
