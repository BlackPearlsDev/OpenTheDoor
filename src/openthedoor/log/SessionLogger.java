package openthedoor.log;

import openthedoor.config.ServerConfig;
import openthedoor.detect.PacketTypeDetector;
import openthedoor.detect.PayloadFormatter;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * One bounded writer per listener. The network path never waits for disk space.
 * Byte arrays passed to the logger must be owned snapshots of the read.
 */
public final class SessionLogger implements AutoCloseable {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");
    private final Path sessionDir;
    private final int previewLimit;
    private final AtomicLong events = new AtomicLong();
    private final AtomicLong bytes = new AtomicLong();
    private final AtomicLong dropped = new AtomicLong();
    private final Semaphore capacity = new Semaphore(32 * 1024 * 1024);
    private final ThreadPoolExecutor writer = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(256), Thread.ofPlatform().daemon().name("openthedoor-log").factory());

    public SessionLogger(ServerConfig config, String name) {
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

    public long events() { return events.get(); }
    public long bytes() { return bytes.get(); }
    public long droppedEvents() { return dropped.get(); }
    public boolean recording() { return sessionDir != null; }

    public void logPacket(TrafficDirection direction, Object source, Object destination, byte[] read) {
        submit(direction, source, destination, read, read.length, null);
    }

    /** HTTP counts body bytes. The dump contains reconstructed headers and is absent unless recording. */
    public void logHttp(TrafficDirection direction, Object source, Object destination,
                        byte[] dump, int bodySize, String kind) {
        submit(direction, source, destination, dump, bodySize, kind);
    }

    private void submit(TrafficDirection direction, Object source, Object destination,
                        byte[] data, int size, String httpKind) {
        long id = events.incrementAndGet();
        bytes.addAndGet(size);
        Instant time = Instant.now();
        int weight = data == null ? 0 : data.length;
        if (!capacity.tryAcquire(weight)) {
            lost("queue byte limit");
            return;
        }
        try {
            writer.execute(() -> {
                try {
                    String kind = httpKind != null ? httpKind
                            : "TCP read, hypothesis " + PacketTypeDetector.detectName(data);
                    System.out.println("[" + direction + "] " + kind + " (" + size + " bytes)");
                    if (recording()) write(id, time, direction, source, destination, data, kind, size);
                } catch (IOException | RuntimeException e) {
                    lost(e.getClass().getSimpleName());
                } finally {
                    capacity.release(weight);
                }
            });
        } catch (RejectedExecutionException full) {
            capacity.release(weight);
            lost("queue full or closed");
        }
    }

    private void lost(String reason) {
        long count = dropped.incrementAndGet();
        // Warn immediately and then at powers of two to avoid saturating the console.
        if (Long.bitCount(count) == 1) {
            System.err.println("[LOG] Incomplete events: " + count + " (" + reason + ")");
        }
    }

    private void write(long id, Instant time, TrafficDirection direction, Object source, Object destination,
                       byte[] data, String kind, int size) throws IOException {
        String base = String.format(Locale.ROOT, "%04d-%s", id, direction.name().toLowerCase(Locale.ROOT));
        String metadata = "- Timestamp: " + time + "\n- Direction: " + direction
                + "\n- Source: " + source + "\n- Destination: " + destination
                + "\n- Data: " + size + " bytes\n- Type: " + kind + "\n\n";
        Files.write(sessionDir.resolve(base + ".bin"), data, StandardOpenOption.CREATE_NEW);
        Files.writeString(sessionDir.resolve(base + ".txt"), metadata
                + "[ASCII / TEXT]\n" + PayloadFormatter.printableAscii(data, previewLimit)
                + "\n\n[HEX]\n" + PayloadFormatter.hex(data, previewLimit), StandardOpenOption.CREATE_NEW);
        Files.writeString(sessionDir.resolve("summary.md"), "## Event " + id + "\n\n" + metadata,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    @Override
    public void close() {
        writer.shutdown();
        boolean interrupted = false;
        while (!writer.isTerminated()) {
            try {
                if (!writer.awaitTermination(10, TimeUnit.SECONDS)) {
                    System.err.println("[LOG] Still draining queued events...");
                }
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
        if (dropped.get() > 0) System.err.println("[LOG] Total incomplete events: " + dropped.get());
    }
}
