package openthedoor.storage;

import java.nio.file.Path;
import java.util.List;
import openthedoor.network.ListenerConfig;
import openthedoor.network.NetworkService;
import openthedoor.network.Transport;
import openthedoor.scan.Analysis;
import openthedoor.storage.InspectionService.Source;
import openthedoor.storage.SimpleHistory.Entry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class SimpleHistoryTest {
    @TempDir Path temp;

    @Test void privateAssociationSurvivesReopeningAndRestoreWithoutRebindingToAnotherRun() throws Exception {
        String id;
        List<Entry> expected;
        try (var store = new ProjectStore(temp.resolve("workspace"))) {
            var project = store.create("Test", "");
            id = project.id();
            var history = new SimpleHistory(store, project);
            var research = new Research(store, project);
            var first = research.analyze(null, Analysis.Options.DEFAULT, x -> {}).id();
            var second = research.analyze(null, Analysis.Options.DEFAULT, x -> {}).id();
            var inspector = new InspectionService(store, project);
            var a = inspector.demo();
            var b = inspector.demo();
            var guide = new GuidedInvestigation(store, project);
            var bookmark = guide.save(5, null, first, true, "", a.id(), "TEST");
            history.save(new Entry("First", first, a, 0, 0));
            history.save(new Entry("Second", second, b, 0, 5));
            history.save(new Entry("First", first, a, 0, 7));
            expected = history.list();
            assertEquals(2, expected.size());
            assertEquals(second, expected.getFirst().run());
            assertEquals(b, expected.getFirst().source());
            assertEquals("First", expected.getLast().game());
            assertEquals(7, expected.getLast().count());
            assertEquals(bookmark, guide.load());
            assertTrue(new Inquiries(store, project).history(0).stream().noneMatch(r -> r.kind().equals("GUIDE")));
            assertThrows(IllegalArgumentException.class, () -> history.save(new Entry("Wrong", second, a, 0, 1)));
            assertThrows(IllegalArgumentException.class, () -> history.save(new Entry("Wrong", first, a, 1, 1)));
            assertThrows(IllegalArgumentException.class, () -> history.save(new Entry("Wrong", 200, a, 0, 1)));
            var other = new SimpleHistory(store, store.create("Other", ""));
            assertThrows(IllegalArgumentException.class, () -> other.save(new Entry("First", 0, a, 0, 1)));
            assertTrue(other.list().isEmpty());
            var file = temp.resolve("private.sqlite");
            store.backup(project, file);
            assertEquals(expected, new SimpleHistory(store, store.restore(file, "Copy")).list());
        }
        try (var store = new ProjectStore(temp.resolve("workspace"))) {
            var project = store.open(id);
            var history = new SimpleHistory(store, project);
            assertEquals(expected, history.list());
            new DiscoveryStore(store, project).delete(expected.getFirst().source().id());
            assertEquals(List.of(expected.getLast()), history.list());
            assertTrue(store.integrity(project));
        }
    }

    @Test void repeatedLocalTrialsHaveIndependentGenerationIdsAndInvalidRowsStayHidden() throws Exception {
        try (var store = new ProjectStore(temp.resolve("workspace"))) {
            var project = store.create("Test", "");
            var history = new SimpleHistory(store, project);
            var config = ListenerConfig.local(Transport.TCP, 0);
            try (var network = new NetworkService(store, project)) {
                network.save(config);
                for (int i = 0; i < 2; i++) {
                    network.start(config.id(), false, new char[0]);
                    var source = new Source(false, network.listener(config.id()).session());
                    history.save(new Entry("Local", 0, source, 0, 0));
                    network.stop(config.id());
                }
            }
            var recent = history.list();
            assertEquals(2, recent.size());
            assertNotEquals(recent.getFirst().source(), recent.getLast().source());
            store.write(project, db -> Database.execute(db, """
                    UPDATE research_history SET current='corrupt' WHERE kind='GUIDE' AND previous=?
                    """, recent.getFirst().source().id()));
            assertEquals(List.of(recent.getLast()), history.list());
            new Sessions(project).delete(recent.getLast().source().id());
            assertTrue(history.list().isEmpty());
        }
    }
}
