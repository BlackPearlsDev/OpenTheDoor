package openthedoor.android;

import java.io.*;
import java.net.*;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import openthedoor.android.AndroidDevices.*;
import openthedoor.discovery.AndroidPcap;
import openthedoor.discovery.nativecap.NoxWindows;
import openthedoor.android.AndroidPlan.*;
import static java.nio.charset.StandardCharsets.US_ASCII;

/**
 * Single-use local transport. Android owns the VPN and both consent dialogs.
 * No request sets a remote collector, API key, user preference or global rule.
 */
public final class AndroidLive implements AndroidPcap.WithResolver {
    public enum Phase { CHECKING, PROBING, CONSENT, CONNECTED, CLOSED }
    public enum Cleanup { NONE, CHECK_ANDROID, CONFIRM_STOP, REVERSE }
    private static final String PROVIDER = AndroidPlan.PROVIDER;
    private static final String CONTROL = "am start -n "+PROVIDER+"/.activities.CaptureCtrl -e action ";
    private static final Pattern SERVICE = Pattern.compile(
            "ServiceRecord\\{([0-9a-fA-F]+)\\s+u0\\s+com\\.emanuelef\\.remote_capture/(?:com\\.emanuelef\\.remote_capture)?\\.CaptureService(?:\\s|})");
    private static final SecureRandom RANDOM = new SecureRandom();

    interface Link {
        default AdbClient evidence(){return null;}
        default boolean accepts(Socket peer) { return peer.getInetAddress().isLoopbackAddress(); }
        String shell(String serial, String command) throws IOException;
        Closeable reverse(String serial, int remote, int local) throws IOException;
    }
    private static Link system() {
        var client = new AdbClient();
        return new Link() {
            public AdbClient evidence(){return client;}
            public boolean accepts(Socket peer) { return NoxWindows.adbPeer(peer); }
            public String shell(String serial,String command) throws IOException { return client.shell(serial,command); }
            public Closeable reverse(String serial,int remote,int local) throws IOException {
                return client.reverse(serial,remote,local);
            }
        };
    }

    private final AndroidDevices devices;
    private final Device selected;
    private final Game game;
    private final Link link;
    private final int timeout;
    private volatile Phase phase = Phase.CHECKING;
    private volatile Cleanup cleanup = Cleanup.NONE;
    private volatile String issue = "";
    private volatile AndroidResolver resolver;
    private String owner = "";
    private Closeable reverse;
    private Socket socket;
    private boolean requested, finished, used;

    public AndroidLive(AndroidDevices devices, Device selected, Game game) {
        this(devices,selected,game,system(),90000);
    }

    AndroidLive(AndroidDevices devices, Device selected, Game game, Link link, int timeout) {
        this.devices = devices;
        this.selected = selected;
        this.game = game;
        this.link = link;
        this.timeout = timeout;
    }

    public Phase phase() { return phase; }
    public Cleanup cleanup() { return cleanup; }
    public String issue() { return issue; }
    @Override public AndroidResolver resolver() { return resolver; }

    private IOException fail(String code) {
        issue = "ANDROID_" + code;
        return new IOException(issue);
    }

    private static void available() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }

    private String service() throws IOException {
        var result = link.shell(selected.serial(), "dumpsys activity services "+PROVIDER);
        if (!result.contains("ACTIVITY MANAGER SERVICES") || result.contains("Permission Denial"))
            throw fail("SERVICE");
        var match = SERVICE.matcher(result);
        if (match.find()) return match.group(1);
        if (result.contains("CaptureService")) throw fail("SERVICE");
        return "";
    }

    private void verify() throws IOException {
        Device now = devices.inspect(selected.serial(), game.packageName());
        var current = new Inventory(false,false,false,false,true,List.of(now));
        Step step = AndroidPlan.step(game,current,now);
        if (step!=Step.READY) throw fail(step.name());
        if (!now.pseudonym().equals(selected.pseudonym()) || !now.game().equals(selected.game())
                || !now.provider().equals(selected.provider()) || now.sdk()!=selected.sdk()) throw fail("CHANGED");
        if (!service().isEmpty()) throw fail("BUSY");
        resolver = AndroidResolver.forDevice(now, game);
    }

    static String command(String packageName, int port) {
        if (!AndroidDevices.validPackage(packageName) || PROVIDER.equals(packageName) || port<1024 || port>65535)
            throw new IllegalArgumentException("SCOPE");
        // PCAPdroid 2.0.5 caps VPN records at VPN_BUFFER_SIZE. The PCAP header remains authoritative.
        // full_payload controls PCAPdroid's own connection log. OpenTheDoor retention is independent.
        return CONTROL+"start -e pcap_dump_mode tcp_exporter -e app_filter "+packageName
                +" -e collector_host 127.0.0.1 -e collector_port "+port
                +" -e ip_mode both -e root_capture false -e tls_decryption false -e socks5_enabled false"
                +" -e auto_block_private_dns false -e block_quic never -e pcapng_format false"
                +" -e dump_extensions true -e full_payload false -e snaplen 32768 -e max_dump_size 67108864";
    }

    private static ServerSocket local() throws IOException {
        var listener = new ServerSocket();
        try {
            listener.bind(new InetSocketAddress("127.0.0.1",0),1);
            return listener;
        } catch (IOException e) { listener.close(); throw e; }
    }

    // The test exchange is deliberately outside the capture stream and never enters storage.
    static void challenge(Link link, String serial, ServerSocket listener, int port) throws IOException {
        String nonce = UUID.randomUUID().toString();
        listener.setSoTimeout(3200);
        var task = new FutureTask<>(() -> link.shell(serial, "toybox nc -w 2 127.0.0.1 "+port));
        Thread.ofVirtual().name("otd-android-probe").start(task);
        try {
            try (Socket peer = listener.accept()) {
                if (!link.accepts(peer)) throw new IOException("ADB_PEER");
                // Old Nox shells can consume a leading terminal character when nc starts.
                // Padding keeps the entire random challenge mandatory after strip().
                peer.getOutputStream().write(("\n\n"+nonce+"\n").getBytes(US_ASCII));
            }
            if (!nonce.equals(task.get(4,TimeUnit.SECONDS).strip())) throw new IOException("PROBE");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        } catch (TimeoutException | ExecutionException e) {
            throw new IOException("PROBE");
        } finally { task.cancel(true); }
    }

    /** Explicit lab check. Creates a short-lived reverse connection without touching the VPN. */
    public static void testConnection(Device device) throws IOException {
        if (!device.online()) throw new IOException("ANDROID_OFFLINE");
        try (var listener = local()) {
            int port = 32000+RANDOM.nextInt(30000);
            var link = system();
            try (var mapping = link.reverse(device.serial(),port,listener.getLocalPort())) {
                challenge(link,device.serial(),listener,port);
            }
        }
    }

    @Override public InputStream call() throws IOException {
        synchronized (this) {
            if (used) throw new IOException("ANDROID_BUSY");
            used=true;
        }
        boolean ready = false;
        try (var listener = local()) {
            available();
            verify();
            phase = Phase.PROBING;
            int port = 32000+RANDOM.nextInt(30000);
            available();
            reverse = link.reverse(selected.serial(),port,listener.getLocalPort());
            challenge(link,selected.serial(),listener,port);
            available();
            if (!service().isEmpty()) throw fail("BUSY");
            phase = Phase.CONSENT;
            requested = true;
            String answer = link.shell(selected.serial(),command(game.packageName(),port));
            if (!answer.contains("Starting:") || answer.contains("Error") || answer.contains("Exception")
                    || answer.contains("Warning:")) throw fail("START");
            long end = System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(timeout);
            while (true) {
                available();
                listener.setSoTimeout(Math.min(timeout,2500));
                try {
                    socket = listener.accept();
                    if (!link.accepts(socket)) throw fail("LINK");
                    break;
                } catch (SocketTimeoutException waiting) {
                    if (System.nanoTime()>=end) throw fail(service().isEmpty()?"CONSENT":"LINK");
                    // Ask only about the selected component. Loss of the device is a different failure.
                    try { service(); } catch (IOException lost) { throw fail("OFFLINE"); }
                }
            }
            available();
            owner = service();
            if (owner.isEmpty()) throw fail("SERVICE");
            if(link.evidence()!=null)resolver.startEvidence(link.evidence(),selected);
            var input = new FilterInputStream(socket.getInputStream()) {
                @Override public void close() { finish(); }
            };
            phase = Phase.CONNECTED;
            ready = true;
            return input;
        } catch (IOException | RuntimeException e) {
            if (issue.isEmpty()) throw fail(switch (phase) {
                case CHECKING -> "OFFLINE";
                case PROBING -> "LINK";
                default -> "DISCONNECTED";
            });
            throw new IOException(issue);
        } finally {
            if (!ready) finish();
        }
    }

    private synchronized void finish() {
        if (finished) return;
        finished = true;
        boolean interrupted = Thread.interrupted();
        phase = Phase.CLOSED;
        try {
            if(resolver!=null)resolver.closeEvidence();
            if (socket!=null) try { socket.close(); } catch (IOException ignored) {}
            if (requested) {
                cleanup = Cleanup.CHECK_ANDROID;
                try {
                    String current = service();
                    if (!owner.isEmpty() && owner.equals(current)) {
                        String answer = link.shell(selected.serial(),CONTROL+"stop");
                        if (answer.contains("Starting:") && !answer.contains("Error"))
                            cleanup = service().isEmpty()?Cleanup.NONE:Cleanup.CONFIRM_STOP;
                    } else if (!owner.isEmpty() && current.isEmpty()) cleanup = Cleanup.NONE;
                } catch (IOException | RuntimeException unavailable) { /* Leave a visible manual check. */ }
            }
        } finally {
            if (reverse!=null) try { reverse.close(); } catch (IOException | RuntimeException failed) {
                cleanup = Cleanup.REVERSE;
            }
            if (interrupted) Thread.currentThread().interrupt();
        }
    }
}
