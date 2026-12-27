package openthedoor.discovery.pcap;

import java.io.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

/** Byte offset counts consumed octets, independent of read-ahead. Limit stops at the current block trailer. */
final class CaptureInput {
    private final InputStream stream;
    private final long length;
    private final BooleanSupplier cancelled;
    private final LongConsumer progress;
    private final byte[] buffer = new byte[65536];
    private int start, end;
    long pos, limit, fetched;
    boolean little;

    CaptureInput(InputStream stream, long length, BooleanSupplier cancelled, LongConsumer progress) {
        this.stream = stream;
        this.length = this.limit = length;
        this.cancelled = cancelled;
        this.progress = progress;
    }

    boolean finished() throws IOException {
        return start == end && stream.read() == -1;
    }

    void checkCancelled() {
        if (Thread.currentThread().isInterrupted() || cancelled.getAsBoolean()) throw new CancellationException();
    }

    private void refill() throws IOException {
        progress.accept(pos);
        checkCancelled();
        start = 0;
        end = stream.read(buffer);
        if (end <= 0) throw new EOFException("PCAP_TRUNCATED");
        fetched+=end;
    }

    private int octet() throws IOException {
        if (start == end) refill();
        return buffer[start++] & 255;
    }

    private void require(long size) throws IOException {
        if (size < 0 || size > limit - pos) {
            if (limit == length) throw new EOFException("PCAP_TRUNCATED");
            throw new IOException("PCAP_BLOCK_SIZE");
        }
    }

    int u8() throws IOException {
        require(1);
        int n = octet();
        pos++;
        return n;
    }

    int u16() throws IOException {
        require(2);
        int a = octet(), b = octet();
        pos += 2;
        return little ? a | b << 8 : a << 8 | b;
    }

    int i32() throws IOException {
        require(4);
        int raw = octet() << 24 | octet() << 16 | octet() << 8 | octet();
        pos += 4;
        return little ? Integer.reverseBytes(raw) : raw;
    }

    long u32() throws IOException {
        return Integer.toUnsignedLong(i32());
    }

    // pcapng timestamps are two ordered uint32 fields, unlike int64 offsets and counters.
    long ticks() throws IOException {
        return u32() << 32 | u32();
    }

    long i64() throws IOException {
        long a = u32(), b = u32();
        return little ? b << 32 | a : a << 32 | b;
    }

    void skip(long count) throws IOException {
        require(count);
        while (count > 0) {
            if (start == end) refill();
            int n = (int) Math.min(end - start, count);
            pos += n;
            start += n;
            count -= n;
        }
    }

    byte[] bytes(int size) throws IOException {
        require(size);
        byte[] bytes = new byte[size];
        int copied = 0;
        while (copied < size) {
            if (start == end) refill();
            int n = Math.min(end - start, size - copied);
            System.arraycopy(buffer, start, bytes, copied, n);
            copied += n;
            pos += n;
            start += n;
        }
        return bytes;
    }
}
