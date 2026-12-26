package openthedoor.scan;

import java.net.URI;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Ranking of static evidence, never a claim that a server responded. */
record EndpointCandidate(String url, URI uri, int score, String reason, boolean localTestPossible) {
    private static final Set<String> REFERENCES = Set.of(
            "adobe.com", "schemas.android.com", "schema.org", "purl.org", "w3.org", "developer.android.com",
            "developers.facebook.com", "wikipedia.org", "github.com", "apache.org", "iana.org",
            "ecma-international.org", "microsoft.com", "monotype.com", "verisign.com", "goo.gl");
    private static final Set<String> THIRD_PARTIES = Set.of(
            "facebook.com", "fbcdn.net", "doubleclick.net", "googlesyndication.com", "admob.com", "tapjoy.com",
            "playhaven.com", "amazon-adsystem.com", "millennialmedia.com", "mmedia.com", "chartboost.com",
            "flurry.com", "onesignal.com", "app-measurement.com", "google-analytics.com", "firebase.google.com",
            "pushwoosh.com", "adjust.com", "adjust.net", "adjust.world", "rollbar.com", "paypal.com",
            "twitter.com", "googleapis.com", "google.com", "login.live.com", "login.yahoo.com", "gstatic.com",
            "amazon.com", "linkedin.com", "googletagmanager.com");
    private static final Set<String> CDNS = Set.of("cloudfront.net", "amazonaws.com", "netdna-cdn.com");
    private static final Pattern BACKEND = Pattern.compile(
            "(?:^|[./_-])(?:api|gateway|server|login|auth|session|config|endpoint|proxy|patch|update|live|resource|connection)\\d*(?:[./_-]|$)");
    private static final Pattern TRACKING = Pattern.compile(
            "(?:^|[./_-])(?:ads|adserver|analytics|tracking|measurement|billing|purchase|wallet|iap|recaptcha)(?:[./_-]|$)");
    private static final Pattern LOCAL = Pattern.compile("(?:127|10|192\\.168|172\\.(?:1[6-9]|2\\d|3[01]))\\.[\\d.]+");
    private static final Pattern DYNAMIC = Pattern.compile("(?i).*\\.(?:php|jsp|aspx|ashx)$");

    static EndpointCandidate from(String url) {
        URI uri = URI.create(url);
        String host = uri.getHost();
        String path = uri.getRawPath().toLowerCase(Locale.ROOT);
        String signal = host + path;
        if (matches(host, REFERENCES) || host.startsWith("crl.") || host.startsWith("ocsp.")
                || path.contains("/docs/") || path.contains("/schema") || path.endsWith(".dtd")) {
            return new EndpointCandidate(url, uri, 10, "reference or documentation", false);
        }
        if (matches(host, THIRD_PARTIES) || TRACKING.matcher(signal).find()) {
            return new EndpointCandidate(url, uri, 15, "possible third-party service or telemetry", false);
        }
        if (isCdnHost(host)) return new EndpointCandidate(url, uri, 45, "possible CDN or resource host", false);

        boolean local = host.equals("localhost") || host.equals("[::1]") || LOCAL.matcher(host).matches();
        boolean keyword = BACKEND.matcher(signal).find();
        boolean structured = path.endsWith(".json") || path.endsWith(".xml") || path.endsWith(".properties");
        int score = 35 + (local ? 35 : 0) + (keyword ? 30 : 0) + (isDynamic(path) ? 20 : structured ? 15 : 0);
        String reason = local ? "local or private address" : keyword ? "possible API or service route"
                : structured ? "configuration or resource file" : isDynamic(path) ? "dynamic HTTP route" : "URL literal";
        // Never assume a nonstandard port means raw TCP, or that a cleartext listener implements TLS.
        boolean supported = "http".equals(uri.getScheme()) && uri.getPort() > 0 && uri.getPort() != 443 && score >= 60;
        return new EndpointCandidate(url, uri, score, reason, supported);
    }

    private static boolean matches(String host, Set<String> suffixes) {
        for (String suffix : suffixes) if (host.equals(suffix) || host.endsWith("." + suffix)) return true;
        return false;
    }

    static boolean isCdnHost(String host) { return host.startsWith("cdn.") || matches(host, CDNS); }
    static boolean isDynamic(String path) { return DYNAMIC.matcher(path).matches(); }

    String confidence() {
        return score >= 85 ? "HIGH" : score >= 60 ? "MEDIUM" : "LOW";
    }
}
