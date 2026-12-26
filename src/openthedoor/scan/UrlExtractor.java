package openthedoor.scan;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds static ASCII address strings without contacting hosts or resolving DNS. */
public final class UrlExtractor {
    private static final Pattern URL = Pattern.compile("(?i)(?:https?|wss?)://[A-Za-z0-9._~:/?#\\[\\]@!$&()*+;=%-]++");
    private static final String LABEL = "[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?";
    private static final Pattern DOMAIN = Pattern.compile("(?i)(?<![a-z0-9_.@-])(?:" + LABEL
            + "\\.){1,32}[a-z]{2,24}(?![a-z0-9_.-])");
    private static final Pattern PATH = Pattern.compile("(?i)(?<!/)/[A-Za-z0-9._~/%+-]{1,240}"
            + "\\.(?:json|xml|php|aspx|ashx|jsp|txt|swf|air|properties)\\b");
    private static final Pattern SECRET_SEGMENT = Pattern.compile(
            "(?i)(/(?:access[-_]?token|token|password|api[-_]?key|secret|session[-_]?id)[/=])[^/]+");
    private static final Set<String> TLDS = Set.of(
            "com", "net", "org", "mobi", "info", "biz", "io", "co", "me", "tv", "app", "dev", "cloud",
            "jp", "uk", "de", "fr", "us", "ca", "cn", "hk", "kr", "ru", "br", "in", "au", "nl", "se",
            "no", "fi", "dk", "pl", "it", "es", "eu", "ch", "be", "nz", "ai", "xyz", "online", "gg",
            "games", "game", "tech", "network", "live", "site", "world", "local", "test", "example", "invalid");
    private static final String[] PACKAGE_PREFIXES = {
            "android.", "java.", "javax.", "kotlin.", "kotlinx.", "dalvik.", "flash.", "vnd.", "window.",
            "document.", "navigator.", "resources.", "properties.", "androidx.", "cordova.", "regex.",
            "stringbuilder.", "com.android.", "com.google.android.", "com.google.gms.", "com.google.firebase.",
            "com.facebook.", "com.unity3d.", "com.amazon.android.", "org.apache.", "org.json."
    };

    private UrlExtractor() {}

    public static Set<String> urls(String text) {
        Set<String> result = new TreeSet<>();
        Matcher matcher = URL.matcher(text);
        while (matcher.find()) {
            if (matcher.end() - matcher.start() > 2048) continue;
            String value = safeUrl(matcher.group());
            if (value != null) result.add(value);
        }
        return result;
    }

    /** Discard user info, queries and fragments before any value reaches a report or the UI. */
    static String safeUrl(String raw) {
        int end = raw.length();
        while (end > 0 && ".,;)}>'\"".indexOf(raw.charAt(end - 1)) >= 0) end--;
        try {
            URI uri = new URI(raw.substring(0, end));
            String host = uri.getHost();
            String scheme = uri.getScheme();
            if (scheme == null || host == null || uri.getRawAuthority().endsWith(":")
                    || uri.getPort() == 0 || uri.getPort() > 65535) return null;
            scheme = scheme.toLowerCase(Locale.ROOT);
            if (!scheme.equals("https") && !scheme.equals("http") && !scheme.equals("wss") && !scheme.equals("ws")) return null;
            host = host.toLowerCase(Locale.ROOT);
            if (!host.contains(".") && !host.equals("localhost") && !host.contains(":")) return null;
            String port = uri.getPort() < 0 ? "" : ":" + uri.getPort();
            String path = uri.getRawPath();
            int matrix = path.indexOf(';');
            if (matrix >= 0) path = path.substring(0, matrix);
            return scheme + "://" + host + port + SECRET_SEGMENT.matcher(path).replaceAll("$1REDACTED");
        } catch (URISyntaxException ignored) {
            return null;
        }
    }

    public static Set<String> domains(String text) {
        Set<String> result = new TreeSet<>();
        for (String url : urls(text)) {
            String host = URI.create(url).getHost();
            if (isDomain(host)) result.add(host);
        }
        result.addAll(bareDomains(withoutUrls(text)));
        return result;
    }

    public static Set<String> paths(String text) {
        Set<String> paths = barePaths(withoutUrls(text));
        for (String url : urls(text)) paths.addAll(barePaths(URI.create(url).getRawPath()));
        return paths;
    }

    static boolean isDomain(String host) {
        return host.contains(".") && !host.contains(":") && !Character.isDigit(host.charAt(host.length() - 1));
    }

    // Do not interpret e.g. query parameters as additional domain names or standalone paths.
    static String withoutUrls(String text) {
        return URL.matcher(text).replaceAll(" ");
    }

    static Set<String> bareDomains(String text) {
        Set<String> result = new TreeSet<>();
        Matcher matcher = DOMAIN.matcher(text);
        while (matcher.find()) {
            if (matcher.end() - matcher.start() > 253) continue;
            String lower = matcher.group().toLowerCase(Locale.ROOT);
            if (!TLDS.contains(lower.substring(lower.lastIndexOf('.') + 1))) continue;
            boolean code = false;
            for (String prefix : PACKAGE_PREFIXES) {
                if (lower.startsWith(prefix)) { code = true; break; }
            }
            if (!code) result.add(lower);
        }
        return result;
    }

    static Set<String> barePaths(String text) {
        Set<String> result = new TreeSet<>();
        Matcher matcher = PATH.matcher(text);
        while (matcher.find()) result.add(matcher.group());
        return result;
    }
}
