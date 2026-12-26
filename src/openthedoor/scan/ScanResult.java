package openthedoor.scan;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Legacy summaries keep the first source. The project journal retains distinct origins. */
public class ScanResult {
    public record Finding(String value, String source, String kind) {}
    public record Evidence(String category, String confidence, String reason) {}
    private final Set<Finding> origins = new LinkedHashSet<>();

    public List<Finding> occurrences() { return List.copyOf(origins); }

    public Evidence evidence(Finding f) {
        if (!"URL".equals(f.kind())) return new Evidence("UNKNOWN", "LOW", "domain literal");
        var candidate = EndpointCandidate.from(f.value());
        String category = switch (candidate.reason()) {
            case "reference or documentation" -> "REFERENCE";
            case "possible third-party service or telemetry" -> "THIRD_PARTY";
            case "possible CDN or resource host" -> "CDN";
            case "local or private address" -> "LOCAL";
            case "possible API or service route" -> "API";
            case "configuration or resource file" -> "CONFIG";
            case "dynamic HTTP route" -> "DYNAMIC";
            default -> "UNKNOWN";
        };
        return new Evidence(category, candidate.confidence(), candidate.reason());
    }

    private final Map<String, String> urls = new TreeMap<>();
    private final Map<String, String> domains = new TreeMap<>();
    private final Set<String> protocolHints = new TreeSet<>();
    private final Set<String> paths = new TreeSet<>();
    private final Set<String> interestingFiles = new TreeSet<>();
    private final int maxFindings;
    private final Path input;
    private boolean limited;
    private int entryCount;
    private long expandedBytes;
    private String sha256 = "";

    public ScanResult() {
        this(null, ScanLimits.DEFAULT.maxFindings());
    }

    ScanResult(Path input, int maxFindings) {
        this.input = input;
        this.maxFindings = maxFindings;
    }

    void complete(String digest, int count, long bytes) {
        sha256 = digest;
        entryCount = count;
        expandedBytes = bytes;
    }

    public String sha256() { return sha256; }
    public int entryCount() { return entryCount; }
    public long expandedBytes() { return expandedBytes; }
    public boolean limited() { return limited; }
    public Set<String> urls() { return Collections.unmodifiableSet(urls.keySet()); }
    public Set<String> domains() { return Collections.unmodifiableSet(domains.keySet()); }
    public Set<String> protocolHints() { return Collections.unmodifiableSet(protocolHints); }
    Set<String> paths() { return Collections.unmodifiableSet(paths); }
    Set<String> interestingFiles() { return Collections.unmodifiableSet(interestingFiles); }
    String urlSource(String value) { return urls.get(value); }
    String domainSource(String value) { return domains.get(value); }

    public List<Finding> findings() {
        List<Finding> findings = new ArrayList<>(urls.size() + domains.size());
        urls.forEach((value, source) -> findings.add(new Finding(value, source, "URL")));
        domains.forEach((value, source) -> findings.add(new Finding(value, source, "DOMAIN")));
        return List.copyOf(findings);
    }

    private boolean hasRoom() {
        if (origins.size() + paths.size() < maxFindings) return true;
        limited = true;
        return false;
    }

    public void addUrls(Set<String> values) { addUrls(values, "unknown"); }
    public void addDomains(Set<String> values) { addDomains(values, "unknown"); }
    public void addHint(String value) { protocolHints.add(value); }
    public void addInterestingFile(String value) { interestingFiles.add(value); }

    void addUrls(Set<String> values, String source) {
        for (String value : values) {
            String safe = UrlExtractor.safeUrl(value);
            if (safe == null) continue;
            Finding f = new Finding(safe, source, "URL");
            if (origins.contains(f)) continue;
            if (!hasRoom()) return;
            origins.add(f);
            urls.putIfAbsent(safe, source);
            URI uri = URI.create(safe);
            protocolHints.add(uri.getScheme());
            String host = uri.getHost();
            if (UrlExtractor.isDomain(host)) addDomain(host, source);
            String path = uri.getRawPath();
            if (path.endsWith(".json")) addHint("json config");
            if (path.endsWith(".xml")) addHint("xml config");
            if (EndpointCandidate.isDynamic(path)) addHint("dynamic http endpoint");
            if (EndpointCandidate.isCdnHost(host)) addHint("cdn/resource download");
            if (host.endsWith(".firebaseio.com")) addHint("firebase");
        }
    }

    private void addDomain(String name, String source) {
        Finding f = new Finding(name, source, "DOMAIN");
        if (!origins.contains(f) && hasRoom()) {
            origins.add(f);
            domains.putIfAbsent(name, source);
        }
    }

    void addDomains(Set<String> values, String source) {
        for (String name : values) addDomain(name, source);
    }

    public void addPaths(Set<String> values) {
        for (String path : values) {
            if (!paths.contains(path) && hasRoom()) paths.add(path);
        }
    }

    public String toMarkdown() { return ScanReport.markdown(this); }
    public String toConsoleString() { return toMarkdown(); }

    public void writeMarkdown(String outputPath) throws IOException {
        ScanReport.write(input, Path.of(outputPath), toMarkdown());
    }
}
