package openthedoor.inspection;

import io.netty.util.NetUtil;
import java.io.IOException;
import java.io.InputStream;
import java.net.*;
import java.util.*;
import openthedoor.diagnostic.LocalChecks;
import openthedoor.discovery.CaptureService;
import openthedoor.discovery.Discovery.Options;
import openthedoor.discovery.nativecap.Npcap;
import openthedoor.discovery.nativecap.Npcap.Device;
import openthedoor.inspection.ObservationPlan.Candidate;
import openthedoor.net.http.MockFiles;
import openthedoor.network.ListenerConfig;
import openthedoor.network.NetworkService;
import openthedoor.network.State;
import openthedoor.network.Transport;
import openthedoor.scan.Analysis;
import openthedoor.scan.Analysis.Endpoint;
import openthedoor.storage.CaptureJob;
import openthedoor.storage.ObservationStatus;
import static java.nio.charset.StandardCharsets.US_ASCII;

/** Recommends one explicit action. Neither analysis nor inventory starts a listener or capture. */
public final class InvestigationPlanner {
    private InvestigationPlanner() {}
    public enum Method { LOCAL, PASSIVE, ANDROID, IMPORT, MANUAL }
    public enum Reason { LOCAL, REMOTE, ANDROID, NO_PROVIDER, NO_INTERFACE, UNKNOWN, AUXILIARY, LOW_CONFIDENCE }
    private static final Set<String> LOCAL = Set.of("TCP", "UDP", "HTTP", "HTTPS", "WS", "WSS");

    public record Inventory(String provider, List<Device> devices, boolean adb, Integer emulators) {
        public Inventory {
            devices = devices.stream().filter(Device::available)
                    .filter(d -> !d.loopback() && !"DOWN".equals(d.state())).toList();
        }
    }

    public record Plan(Method method, Reason reason, Candidate target, List<Candidate> candidates,
                       Inventory inventory, long matches, boolean limited, String confidence, String route) {
        public Plan {
            candidates = List.copyOf(candidates);
        }

        /** A name is never resolved. For a name, show and authorize the wider port scope explicitly. */
        public String filter() {
            if (method != Method.PASSIVE) return "";
            return ObservationPlan.scope(target.transport(), target.port(), ObservationPlan.address(target));
        }

        public CaptureJob start(CaptureService service, Device device, boolean consent, boolean raw) {
            return start(service,device,consent,raw,false,null);
        }
        public CaptureJob start(CaptureService service, Device device, boolean consent, boolean raw,
                                boolean processes,java.nio.file.Path selected){
            if (!consent || method != Method.PASSIVE || device == null || !inventory.devices().contains(device)
                    || !"READY".equals(inventory.provider())) throw new IllegalStateException("SCOPE");
            var options=new Options(raw,processes,65535,60,64L<<20,16L<<20);
            return processes?service.withProcessNames(device.id(),filter(),options,selected)
                    :service.live(device.id(),filter(),options);
        }

        /** The UI sends secure configurations to the certificate editor before a separate explicit bind. */
        public ListenerConfig listener() {
            if (method != Method.LOCAL || !target.local()) throw new IllegalStateException("LOCAL");
            var transport = Transport.valueOf(target.protocol());
            return new ListenerConfig(UUID.randomUUID().toString(), "Local " + transport + " " + target.port(),
                    "", transport, "127.0.0.1", target.port(), 60, 16, 1048576, false, route,
                    List.of(), 404, "", "", "AUTO");
        }
    }

    public record AndroidDevices(int authorized, int emulators) {}

    /** Repeated guided attempts may share an idle, identical configuration. Each start still creates a session. */
    public static ListenerConfig reusable(NetworkService service, ListenerConfig requested) {
        if (!requested.host().equals("127.0.0.1") || requested.transport().secure()
                || !requested.certificate().isEmpty() || !requested.mockDir().isEmpty()
                || !requested.mocks().isEmpty()) return requested;
        service.load();
        for (var view : service.listeners()) {
            if (view.state() != State.STOPPED && view.state() != State.FAILED) continue;
            var old = view.config();
            if (!old.name().equals(requested.name())) continue;
            var sameId = new ListenerConfig(old.id(), requested.name(), requested.description(),
                    requested.transport(), requested.host(), requested.port(), requested.timeoutSeconds(),
                    requested.maxConnections(), requested.maxBytes(), requested.echo(), requested.route(),
                    requested.mocks(), requested.fallback(), requested.mockDir(), requested.certificate(),
                    requested.tlsVersion());
            if (old.equals(sameId)) return old;
        }
        return requested;
    }

    /** Existing daemon only, counts only. Unavailable is distinct from an empty successful list. */
    public static AndroidDevices androidDevices() {
        try (var socket = new Socket(Proxy.NO_PROXY)) {
            socket.connect(new InetSocketAddress("127.0.0.1", 5037), 400);
            socket.setSoTimeout(700);
            socket.getOutputStream().write("000chost:devices".getBytes(US_ASCII));
            return deviceCounts(socket.getInputStream());
        } catch (IOException | RuntimeException unavailable) {
            return null;
        }
    }

    static AndroidDevices deviceCounts(InputStream in) throws IOException {
        if (!"OKAY".equals(new String(in.readNBytes(4), US_ASCII))) return null;
        String header = new String(in.readNBytes(4), US_ASCII);
        if (!header.matches("[a-fA-F0-9]{4}")) return null;
        int length = Integer.parseInt(header, 16);
        if (length > 16384) return null;
        byte[] data = in.readNBytes(length);
        if (data.length != length) return null;
        var ready = new String(data, US_ASCII).lines().filter(s -> s.endsWith("\tdevice")).toList();
        return new AndroidDevices(ready.size(), (int) ready.stream().filter(s -> s.matches("emulator-[0-9]+\tdevice")).count());
    }

    public static Inventory inventory(boolean android) {
        String provider = Npcap.status();
        List<Device> devices = List.of();
        if ("READY".equals(provider)) {
            try { devices = Npcap.devices(); }
            catch (IOException | RuntimeException | LinkageError unavailable) { provider = "ENUMERATION"; }
        }
        // A separate explicit action may ask an already running local daemon for counts.
        return new Inventory(provider, devices, android && LocalChecks.environment().adb(), null);
    }

    public static Plan plan(Analysis data, CaptureService service) {
        var hints = ObservationPlan.from(data);
        return decide(data, hints, service, inventory(hints.android()));
    }

    public static Plan plan(Analysis data, CaptureService service, Inventory inventory) {
        return decide(data, ObservationPlan.from(data), service, inventory);
    }

    private record Key(String host, int port, String protocol) {}
    private record Choice(Candidate target, String confidence, boolean configured, long matches,
                          String route, boolean eligible) {}

    private static boolean eligible(Candidate target, Endpoint e, long matches, String route) {
        if (e == null || !target.automatic()) return false;
        boolean confident = "HIGH".equals(e.confidence()) || "MEDIUM".equals(e.confidence());
        if (target.local()) return configured(e) && target.explicit() && LOCAL.contains(target.protocol())
                && confident && !route.isBlank();
        // Never drop a malformed numeric address from the filter and silently observe an entire port.
        if (target.host().matches("[0-9.]+") || target.host().contains(":")) {
            String numeric = ObservationPlan.address(target);
            if (numeric.isEmpty()) return false;
            var address = NetUtil.createInetAddressFromIpAddressString(numeric);
            if (address == null || address.isLoopbackAddress()) return false;
        }
        return confident || matches > 0 || target.explicit();
    }

    private static Plan decide(Analysis data, ObservationPlan hints, CaptureService service, Inventory inventory) {
        var prior = new HashMap<Key, Long>();
        for (var contact : ObservationStatus.contacts(service)) {
            prior.merge(new Key(contact.host(), contact.port(), contact.transport()), 1L, Long::sum);
            if (!contact.domain().isBlank() && !contact.host().equals(contact.domain()))
                prior.merge(new Key(contact.domain(), contact.port(), contact.transport()), 1L, Long::sum);
        }
        var evidence = new HashMap<Key, Endpoint>();
        for (var e : data.endpoints()) {
            if (e.domain() == null) continue;
            String host = e.domain().toLowerCase(Locale.ROOT);
            if (host.startsWith("[") && host.endsWith("]")) host = host.substring(1, host.length() - 1);
            String protocol = Objects.toString(e.transport(), "UNKNOWN").toUpperCase(Locale.ROOT);
            var key = new Key(host, Objects.requireNonNullElse(e.port(), 0), protocol);
            evidence.merge(key, e, (a, b) -> configured(b) && !configured(a) ? b : a);
        }
        var choices = new ArrayList<Choice>();
        for (var target : hints.choices()) {
            var e = evidence.get(new Key(target.host(), target.explicit() ? target.port() : 0, target.protocol()));
            String confidence = e == null ? "LOW" : e.confidence();
            long matches = prior.getOrDefault(new Key(target.host(), target.port(), target.transport()), 0L);
            String route = target.local() ? route(e) : "/ws";
            choices.add(new Choice(target, confidence, e != null && configured(e), matches, route,
                    eligible(target, e, matches, route)));
        }
        // Keep the existing static ordering on ties. A prior flow is a hint, never a process attribution.
        choices.sort(Comparator.comparing((Choice c) -> c.target().secondary())
                .thenComparing(c -> !c.eligible()).thenComparing(c -> c.matches() == 0)
                .thenComparing(c -> !c.configured()).thenComparing(c -> !c.target().explicit())
                .thenComparing(c -> "LOW".equals(c.confidence())));
        var first = choices.isEmpty() ? null : choices.getFirst();
        Candidate target = first == null ? null : first.target();
        Method method;
        Reason reason;
        if (hints.android()) {
            method = Method.ANDROID;
            reason = Reason.ANDROID;
        } else if (first == null || !first.eligible()) {
            method = Method.MANUAL;
            reason = target == null ? Reason.UNKNOWN : target.secondary() ? Reason.AUXILIARY
                    : target.automatic() ? Reason.LOW_CONFIDENCE : Reason.UNKNOWN;
        } else if (target.local()) {
            method = Method.LOCAL;
            reason = Reason.LOCAL;
        } else if (!inventory.provider().equals("READY") || inventory.devices().isEmpty()) {
            method = Method.IMPORT;
            reason = inventory.provider().equals("READY") ? Reason.NO_INTERFACE : Reason.NO_PROVIDER;
        } else {
            method = Method.PASSIVE;
            reason = Reason.REMOTE;
        }
        return new Plan(method, reason, target, choices.stream().map(Choice::target).toList(), inventory,
                first == null ? 0 : first.matches(), hints.limited(), first == null ? "UNKNOWN" : first.confidence(),
                first == null ? "/ws" : first.route());
    }

    private static boolean configured(Endpoint e) {
        return e.reason().contains("FIELD") || e.reason().contains("CONFIG_FILE");
    }

    private static String route(Endpoint e) {
        if (e != null && ("WS".equals(e.transport()) || "WSS".equals(e.transport()))) {
            try {
                String path = URI.create(e.value()).getRawPath();
                if (path == null || path.isEmpty()) return "/";
                if (!path.contains("REDACTED") && path.matches("/[-A-Za-z0-9_~./]{0,511}")
                        && MockFiles.path(path) != null) return path;
            } catch (IllegalArgumentException ignored) { /* unavailable route */ }
            return "";
        }
        return "/ws";
    }
}
