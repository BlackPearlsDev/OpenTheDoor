package openthedoor.scenario;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.Semaphore;
import java.util.function.BooleanSupplier;
import openthedoor.lab.LabFraming;
import openthedoor.lab.Protocol;

/** One direction of a contiguous TCP connection. The cursor verifies frames, this buffer
 * retains their exact bytes. Never call slow scenario actions from the cursor's sink. */
final class LiveFrames implements AutoCloseable {
    interface Consumer { void accept(byte[] bytes) throws Exception; }

    private final Protocol.Framing framing;
    private final int maximum;
    private final BooleanSupplier cancel;
    private final Semaphore memory;
    private final ArrayList<Protocol.Part> complete = new ArrayList<>();
    private LabFraming.Cursor cursor;
    private byte[] buffer = new byte[0];
    private int kept, position, dispatched;

    LiveFrames(Protocol.Framing framing, int bytes, Semaphore memory, BooleanSupplier cancel) {
        this.framing = framing;
        maximum = Math.min(framing.max(), bytes);
        this.memory = memory;
        this.cancel = cancel;
    }

    boolean partial() { return kept > 0; }
    int pending() { return complete.size() - dispatched; }

    void accept(byte[] bytes, Consumer sink) throws Exception {
        if (cursor == null) cursor = new LabFraming.Cursor(framing, complete::add, cancel);
        int start = position - kept;
        int required = kept + bytes.length;
        if (required > buffer.length) {
            int length = Math.min(maximum + 16384, Math.max(buffer.length * 2, required));
            if (required > length || !memory.tryAcquire(length - buffer.length))
                throw new IllegalStateException("OVERLOAD");
            buffer = Arrays.copyOf(buffer, length);
        }
        System.arraycopy(bytes, 0, buffer, kept, bytes.length);
        if (framing.kind().equals("JSON")) {
            // Commit exactly at the outer closing bracket, regardless of TCP segmentation.
            int offset = 0;
            for (int i = 0; i < bytes.length && !cursor.failed(); i++) {
                if (bytes[i] != '}' && bytes[i] != ']') continue;
                cursor.accept(position + offset, Arrays.copyOfRange(bytes, offset, i + 1), false);
                if (!cursor.failed()) cursor.flushJson();
                offset = i + 1;
            }
            if (!cursor.failed() && offset < bytes.length)
                cursor.accept(position + offset, Arrays.copyOfRange(bytes, offset, bytes.length), false);
        } else cursor.accept(position, bytes, false);
        position += bytes.length;
        kept = position - cursor.consumed();
        for (var part : complete) {
            if (part.length() > maximum) throw new IllegalArgumentException("FRAME_SIZE");
            int offset = part.offset() - start;
            dispatched++;
            sink.accept(Arrays.copyOfRange(buffer, offset, offset + part.length()));
        }
        complete.clear();
        dispatched = 0;
        if (cursor.failed() || kept > maximum) {
            kept = 0;
            throw new IllegalArgumentException("FRAMING");
        }
        if (kept == 0) {
            position = 0;
            cursor = null;
            if (buffer.length > 16384) close();
        } else if (required != kept) {
            System.arraycopy(buffer, required - kept, buffer, 0, kept);
        }
    }

    @Override public void close() {
        memory.release(buffer.length);
        buffer = new byte[0];
    }
}
