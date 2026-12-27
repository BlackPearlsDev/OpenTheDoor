import openthedoor.network.*;
import openthedoor.scenario.*;
import openthedoor.storage.*;
import java.io.ByteArrayOutputStream;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import static openthedoor.scenario.Scenario.*;

/** Synthetic loopback benchmark. Clients construct and verify the wire protocol independently.
 * Argument 1 is a new, non-existing directory under an existing test directory. */
public class LiveServerBench {
    static final int CLIENTS = 8;
    static final AtomicLong peak = new AtomicLong();

    static void sample() {
        var runtime = Runtime.getRuntime();
        peak.accumulateAndGet(runtime.totalMemory() - runtime.freeMemory(), Math::max);
    }
    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
    static void await(BooleanSupplier done) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (!done.getAsBoolean() && System.nanoTime() < until) TimeUnit.MILLISECONDS.sleep(5);
        check(done.getAsBoolean(), "timeout");
    }
    static Socket socket(int port) throws Exception {
        var result = new Socket("127.0.0.1", port);
        result.setSoTimeout(8000);
        result.setTcpNoDelay(true);
        return result;
    }
    static byte[] request(int index, int n) {
        return new byte[]{0, 1, (byte)(index == 0 ? 1 : index == 1 ? 2 : index == n - 1 ? 5 : 3)};
    }
    static byte[] reply(int index, int n) {
        if (index == 0 || index == 1 || index == n - 1)
            return new byte[]{0, 1, (byte)(index == 0 ? 129 : index == 1 ? 130 : 132)};
        return ByteBuffer.allocate(7).putShort((short)5).put((byte)131).putInt(index - 1).array();
    }
    static void client(int port, long[] samples, int client, CountDownLatch ready, CountDownLatch go) throws Exception {
        int n = samples.length / CLIENTS;
        try (var socket = socket(port)) {
            ready.countDown();
            go.await();
            for (int i = 0; i < n; i++) {
                byte[] expected = reply(i, n);
                byte[] send = request(i, n);
                long before = System.nanoTime();
                socket.getOutputStream().write(send);
                var actual = socket.getInputStream().readNBytes(expected.length);
                samples[client * n + i] = System.nanoTime() - before;
                check(Arrays.equals(expected, actual), "response " + client + "/" + i);
                if (i % 32 == 0) sample();
            }
            check(socket.getInputStream().read() == -1, "CLOSE");
        }
    }

    static void verify(ProjectStore store, NetworkService service, String id, int n) throws Exception {
        var summary = service.history(id).getFirst();
        check(summary.raw() && summary.recorded() == summary.received()
                && summary.rejected() + summary.incomplete() == 0, "capture " + summary);
        var streams = new HashMap<String,ByteArrayOutputStream>();
        try (var db = store.connect(service.project()); var stmt = db.prepareStatement("""
                SELECT connection_id,direction,payload FROM network_events
                WHERE session_id=? AND kind='TCP_FRAGMENT' ORDER BY seq""")) {
            stmt.setString(1, summary.id());
            try (var rows = stmt.executeQuery()) {
                while (rows.next()) streams.computeIfAbsent(rows.getString(1) + "/" + rows.getString(2),
                        k -> new ByteArrayOutputStream()).writeBytes(rows.getBytes(3));
            }
        }
        check(streams.size() == CLIENTS, "client direction count");
        var in = new ByteArrayOutputStream();
        var out = new ByteArrayOutputStream();
        for (int i = 0; i < n; i++) {
            in.writeBytes(request(i, n));
            out.writeBytes(reply(i, n));
        }
        int incoming = 0;
        for (var stream : streams.values()) {
            if (Arrays.equals(in.toByteArray(), stream.toByteArray())) incoming++;
            else check(Arrays.equals(out.toByteArray(), stream.toByteArray()), "stored stream");
        }
        check(incoming == CLIENTS / 2, "stored directions");
    }

    static void round(ProjectStore store, NetworkService service, int events) throws Exception {
        long[] samples = new long[events];
        peak.set(0);
        sample();
        var model = ScenarioKit.template("DEMO");
        var a = LiveServer.start(service, ScenarioEngine.compile(model), true, "", null);
        var b = LiveServer.start(service, ScenarioEngine.compile(model), true, "", null);
        long elapsed, stop, engine = 0;
        try (a; b; var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var ready = new CountDownLatch(CLIENTS);
            var go = new CountDownLatch(1);
            var futures = new ArrayList<Future<Void>>();
            for (int i = 0; i < CLIENTS; i++) {
                int client = i;
                int port = service.listener((i % 2 == 0 ? a : b).listeners().get("main")).port();
                futures.add(pool.submit(() -> { client(port, samples, client, ready, go); return null; }));
            }
            boolean prepared = ready.await(10, TimeUnit.SECONDS);
            long start = System.nanoTime();
            go.countDown();
            check(prepared, "connect");
            for (var future : futures) future.get(120, TimeUnit.SECONDS);
            elapsed = System.nanoTime() - start;
            for (var server : List.of(a, b)) {
                await(() -> server.sessions().isEmpty());
                var stats = server.stats();
                check(stats.received() == events / 2 && stats.sent() == events / 2 &&
                        stats.errors() + stats.unknown() + stats.incomplete() + stats.rejected() == 0, stats.toString());
                engine += stats.nanos();
            }
            stop = System.nanoTime();
        }
        stop = System.nanoTime() - stop;
        for (var server : List.of(a, b)) verify(store, service, server.listeners().get("main"), events / CLIENTS);
        Arrays.sort(samples);
        System.out.printf(Locale.ROOT,
                "PASS servers=2 clients=%d events=%d responses=%d elapsed_ms=%.2f rate=%.1f/s p50_us=%.1f p95_us=%.1f p99_us=%.1f " +
                "engine_sum_ms=%.1f peak_sampled_MiB=%.2f close_ms=%.1f errors=0 incomplete=0 rejected=0 integrity=wire+SQLite%n",
                CLIENTS, events, events, elapsed / 1e6, events * 1e9 / elapsed,
                samples[events / 2] / 1e3, samples[events * 95 / 100] / 1e3, samples[events * 99 / 100] / 1e3,
                engine / 1e6, peak.get() / 1048576.0, stop / 1e6);
    }

    static void stress(NetworkService service) throws Exception {
        var source = ScenarioKit.template("TCP_ECHO");
        var flow = source.flows().getFirst();
        var nodes = new ArrayList<>(flow.nodes());
        nodes.add(new Block("later", "WAIT", "", 0, 0, Map.of("ms", "5000")));
        var edges = new ArrayList<>(flow.edges());
        var first = edges.removeFirst();
        edges.add(new Edge(first.from(), "NEXT", "later"));
        edges.add(new Edge("later", "NEXT", first.to()));
        var slow = new Scenario.Flow(flow.id(), flow.name(), flow.listener(), 0, nodes, edges);
        var model = new Server(FORMAT, source.id(), source.name(), "", "", 1, source.listeners(), List.of(),
                List.of(slow), List.of(), source.states(), source.initial(), source.terminal(), List.of(),
                new Limits(128, 8, 65536, 5000, 4));
        var sockets = new ArrayList<Socket>();
        try (var live = LiveServer.start(service, ScenarioEngine.compile(model), false, "", null)) {
            int port = service.listener(live.listeners().get("main")).port();
            byte[] burst = "held\r\n".repeat(1024).getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            for (int i = 0; i < 4; i++) {
                Socket s = socket(port);
                sockets.add(s);
                s.getOutputStream().write(burst);
            }
            await(() -> live.stats().received() == 4);
            try (var extra = socket(port)) {
                check(extra.getInputStream().read() == -1, "over capacity");
            }
            check(live.stats().rejected() == 1, "capacity counter");
            long start = System.nanoTime();
            live.close();
            long elapsed = System.nanoTime() - start;
            check(!live.running() && live.sessions().isEmpty() && live.stats().sent() == 0 &&
                    elapsed < TimeUnit.SECONDS.toNanos(4), "stop under load");
            System.out.printf(Locale.ROOT, "PASS active=4 offered_frames=4096 delay_ms=5000 excess_clients_refused=1 " +
                    "stop_ms=%.1f stats=%s%n", elapsed / 1e6, live.stats());
        } finally { for (var s : sockets) s.close(); }
        var errors = ScenarioEngine.compile(ScenarioKit.template("ERRORS"));
        try (var live = LiveServer.start(service, errors, false, "", null);
             var client = socket(service.listener(live.listeners().get("main")).port())) {
            client.getOutputStream().write("FAIL\r\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            check(client.getInputStream().read() == -1, "error closed");
            await(() -> live.sessions().isEmpty());
            check(live.stats().errors() == 1 && live.stats().sent() == 0, "error counter");
            System.out.println("PASS intentional scenario failure " + live.stats());
        }
    }

    public static void main(String[] args) throws Exception {
        var root = Files.createDirectory(Path.of(args[0])).toAbsolutePath();
        try (var store = new ProjectStore(root.resolve("workspace"));
             var service = new NetworkService(store, store.create("Synthetic", ""))) {
            round(store, service, 1000);
            round(store, service, 10000);
            stress(service);
            check(service.listeners().isEmpty(), "transient listeners");
        }
    }
}
