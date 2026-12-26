import openthedoor.config.ServerConfig;
import openthedoor.log.SessionLogger;
import openthedoor.log.TrafficDirection;
import openthedoor.scan.ApkScanner;

import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Standalone synthetic workload. Run after building with a small JVM heap. */
public class LoadCheck {
    public static void main(String[] args) throws Exception {
        var file = Files.createTempFile("openthedoor-load-", ".zip");
        try {
            var marker = "wss://last.example.org/sample";
            try (var zip = new ZipOutputStream(Files.newOutputStream(file))) {
                zip.putNextEntry(new ZipEntry("large.dat"));
                byte[] block = new byte[65536];
                for (int i = 0; i < 2048; i++) zip.write(block);
                zip.write(marker.getBytes(StandardCharsets.US_ASCII));
                zip.closeEntry();
            }
            long start = System.nanoTime();
            var result = new ApkScanner(file.toString()).scan();
            long duration = (System.nanoTime() - start) / 1_000_000;
            if (result.expandedBytes() != (128L << 20) + marker.length() || !result.urls().contains(marker)) {
                throw new AssertionError("Missing data at end of entry");
            }
            System.out.printf("PASS | %d expanded bytes and final URL, %d ms, heap limit %d%n",
                    result.expandedBytes(), duration, Runtime.getRuntime().maxMemory());
        } finally {
            Files.deleteIfExists(file);
        }

        final int count = 100_000;
        PrintStream console = System.out;
        class Lines extends OutputStream {
            long lines;
            @Override public void write(int b) { if (b == '\n') lines++; }
        }
        var lines = new Lines();
        var logger = new SessionLogger(new ServerConfig(), "synthetic");
        long start = System.nanoTime();
        try (var sink = new PrintStream(lines, true, StandardCharsets.UTF_8); logger) {
            System.setOut(sink);
            for (int i = 0; i < count; i++) {
                logger.logPacket(TrafficDirection.CLIENT_TO_LISTENER, "local", "local", new byte[128]);
            }
        } finally {
            System.setOut(console);
        }
        if (logger.events() != count || logger.bytes() != 128L * count ||
                logger.droppedEvents() + lines.lines != count) throw new AssertionError("Unaccounted events");
        System.out.printf("PASS | %d submitted, %d logged, %d incomplete, %d ms%n",
                count, lines.lines, logger.droppedEvents(), (System.nanoTime() - start) / 1_000_000);
    }
}
