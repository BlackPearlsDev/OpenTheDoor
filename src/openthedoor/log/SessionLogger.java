package openthedoor.log;

import openthedoor.capture.CaptureStats;
import openthedoor.config.ServerConfig;

import java.io.IOException;
import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.UUID;

/**
 * One bounded batch writer per session. Acknowledgements follow commit, never enqueue.
 * The queue monitor protects admission, sequence assignment and counter snapshots only.
 */
public final class SessionLogger implements AutoCloseable {
    private static final int MAX_BATCH = 512;
    private static final int BATCH_BYTES = 2 * 1024 * 1024;
    private static final int LIFECYCLE_RESERVE = 256;
    private final String id = UUID.randomUUID().toString();
    private final int maxEvents, maxBytes, batchLimit;
    private final boolean recording, managed;
    private final ArrayDeque<CaptureEntry> queue = new ArrayDeque<>();
    private final SessionSink sink;
    private final Thread writer;

    private long received, recorded, incomplete, rejected, bytes, recordedBytes, pendingBytes;
    private long activeConnections, connections, pauses;
    private int slots;
    private String error = "";
    private boolean closing, saturated;
    private long sampledAt = System.nanoTime(), lastReceived, lastRecorded;
    private double incomingRate, writeRate;

    public SessionLogger(ServerConfig config, String name) {
        this(config, name, 8192, 32 * 1024 * 1024);
    }

    public SessionLogger(ServerConfig config, String name, int maxEvents, int maxBytes) {
        if (maxEvents <= 0 || maxBytes <= 0) throw new IllegalArgumentException("Invalid capture limits");
        this.maxEvents = maxEvents;
        this.maxBytes = maxBytes;
        recording = config.isSavePackets();
        managed = config.getCapture() != null;
        batchLimit = !managed && recording ? 1 : MAX_BATCH;
        try {
            sink = managed ? new SqliteSession(config.getCapture(), id, name, recording)
                    : new CompatibilitySession(config, name);
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot initialize capture database", e);
        }
        writer = Thread.ofPlatform().name("openthedoor-log").start(this::drain);
    }

    public String sessionId() { return id; }
    public synchronized long events() { return received; }
    public synchronized long bytes() { return bytes; }
    public synchronized long droppedEvents() { return incomplete + rejected; }
    public synchronized boolean saturated() { return saturated; }
    public boolean recording() { return recording; }
    public boolean managed() { return managed; }
    public synchronized void bindFailed() { if (managed) fail("BIND"); }

    public synchronized CaptureStats stats() {
        long now = System.nanoTime();
        long elapsed = now - sampledAt;
        if (elapsed >= 250_000_000L) {
            incomingRate = (received - lastReceived) * 1e9 / elapsed;
            writeRate = (recorded - lastRecorded) * 1e9 / elapsed;
            lastReceived = received;
            lastRecorded = recorded;
            sampledAt = now;
        }
        return new CaptureStats(received, recorded, received - recorded - incomplete - rejected, incomplete, rejected,
                bytes, recordedBytes, pendingBytes, activeConnections, connections, pauses,
                incomingRate, writeRate, saturated, error);
    }

    /** Direct producers can wait for capacity. The Netty handlers use tryLogPacket instead. */
    public void logPacket(TrafficDirection direction, Object source, Object destination, byte[] read) {
        submit(0, direction, source, destination, read, read.length, null, true);
    }

    /** Nonblocking. Ownership of an accepted read snapshot passes to the writer. */
    public boolean tryLogPacket(long connection, TrafficDirection direction, Object source, Object destination, byte[] read) {
        return submit(connection, direction, source, destination, read, read.length, null, false);
    }

    public void logHttp(TrafficDirection direction, Object source, Object destination,
                        byte[] dump, int bodySize, String kind) {
        logHttp(0, direction, source, destination, dump, bodySize, kind);
    }

    public void logHttp(long connection, TrafficDirection direction, Object source, Object destination,
                        byte[] dump, int bodySize, String kind) {
        submit(connection, direction, source, destination, dump, bodySize, kind, false);
    }

    private synchronized boolean submit(long connection, TrafficDirection direction, Object source, Object destination,
                                        byte[] data, int size, String label, boolean waitForCapacity) {
        int weight = data == null ? 0 : data.length;
        boolean interrupted = false;
        while (waitForCapacity && weight <= maxBytes && !closing && error.isEmpty()
                && (slots >= maxEvents || pendingBytes + weight > maxBytes)) {
            try {
                wait();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                interrupted = true;
                break;
            }
        }
        long sequence = ++received;
        bytes += size;
        if (closing || interrupted || !error.isEmpty() || slots >= maxEvents || pendingBytes + weight > maxBytes) {
            rejected++;
            if (Long.bitCount(rejected) == 1) {
                System.err.println("[LOG] Rejected events: " + rejected + " (capacity, stop or storage failure)");
            }
            return false;
        }
        queue.addLast(new CaptureEntry(sequence, connection, System.currentTimeMillis(), direction,
                source, destination, waitForCapacity ? data.clone() : data, size, label));
        slots++;
        pendingBytes += weight;
        pressure();
        if (queue.size() == 1) notifyAll();
        return true;
    }

    public synchronized long openConnection() {
        activeConnections++;
        lifecycle(++connections, true);
        return connections;
    }

    public synchronized void closeConnection(long connection) {
        activeConnections--;
        lifecycle(connection, false);
    }

    private void lifecycle(long connection, boolean open) {
        if (!managed || !error.isEmpty()) return;
        if (closing || slots >= (long) maxEvents + LIFECYCLE_RESERVE) {
            fail("CONNECTION_LIMIT");
            return;
        }
        queue.addLast(CaptureEntry.lifecycle(connection, open));
        slots++;
        pressure();
        if (queue.size() == 1) notifyAll();
    }

    private void pressure() {
        if (!saturated && (4L * slots >= 3L * maxEvents || 4L * pendingBytes >= 3L * maxBytes)) {
            saturated = true;
            pauses++;
        } else if (saturated && 2L * slots <= maxEvents && 2L * pendingBytes <= maxBytes) {
            saturated = false;
        }
    }

    private synchronized boolean takeBatch(ArrayList<CaptureEntry> batch) {
        while (queue.isEmpty() && !closing) {
            try {
                wait();
            } catch (InterruptedException e) {
                fail("INTERRUPTED");
                closing = true;
            }
        }
        int weight = 0;
        while (!queue.isEmpty() && batch.size() < batchLimit && weight < BATCH_BYTES) {
            CaptureEntry event = queue.removeFirst();
            batch.add(event);
            weight += event.weight();
        }
        return !batch.isEmpty();
    }

    private void drain() {
        var batch = new ArrayList<CaptureEntry>(batchLimit);
        while (takeBatch(batch)) {
            try {
                sink.append(batch);
            } catch (IOException | SQLException | RuntimeException e) {
                synchronized (this) {
                    fail(errorCode(e));
                    incomplete = received - rejected - recorded;
                    queue.clear();
                    batch.clear();
                    pendingBytes = slots = 0;
                    pressure();
                    notifyAll();
                }
                // Wait for the owner's close so the final rejected count can still be persisted.
                continue;
            }
            synchronized (this) {
                for (var event : batch) {
                    if (event.data()) {
                        recorded++;
                        recordedBytes += event.size();
                    }
                    pendingBytes -= event.weight();
                }
                slots -= batch.size();
                batch.clear();
                pressure();
                notifyAll();
            }
        }
        try {
            sink.finish(stats());
        } catch (SQLException | RuntimeException e) {
            synchronized (this) { fail(errorCode(e)); }
        }
    }

    private static String errorCode(Exception e) {
        if (e instanceof SQLException sql) {
            if ("QUOTA".equals(sql.getSQLState())) return "QUOTA";
            if ((sql.getErrorCode() & 255) == 13) return "SQLITE_FULL";
        }
        return "STORAGE";
    }

    private void fail(String code) {
        if (error.isEmpty()) error = code;
        System.err.println("[LOG] Capture failure: " + code);
        notifyAll();
    }

    @Override
    public void close() {
        synchronized (this) {
            closing = true;
            notifyAll();
        }
        boolean interrupted = false;
        while (writer.isAlive()) {
            try { writer.join(); }
            catch (InterruptedException e) { interrupted = true; }
        }
        if (interrupted) Thread.currentThread().interrupt();
        if (droppedEvents() > 0) System.err.println("[LOG] Total incomplete or rejected events: " + droppedEvents());
    }
}
