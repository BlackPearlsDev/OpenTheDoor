package openthedoor.storage;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.ZipFile;
import openthedoor.scan.Analysis;
import openthedoor.storage.AutoMessages.Row;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class SimpleExportTest {
    @TempDir Path temp;
    private static final String SECRET = "PRIVATE_FIXTURE";
    private static final String SHA = "f".repeat(64);
    private static final String DEST = "192.0.2.122:4321";
    private static final String ID = "9482371945";

    private static Analysis fixture() {
        var artifact = new Analysis.Artifact(SECRET, "APK", SECRET, SECRET, SECRET, 8, 7, SHA, SECRET, SECRET, false);
        var fact = new Analysis.Fact("ENGINE", "Unity", SECRET, SECRET, 15, 2, "ASCII", SECRET, "LIKELY");
        var address = new Analysis.Fact("ENDPOINT", "URL", DEST, SECRET, 20, 2, SECRET, SECRET, SECRET);
        var role = new Analysis.Endpoint(DEST, SECRET, 4321, "TCP", "BACKEND", "LOW", SECRET, "POSSIBLE");
        return new Analysis(SHA, "APK", 1, 200, 1, true, List.of(artifact), List.of(fact, address), List.of(role));
    }

    private static Map<String,String> read(Path file) throws IOException {
        Map<String,String> contents = new HashMap<>();
        try (var zip = new ZipFile(file.toFile())) {
            for (var entry : zip.stream().toList()) try (var in = zip.getInputStream(entry)) {
                var body = new String(in.readAllBytes(), UTF_8);
                for (String marker : List.of(SECRET, SHA, DEST, ID))
                    assertFalse((entry.getName() + body).contains(marker), entry.getName());
                if (entry.getName().endsWith(".json")) JsonParser.parseString(body);
                contents.put(entry.getName(), body);
            }
        }
        return contents;
    }

    private static Row message() {
        long id = Long.parseLong(ID);
        return new Row(id, id, id, "FORWARD", DEST, "HTTP → GZIP → JSON", "READABLE", 120,
                SECRET, SECRET, "COMPRESSED");
    }

    @Test void defaultIsAggregateAndExplicitSelectionWithholdsPrivateTextAndRotatesAliases() throws Exception {
        var first = message();
        var second = new Row(2, 1, 100L, SECRET, SECRET, "JSON → " + SECRET, SECRET, 18, SECRET, SECRET, SECRET);
        var window = List.of(first, second);
        var archive = temp.resolve("default.zip");
        SimpleExport.write(archive, fixture(), window, List.of(), true);
        var data = read(archive);
        assertTrue(JsonParser.parseString(data.get("MANIFEST.json")).getAsJsonObject().get("demo").getAsBoolean());
        assertTrue(data.get("EVIDENCE_AND_HYPOTHESES.json").contains("Unity"));
        assertTrue(data.get("EVIDENCE_AND_HYPOTHESES.json").contains("BACKEND"));
        assertTrue(data.get("DECODING.json").contains("HTTP → GZIP → JSON"));
        assertTrue(data.get("DECODING.json").contains("UNKNOWN"));
        assertFalse(data.containsKey("SELECTED_SUMMARIES.json"));
        var files = new ArrayList<String>();
        for (int i = 0; i < 2; i++) {
            var file = temp.resolve("selected" + i + ".zip");
            SimpleExport.write(file, null, window, List.of(first));
            var selected = read(file);
            var summaries = selected.get("SELECTED_SUMMARIES.json");
            files.add(summaries);
            var items = JsonParser.parseString(summaries).getAsJsonArray();
            assertEquals(1, items.size());
            assertEquals(120, items.get(0).getAsJsonObject().get("bytes").getAsInt());
            var alias = items.get(0).getAsJsonObject().get("destination").getAsString();
            assertTrue(alias.startsWith("destination-"));
            assertTrue(selected.get("NETWORK.json").contains(alias));
        }
        assertNotEquals(files.getFirst(), files.getLast());
    }

    @Test void staleSelectionWrongSuffixAndExistingFileAreRejectedWithoutPartialArchive() throws Exception {
        var target = temp.resolve("new.zip");
        var window = List.of(message());
        assertThrows(IllegalArgumentException.class, () -> SimpleExport.write(target, null, window, List.of(message())));
        assertThrows(IllegalArgumentException.class, () -> SimpleExport.write(target, null,
                Collections.nCopies(513, window.getFirst()), List.of()));
        assertThrows(IOException.class, () -> SimpleExport.write(temp.resolve("wrong.exe"), null, window, List.of()));
        Files.writeString(target, "original");
        assertThrows(IOException.class, () -> SimpleExport.write(target, null, window, List.of()));
        assertEquals("original", Files.readString(target));
        try (var files = Files.list(temp)) { assertEquals(List.of(target), files.toList()); }
    }
}
