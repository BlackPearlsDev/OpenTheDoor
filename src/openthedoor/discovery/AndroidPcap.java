package openthedoor.discovery;

import java.io.*;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import openthedoor.android.AndroidResolver;
import openthedoor.discovery.pcap.PcapReader;

/** One authorised, device-scoped TCP stream. No socket is opened by the decoder. */
public final class AndroidPcap implements CaptureProvider, AutoCloseable {
    public interface WithResolver extends Callable<InputStream> {
        AndroidResolver resolver();
    }
    private volatile AndroidResolver resolver;
    private volatile boolean invalidRecord,cutRecord;
    public boolean invalidRecord(){return invalidRecord;}
    public boolean cutRecord(){return cutRecord;}
    private Callable<InputStream> connect;
    private final AtomicReference<InputStream> input = new AtomicReference<>();
    private final AtomicReference<Thread> producer = new AtomicReference<>();

    public AndroidPcap(Callable<InputStream> connect) {
        this(connect, null);
    }

    public AndroidPcap(Callable<InputStream> connect, AndroidResolver resolver) {
        this.connect = Objects.requireNonNull(connect);
        this.resolver = resolver;
    }

    /** Published before the first packet, retained until the last queued record is consumed. */
    public AndroidResolver resolver() { return resolver; }

    private InputStream open() throws IOException {
        try {
            InputStream stream = Objects.requireNonNull(connect.call());
            if (connect instanceof WithResolver source) {
                try { resolver = source.resolver(); }
                catch (RuntimeException problem) {
                    stream.close();
                    throw problem;
                }
            }
            return stream;
        } catch (Exception failure) {
            // Arbitrary error messages can include a private serial, package or local path.
            String code = Objects.toString(failure.getMessage(), "");
            throw new IOException(code.matches("ANDROID_[A-Z0-9_]{1,48}") ? code : "ANDROID_DISCONNECTED");
        } finally {
            connect = null;
        }
    }

    @Override public void capture(String device, String filter, int snaplen, Wire.Sink sink,
                                  BooleanSupplier stopped) throws IOException {
        producer.set(Thread.currentThread());
        try {
            if (stopped.getAsBoolean()) return;
            var stream = open();
            input.set(stream);
            if (!stopped.getAsBoolean()) PcapReader.live(stream, snaplen, sink, stopped);
        } catch (IOException | CancellationException failure) {
            if (stopped.getAsBoolean()) return;
            if (input.get() == null && failure instanceof IOException io) throw io;
            boolean invalid = !(failure instanceof EOFException)
                    && Objects.toString(failure.getMessage(), "").startsWith("PCAP_");
            invalidRecord=invalid;
            cutRecord="PCAP_PARTIAL_RECORD".equals(failure.getMessage());
            throw new IOException(invalid ? "ANDROID_FORMAT" : "ANDROID_DISCONNECTED");
        } finally {
            producer.set(null);
            close();
        }
    }

    /** Called off the UI thread after the job requests cancellation. */
    @Override public void close() {
        Thread worker = producer.getAndSet(null);
        if (worker != null) worker.interrupt();
        var stream = input.getAndSet(null);
        if (stream != null) {
            try { stream.close(); } catch (IOException ignored) { /* already disconnected */ }
        }
    }
}
