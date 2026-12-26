package openthedoor.core;

import openthedoor.scan.ScanResult;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Offline walkthrough that exercises the real scanner. All hosts are illustrative. */
public final class SampleArchive {
    private SampleArchive() {}

    public static ScanResult analyze() throws IOException {
        var file=create();
        try { return Workbench.analyze(file); }
        finally { Files.deleteIfExists(file); }
    }

    /** Caller owns this generated file, which must be removed after the scan. */
    public static java.nio.file.Path create() throws IOException {
        var file = Files.createTempFile("openthedoor-sample-", ".zip");
        try {
            try (var zip = new ZipOutputStream(Files.newOutputStream(file))) {
                entry(zip, "assets/config.json", """
                        {"api":"https://api.example.org/v1/config.json","socket":"wss://play.example.org/session"}
                        """);
                entry(zip, "resources/servers.txt", "backup.example.net\nhttp://localhost:8080/default.json\n");
            }
            return file;
        } catch (IOException e) {
            Files.deleteIfExists(file);
            throw e;
        }
    }

    private static void entry(ZipOutputStream zip, String name, String text) throws IOException {
        var entry = new ZipEntry(name);
        entry.setTime(1_700_000_000_000L);
        zip.putNextEntry(entry);
        zip.write(text.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
