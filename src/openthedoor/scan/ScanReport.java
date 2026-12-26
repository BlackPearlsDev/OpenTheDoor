package openthedoor.scan;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

final class ScanReport {
    private static final Pattern CONFIG = Pattern.compile("(?i)manifest|settings|application\\.xml|server|gateway|api"
            + "|login|endpoint|config|session|patch|update|\\.properties|\\.dat|\\.swf|\\.air");

    private ScanReport() {}

    static String markdown(ScanResult result) {
        List<EndpointCandidate> candidates = result.urls().stream().map(EndpointCandidate::from)
                .sorted(Comparator.comparingInt(EndpointCandidate::score).reversed().thenComparing(EndpointCandidate::url))
                .toList();
        StringBuilder out = new StringBuilder("# OpenTheDoor static analysis\n\n");
        out.append("Static evidence only. No connection or protocol has been confirmed. ")
                .append("URL credentials, queries and fragments are omitted. Sources show the first occurrence.\n\n");
        if (!result.sha256().isEmpty()) {
            out.append("SHA-256: `").append(result.sha256()).append("`\n\n")
                    .append(result.entryCount()).append(" archive entries, ").append(result.expandedBytes())
                    .append(" expanded bytes including nested containers.\n\n");
        }
        if (result.limited()) out.append("**Partial results. A module or resource limit interrupted some analysis.**\n\n");

        out.append("## URLs found\n\n");
        for (EndpointCandidate candidate : candidates.stream().limit(40).toList()) {
            out.append("- `").append(candidate.url()).append("` - ").append(candidate.confidence())
                    .append(" - ").append(candidate.reason()).append(" - `")
                    .append(result.urlSource(candidate.url())).append("`\n");
        }
        omitted(out, candidates.size(), 40);

        out.append("## Domain names\n\n");
        Set<String> domains = new LinkedHashSet<>();
        for (EndpointCandidate candidate : candidates) {
            String host = candidate.uri().getHost();
            if (result.domains().contains(host)) domains.add(host);
        }
        domains.addAll(result.domains());
        for (String domain : domains.stream().limit(25).toList()) {
            out.append("- `").append(domain).append("` - `").append(result.domainSource(domain)).append("`\n");
        }
        omitted(out, domains.size(), 25);

        var other=result.findings().stream().filter(f->!f.kind().equals("URL") && !f.kind().equals("DOMAIN")).toList();
        if (!other.isEmpty()) {
            out.append("## Additional address and route candidates\n\n");
            for (var f:other.stream().limit(40).toList()) {
                out.append("- ").append(f.kind()).append(" `").append(f.value().replace("`",""))
                        .append("` - `").append(f.source()).append("`\n");
            }
            omitted(out,other.size(),40);
        }
        out.append("## Possible access and config paths\n\n");
        Set<String> paths = new LinkedHashSet<>();
        for (EndpointCandidate candidate : candidates) {
            String path = candidate.uri().getRawPath();
            if (path.length() > 1) paths.add(path);
        }
        result.interestingFiles().stream().filter(file -> CONFIG.matcher(file).find()).forEach(paths::add);
        result.paths().stream().filter(path -> CONFIG.matcher(path).find() || EndpointCandidate.isDynamic(path))
                .forEach(paths::add);
        for (String path : paths.stream().limit(30).toList()) out.append("- `").append(path).append("`\n");
        omitted(out, paths.size(), 30);

        out.append("## Protocol hints\n\n");
        for (String hint : result.protocolHints()) out.append("- `").append(hint).append("`\n");
        omitted(out, result.protocolHints().size(), Integer.MAX_VALUE);
        appendSuggestions(out, candidates);
        return out.toString();
    }

    private static void omitted(StringBuilder out, int total, int limit) {
        if (total == 0) out.append("None found.\n");
        if (total > limit) out.append("\n_").append(total - limit).append(" items omitted from this summary._\n");
        out.append('\n');
    }

    private static void appendSuggestions(StringBuilder out, List<EndpointCandidate> candidates) {
        List<EndpointCandidate> supported = candidates.stream().filter(EndpointCandidate::localTestPossible).toList();
        out.append("## Suggested hosts entries\n\n");
        List<String> hosts = supported.stream().map(c -> c.uri().getHost()).distinct()
                .filter(UrlExtractor::isDomain).limit(3).toList();
        if (hosts.isEmpty()) out.append("None.\n\n");
        else {
            out.append("Local HTTP test examples only. No system settings were changed.\n\n```txt\n");
            for (String host : hosts) out.append("127.0.0.1 ").append(host).append('\n');
            out.append("```\n\n");
        }
        out.append("## Suggested OpenTheDoor config\n\n");
        if (supported.isEmpty()) {
            out.append("No listener suggested. A suitable cleartext HTTP URL with an explicit port is required. ")
                    .append("HTTPS and WSS require TLS.\n");
        } else {
            EndpointCandidate example = supported.getFirst();
            out.append("Local test hypothesis based on `").append(example.url()).append("`.\n\n")
                    .append("```properties\nmode=http-listen\nhost=127.0.0.1\nport=").append(example.uri().getPort())
                    .append("\nmockDir=mocks\nsavePackets=false\nlogDir=logs\n```\n");
        }
    }

    static void write(Path input, Path output, String markdown) throws IOException {
        Path target = output.toAbsolutePath().normalize();
        if (target.getParent() == null) throw new IOException("Invalid report path");
        for (Path path = target; path != null; path = path.getParent()) {
            if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
                BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (attrs.isSymbolicLink() || attrs.isOther()) throw new IOException("Report path contains a link");
            }
        }
        if (input != null && (target.equals(input.normalize())
                || (Files.exists(target) && Files.exists(input) && Files.isSameFile(input, target)))) {
            throw new IOException("Report cannot overwrite the input archive");
        }
        String name = target.getFileName().toString().toLowerCase(Locale.ROOT);
        if ((Files.exists(target) && !Files.isRegularFile(target))
                || !(name.endsWith(".md") || name.endsWith(".markdown") || name.endsWith(".txt"))) {
            throw new IOException("Choose a Markdown or text file for the report");
        }
        Files.createDirectories(target.getParent());
        Path temporary = Files.createTempFile(target.getParent(), ".otd-", ".tmp");
        try {
            Files.writeString(temporary, markdown);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
