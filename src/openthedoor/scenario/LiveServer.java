package openthedoor.scenario;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BooleanSupplier;
import openthedoor.network.*;
import openthedoor.network.ListenerApplication.*;
import static openthedoor.scenario.Scenario.*;

/** A compiled server instance. No network callback executes the graph or waits for a reply.
 * One bounded mailbox and one virtual consumer per admitted peer keep writes in order. */
public final class LiveServer implements AutoCloseable {
    public record Stats(long received, long sent, long unknown, long errors, long rejected,
                        long incomplete, long nanos) {}
    public record View(String listener, long connection, String state, long received, long sent,
                       String status, Map<String,String> values) {}
    public record Event(long at, String listener, long connection, String event, String status,
                        String state, String error, long nanos, String flow, String message) {
        Event(long at,String listener,long connection,String event,String status,String state,String error,long nanos){
            this(at,listener,connection,event,status,state,error,nanos,"","");
        }
    }

    private static final byte[] EMPTY = new byte[0];
    private static final Answer NOT_FOUND = empty(404, false);
    private static final Answer FAILURE = empty(500, true);

    private final NetworkService network;
    private final ScenarioEngine engine;
    private final LinkedHashMap<String,Binding> bindings = new LinkedHashMap<>();
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
    private final Semaphore permits;
    private final Semaphore memory = new Semaphore(32 << 20);
    private final Deque<Event> events = new ArrayDeque<>();
    private final LongAdder received = new LongAdder(), sent = new LongAdder(), unknown = new LongAdder(),
            errors = new LongAdder(), rejected = new LongAdder(), incomplete = new LongAdder(), nanos = new LongAdder();
    private volatile boolean stopping;

    private LiveServer(NetworkService network, ScenarioEngine engine) {
        this.network = network;
        this.engine = engine;
        permits = new Semaphore(engine.server().limits().sessions());
    }

    public static LiveServer start(NetworkService network, ScenarioEngine engine, boolean raw,
                                   String certificate, char[] password) throws Exception {
        return start(network,engine,raw,certificate,password,new CompletableFuture<>());
    }

    /** Completion of cancel interrupts a pending START wait, before any subsequent bind. */
    public static LiveServer start(NetworkService network,ScenarioEngine engine,boolean raw,
                                   String certificate,char[] password,CompletableFuture<Void> cancel)throws Exception{
        var live = new LiveServer(network, engine);
        boolean success = false;
        try {
            for (var endpoint : engine.server().listeners()) {
                var binding = live.new Binding(endpoint);
                live.bindings.put(endpoint.id(), binding);
                var out = live.execute(engine.session(), 0, lifecycle(endpoint, "START"), cancel::isDone);
                if (out.status().equals("ERROR") || out.close()) throw new IllegalStateException("START");
                if (out.delay() > 0) {
                    try {
                        cancel.get(out.delay(), TimeUnit.MILLISECONDS);
                        throw new CancellationException();
                    } catch (TimeoutException ready) { /* planned START delay elapsed */ }
                }
            }
            for (var binding : live.bindings.values()) {
                if (cancel.isDone()) throw new CancellationException();
                network.startScenario(binding.config(certificate), raw, password, binding);
            }
            if (cancel.isDone()) throw new CancellationException();
            success = true;
            return live;
        } finally {
            if (!success) live.close();
        }
    }

    public Map<String,String> listeners() {
        var result = new LinkedHashMap<String,String>();
        bindings.forEach((key, binding) -> result.put(key, binding.slot));
        return Collections.unmodifiableMap(result);
    }

    public boolean running() {
        if (stopping) return false;
        try {
            return bindings.values().stream().allMatch(b -> network.listener(b.slot).state() == State.RUNNING);
        } catch (IllegalArgumentException removed) { return false; }
    }

    public Stats stats() {
        return new Stats(received.sum(), sent.sum(), unknown.sum(), errors.sum(),
                rejected.sum(), incomplete.sum(), nanos.sum());
    }

    public List<View> sessions() {
        return bindings.values().stream().flatMap(b -> b.sessions.values().stream()).map(Client::view)
                .sorted(Comparator.comparing(View::listener).thenComparingLong(View::connection)).toList();
    }

    public List<Event> history() {
        synchronized (events) { return List.copyOf(events); }
    }

    private void record(Event event) {
        synchronized (events) {
            if (events.size() == 512) events.removeFirst();
            events.addLast(event);
        }
    }

    private Output execute(ScenarioEngine.Session session, long connection, Input input, BooleanSupplier cancel) {
        long start = System.nanoTime();
        var out = session.run(input, cancel);
        long elapsed = System.nanoTime() - start;
        nanos.add(elapsed);
        if (out.status().equals("ERROR") && !out.error().equals("CANCELLED")) errors.increment();
        if (out.status().equals("UNKNOWN")) unknown.increment();
        record(new Event(input.now(), input.listener(), connection, input.event(),
                out.status(), out.state(), out.error(), elapsed,
                out.trace().isEmpty() ? "" : out.trace().getFirst().flow(), out.message()));
        return out;
    }

    private static Answer empty(int status, boolean close) {
        return new Answer(EMPTY, false, status, "application/octet-stream", close);
    }

    private static Input lifecycle(Endpoint endpoint, String event) {
        return new Input(endpoint.id(), event, EMPTY, "", "", Map.of(), Map.of(), false, System.currentTimeMillis());
    }

    @Override public synchronized void close() {
        if (stopping) return;
        stopping = true;
        bindings.values().forEach(b -> b.sessions.values().forEach(c -> c.end("")));
        try {
            for (var binding : bindings.values()) network.releaseScenario(binding.slot, binding);
        } finally {
            workers.close();
        }
    }

    private final class Binding implements ListenerApplication {
        final Endpoint endpoint;
        final Transport transport;
        final String slot = UUID.randomUUID().toString();
        final Map<Long,Client> sessions = new ConcurrentHashMap<>();
        Binding(Endpoint endpoint) {
            this.endpoint = endpoint;
            transport = Transport.valueOf(endpoint.transport());
        }

        ListenerConfig config(String certificate) {
            var limits = engine.server().limits();
            String route = transport.websocket() ? endpoint.path() : "/ws";
            return new ListenerConfig(slot, "Scenario · " + endpoint.id(), "", transport, "127.0.0.1",
                    endpoint.port(), endpoint.timeout(), limits.sessions(), limits.bytes(), false, route,
                    List.of(), 404, "", transport.secure() ? Objects.toString(certificate, "") : "", "AUTO");
        }

        @Override public boolean connected(long id, ReplyPort port) {
            if (stopping || !permits.tryAcquire()) { refused("SESSION_LIMIT"); return false; }
            var client = new Client(this, id, port);
            sessions.put(id, client);
            workers.execute(client);
            return true;
        }

        @Override public boolean busy(long id) {
            var client = sessions.get(id);
            return client != null && client.queue.size() >= 8;
        }

        @Override public boolean receive(long id, byte[] bytes, boolean binary, Http http) {
            var client = sessions.get(id);
            var packet = new Packet(bytes, binary, http, System.currentTimeMillis());
            if (client != null && client.offer(packet)) return true;
            refused("OVERLOAD");
            return false;
        }

        @Override public void disconnected(long id, String error) {
            var client = sessions.get(id);
            if (client != null) client.end(error);
        }

        @Override public void refused(String error) {
            rejected.increment();
            record(new Event(System.currentTimeMillis(), endpoint.id(), 0, "ERROR", "REJECTED", "", error, 0));
        }
    }

    private record Packet(byte[] body, boolean binary, Http http, long at) {
        int cost() { return body.length + (http == null ? 128 : 24576); }
    }
    private static final Packet END = new Packet(EMPTY, false, null, 0);

    private final class Client implements Runnable {
        final Binding binding;
        final Endpoint endpoint;
        final long id;
        final ReplyPort port;
        final ArrayBlockingQueue<Packet> queue = new ArrayBlockingQueue<>(32);
        final CompletableFuture<String> ended = new CompletableFuture<>();
        ScenarioEngine.Session session;
        volatile long inputs, outputs;
        volatile View snapshot;

        Client(Binding binding, long id, ReplyPort port) {
            this.binding = binding;
            this.endpoint = binding.endpoint;
            this.id = id;
            this.port = port;
        }

        View view() {
            var current = snapshot;
            return new View(endpoint.id(), id, current == null ? engine.server().initial() : current.state(),
                    inputs, outputs, current == null ? "CONNECT" : current.status(),
                    current == null ? Map.of() : current.values());
        }

        boolean cancelled() { return stopping || ended.isDone(); }

        synchronized boolean offer(Packet packet) {
            if (cancelled() || !memory.tryAcquire(packet.cost())) return false;
            if (queue.offer(packet)) return true;
            memory.release(packet.cost());
            return false;
        }

        synchronized void end(String reason) {
            if (ended.complete(reason)) queue.offer(END);
        }

        @Override public void run() {
            var frames = binding.transport == Transport.TCP ?
                    new LiveFrames(endpoint.framing(), engine.server().limits().bytes(), memory, this::cancelled) : null;
            try {
                session = engine.session();
                process(lifecycle(endpoint, "CONNECT"), null);
                while (!cancelled()) {
                    var packet = queue.take();
                    if (packet == END) break;
                    try {
                        if (frames == null) message(packet, packet.body());
                        else frames.accept(packet.body(), bytes -> message(packet, bytes));
                    } finally { memory.release(packet.cost()); }
                }
            } catch (CancellationException closed) {
                if (!cancelled()) end("CANCELLED");
            } catch (IllegalArgumentException invalid) {
                end("FRAMING");
            } catch (InterruptedException stopped) {
                end("INTERRUPTED");
            } catch (Exception failed) {
                end("OVERLOAD".equals(failed.getMessage()) ? "OVERLOAD" : "DELIVERY");
            } finally {
                end("");
                if (frames != null) {
                    rejected.add(frames.pending());
                    if (frames.partial()) {
                        incomplete.increment();
                        record(new Event(System.currentTimeMillis(), endpoint.id(), id, "MESSAGE",
                                "INCOMPLETE", view().state(), "TRUNCATED", 0));
                    }
                    frames.close();
                }
                for (Packet packet : queue) if (packet != END) {
                    memory.release(packet.cost());
                    rejected.increment();
                }
                try {
                    port.close();
                } catch (RejectedExecutionException stopped) { /* event loop already closed */ }
                try {
                    finish(ended.join());
                } finally {
                    binding.sessions.remove(id, this);
                    permits.release();
                }
            }
        }

        private void finish(String reason) {
            if (session == null) { errors.increment(); return; }
            if (reason.equals("TIMEOUT")) {
                execute(session, id, lifecycle(endpoint, "TIMEOUT"), () -> false);
            } else if (!reason.isEmpty()) {
                errors.increment();
                record(new Event(System.currentTimeMillis(), endpoint.id(), id, "TRANSPORT",
                        "ERROR", view().state(), reason, 0));
                execute(session, id, lifecycle(endpoint, "ERROR"), () -> false);
            }
            execute(session, id, lifecycle(endpoint, "DISCONNECT"), () -> false);
        }

        private void message(Packet packet, byte[] bytes) throws Exception {
            if (cancelled()) { rejected.increment(); throw new CancellationException(); }
            inputs++;
            received.increment();
            var http = packet.http();
            if (http != null && http.failure() != 0) {
                deliver(http.port(), empty(http.failure(), true));
                end("HTTP_INVALID");
                return;
            }
            String event = switch (binding.transport) {
                case TCP -> "MESSAGE";
                case WS, WSS -> "WS";
                case UDP -> "UDP";
                case HTTP, HTTPS -> "HTTP";
            };
            process(new Input(endpoint.id(), event, bytes, http == null ? "" : http.method(),
                    http == null ? "" : http.path(), http == null ? Map.of() : http.query(),
                    http == null ? Map.of() : http.headers(), packet.binary(), packet.at()), http);
        }

        private void process(Input input, Http http) throws Exception {
            long start = System.nanoTime();
            var out = execute(session, id, input, this::cancelled);
            // Retain no bodies, replies or trace text after delivery.
            snapshot = new View(endpoint.id(), id, out.state(), inputs, outputs, out.status(), out.values());
            if (out.error().equals("CANCELLED") && cancelled()) throw new CancellationException();
            boolean failed = out.status().equals("ERROR");
            if (failed || http != null && out.replies().size() > 1) {
                if (http != null) deliver(http.port(), FAILURE);
                execute(session, id, lifecycle(endpoint, "ERROR"), this::cancelled);
                end("");
                return;
            }
            for (var reply : out.replies()) {
                delay(start, reply.delay());
                deliver(http == null ? port : http.port(), new Answer(reply.body(), reply.binary(),
                        reply.status(), reply.contentType(), out.close()));
            }
            delay(start, out.delay());
            if (http != null && out.replies().isEmpty())
                deliver(http.port(), out.close() ? empty(404, true) : NOT_FOUND);
            if (out.close()) end("");
        }

        /** Relative to receipt by the engine. A disconnect wakes a delay immediately. */
        private void delay(long start, long millis) throws Exception {
            long left = TimeUnit.MILLISECONDS.toNanos(millis) - (System.nanoTime() - start);
            if (left > 0) {
                try { ended.get(left, TimeUnit.NANOSECONDS); }
                catch (TimeoutException ready) { /* delay elapsed */ }
            }
            if (cancelled()) throw new CancellationException();
        }

        private void deliver(ReplyPort target, Answer answer) throws Exception {
            if (cancelled()) throw new CancellationException();
            if (!target.send(answer).get(endpoint.timeout(), TimeUnit.SECONDS))
                throw new IllegalStateException("WRITE_FAILED");
            outputs++;
            sent.increment();
        }
    }
}
