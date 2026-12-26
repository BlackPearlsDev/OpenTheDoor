package openthedoor.log;

import openthedoor.config.ServerConfig;
import openthedoor.detect.PayloadFormatter;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/** Traditional CLI output. A console acknowledgement is not proof of durable storage. */
final class CompatibilitySession implements SessionSink {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");
    private final Path sessionDir;
    private final int previewLimit;

    CompatibilitySession(ServerConfig config, String name) {
        previewLimit = config.getMaxPrintableBytes();
        if (!config.isSavePackets()) {
            sessionDir = null;
            return;
        }
        try {
            Path root = Files.createDirectories(Path.of(config.getLogDir()));
            sessionDir = Files.createTempDirectory(root, name + "-" + STAMP.format(LocalDateTime.now()) + "-");
            System.out.println("[LOG] Raw data recording enabled. Files may contain secrets: " + sessionDir);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create session directory", e);
        }
    }

    @Override
    public void append(List<CaptureEntry> batch) throws IOException {
        var lines = new StringBuilder();
        for (var entry : batch) {
            if (!entry.data()) continue;
            String kind = entry.kind();
            if (sessionDir != null) write(entry, kind);
            lines.append('[').append(entry.direction()).append("] ").append(kind)
                    .append(" (").append(entry.size()).append(" bytes)").append(System.lineSeparator());
        }
        if (!lines.isEmpty()) {
            System.out.print(lines);
            if (System.out.checkError()) throw new IOException("Console output unavailable");
        }
    }

    private void write(CaptureEntry event, String kind) throws IOException {
        String base = String.format(Locale.ROOT, "%04d-%s", event.seq(), event.direction().name().toLowerCase(Locale.ROOT));
        String metadata = "- Timestamp: " + Instant.ofEpochMilli(event.at()) + "\n- Direction: " + event.direction()
                + "\n- Source: " + event.source() + "\n- Destination: " + event.destination()
                + "\n- Data: " + event.size() + " bytes\n- Type: " + kind + "\n\n";
        byte[] data = event.snapshot();
        Files.write(sessionDir.resolve(base + ".bin"), data, StandardOpenOption.CREATE_NEW);
        Files.writeString(sessionDir.resolve(base + ".txt"), metadata
                + "[ASCII / TEXT]\n" + PayloadFormatter.printableAscii(data, previewLimit)
                + "\n\n[HEX]\n" + PayloadFormatter.hex(data, previewLimit), StandardOpenOption.CREATE_NEW);
        Files.writeString(sessionDir.resolve("summary.md"), "## Event " + event.seq() + "\n\n" + metadata,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }
}
