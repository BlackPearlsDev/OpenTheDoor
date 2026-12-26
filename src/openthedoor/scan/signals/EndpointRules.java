package openthedoor.scan.signals;

import openthedoor.scan.Analysis.Endpoint;
import openthedoor.scan.Analysis.Fact;
import openthedoor.scan.Analysis.Options;
import openthedoor.scan.signals.AddressProbe.Address;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Data-only catalogue, plus a bounded list of literal rules supplied by the workspace. */
final class EndpointRules {
    private record Rule(String category,Set<String> tokens) {
        Rule(String category,String... tokens) { this(category,Set.of(tokens)); }
    }

    private static final List<Rule> HOSTS=List.of(
            new Rule("REFERENCE","w3.org","schemas.android.com","schema.org","developer.android.com","wikipedia.org",
                    "github.com","apache.org","iana.org","ecma-international.org","purl.org","developers.facebook.com",
                    "docs.unity.com","docs.unity3d.com","developers.google.com","learn.microsoft.com","docs.sentry.io"),
            new Rule("SYSTEM","msftconnecttest.com","msftncsi.com","connectivitycheck.gstatic.com",
                    "connectivitycheck.android.com","captive.apple.com"),
            new Rule("CRASH","crashlytics.com","firebasecrashlytics.googleapis.com","ingest.sentry.io","rollbar.com"),
            new Rule("ANDROID_SDK","playintegrity.googleapis.com","androidpublisher.googleapis.com","android.googleapis.com"),
            new Rule("UNITY","services.api.unity.com","unity3d.com"),
            new Rule("ADS","doubleclick.net","googlesyndication.com","admob.com","tapjoy.com","chartboost.com",
                    "amazon-adsystem.com","millennialmedia.com"),
            new Rule("ANALYTICS","google-analytics.com","app-measurement.com","adjust.com","flurry.com","googletagmanager.com"),
            new Rule("TELEMETRY","telemetry.microsoft.com"),
            new Rule("THIRD_PARTY","firebase.google.com","googleapis.com","google.com","gstatic.com","facebook.com",
                    "fbcdn.net","onesignal.com","pushwoosh.com","paypal.com","twitter.com","linkedin.com"),
            new Rule("CDN","cloudfront.net","netdna-cdn.com","akamai.net","fastly.net")
    );

    private static final List<Rule> LABELS=List.of(
            new Rule("REFERENCE","reference","documentation","docs","doc","schema","schemas","dtd","crl","ocsp"),
            new Rule("ADS","adserver","ads","admob","advertising","adservice"),
            new Rule("ANALYTICS","analytics","tracking","measurement","attribution"),
            new Rule("CRASH","crash","crashes","crashlytics","crashreport","crashreports","minidump"),
            new Rule("TELEMETRY","telemetry","metrics","diagnostics"),
            new Rule("LOGIN","auth","authenticate","authentication","login","signin","oauth","oauth2","sso","session"),
            new Rule("SIMULATION","simulation","simulator","sim","world","zone","match","matchmaking","realtime"),
            new Rule("UPDATE","updates","update","patch","patches","updater","patcher","upgrade"),
            new Rule("CDN","cdn","edgecache"),
            new Rule("CONFIG","config","configuration","settings","bootstrap","remoteconfig"),
            new Rule("CONTENT","assets","bundles","content","download","resources","media","static","images","files"),
            new Rule("API","api","graphql","rpc","rest","grpc"),
            new Rule("BACKEND","backend","server","gateway","lobby")
    );
    private static final Pattern TOKENS=Pattern.compile("[./_:-]++");
    private static final Pattern LOCAL=Pattern.compile(
            "(?:127|10|169\\.254|192\\.168|172\\.(?:1[6-9]|2\\d|3[01]))\\.[\\d.]+"
                    + "|\\[?(?:::1?|(?:0+:){7}0*1|f[cd][0-9a-f]{2}:[0-9a-f:]+|fe[89ab][0-9a-f]:[0-9a-f:]+)\\]?");
    private static final Pattern CONFIG=Pattern.compile("(?i)\\.(?:json|xml|cfg|config|ini|yaml|yml|properties)$");
    private static final Pattern DYNAMIC=Pattern.compile("\\.(?:php|aspx|ashx|jsp)$");
    private static final Pattern VERSION=Pattern.compile("v\\d{1,3}");
    private static final Pattern NUMBERED=Pattern.compile("\\d{1,3}$");

    private record Custom(String token,String category) {}
    private final List<Custom> signatures;
    private final Map<String,Set<String>> associated=new HashMap<>();

    EndpointRules(Options options) {
        signatures=options.signatures().lines().filter(line -> !line.isBlank()).map(line -> {
            String[] pair=line.split("=",2);
            return new Custom(pair[0].toLowerCase(Locale.ROOT),pair[1]);
        }).toList();
    }

    void library(Fact fact) {
        String name=(fact.key()+" "+fact.value()).toLowerCase(Locale.ROOT).replace('/','.');
        if (name.contains("analytics") || name.contains("appmeasurement")) associate(fact.path(),"ANALYTICS");
        if (name.contains("admob") || name.contains("google.android.gms.ads")) associate(fact.path(),"ADS");
        if (name.contains("crashlytics") || name.contains("sentry")) associate(fact.path(),"CRASH");
        if (name.contains("unityengine") || name.contains("unity.services")) associate(fact.path(),"UNITY");
        if (name.contains("com.google.android.play") || name.contains("com.android.billingclient"))
            associate(fact.path(),"ANDROID_SDK");
        if (name.contains("facebook") || name.contains("firebase") || name.contains("onesignal"))
            associate(fact.path(),"THIRD_PARTY");
    }

    private void associate(String path,String role) {
        associated.computeIfAbsent(path,unused -> new LinkedHashSet<>()).add(role);
    }

    static final class Evidence {
        final Address address;
        final Set<String> sources=new LinkedHashSet<>();
        final Set<String> fields=new LinkedHashSet<>();
        boolean config,structured;

        Evidence(Address address) { this.address=address; }

        void add(Fact fact) {
            sources.add(fact.path());
            // A string pool key isn't a semantic field and cannot corroborate a network role.
            String field=AddressProbe.networkField(fact.context());
            if (!field.isEmpty()) fields.add(field);
            config|=CONFIG.matcher(fact.path()).find();
        }

        void structured(Fact fact,String field) {
            if (!fact.kind().equals("METADATA")) return;
            structured=true;
            String semantic=AddressProbe.networkField(field);
            if (!semantic.isEmpty()) fields.add(semantic);
        }
    }

    private static Set<String> labels(String name) {
        Set<String> found=new LinkedHashSet<>();
        for (String token:TOKENS.split(name)) {
            found.add(token);
            if (token.length()>1 && Character.isDigit(token.charAt(token.length()-1)))
                found.add(NUMBERED.matcher(token).replaceFirst(""));
        }
        return found;
    }

    private static String role(Set<String> host,Set<String> route) {
        for (Rule rule:LABELS) for (String token:rule.tokens)
            if (host.contains(token) || route.contains(token)) return rule.category;
        return "";
    }

    private static String signature(String host) {
        for (Rule rule:HOSTS) for (String suffix:rule.tokens)
            if (host.equals(suffix) || host.endsWith("."+suffix)) return rule.category;
        return "";
    }

    Endpoint classify(Evidence evidence) {
        Address a=evidence.address;
        String host=a.host(), value=a.value().toLowerCase(Locale.ROOT);
        int start=value.indexOf("://");
        int slash=start<0 ? value.indexOf('/') : value.indexOf('/',start+3);
        String route=slash<0 ? "" : value.substring(slash);
        String category="";
        var reasons=new ArrayList<String>();
        int strength=0;
        for (Custom custom:signatures) if (value.contains(custom.token)) {
            category=custom.category;
            reasons.add("OVERRIDE");
            strength=3;
            break;
        }
        if (category.isEmpty() && (host.equals("localhost") || host.endsWith(".localhost")
                || host.endsWith(".local") || host.equals("0.0.0.0") || LOCAL.matcher(host).matches())) {
            category="LOCAL";
            reasons.add("LOCAL");
            strength=3;
        }
        if (category.isEmpty()) {
            category=signature(host);
            if (!category.isEmpty()) {
                reasons.add("SIGNATURE");
                strength=2;
            }
        }
        if (category.isEmpty()) {
            // Exclude the suffix. A .game domain alone says nothing about a backend.
            var hostLabels=labels(host.substring(0,Math.max(0,host.lastIndexOf('.'))));
            var routeLabels=labels(route);
            category=role(hostLabels,routeLabels);
            if (category.isEmpty()) {
                if (CONFIG.matcher(route).find()) category="CONFIG";
                else if (DYNAMIC.matcher(route).find()) category="DYNAMIC";
                else if (routeLabels.stream().anyMatch(t -> VERSION.matcher(t).matches())) category="API";
                if (!category.isEmpty()) reasons.add("ROUTE");
            } else {
                if (category.equals(role(hostLabels,Set.of()))) reasons.add("HOST");
                if (category.equals(role(Set.of(),routeLabels))) reasons.add("ROUTE");
            }
            strength=reasons.size();
        }
        // Words such as "game" and "play" often identify content or a public site.
        // Keep their literal observation, but require a network-specific field for a backend role.
        if (category.isEmpty() && evidence.fields.isEmpty()) {
            var hostLabels=labels(host.substring(0,Math.max(0,host.lastIndexOf('.'))));
            if (Set.of("game","play","master","proxy","endpoint").stream().anyMatch(hostLabels::contains))
                reasons.add("WEAK_CONTEXT");
        }
        if (!evidence.fields.isEmpty()) {
            if (category.isEmpty()) {
                if (evidence.fields.contains("AUTH") || evidence.fields.contains("LOGIN")) category="LOGIN";
                else if (evidence.fields.contains("API") || evidence.fields.contains("BASEURL")) category="API";
                else if (evidence.fields.contains("SERVER") || evidence.fields.contains("GATEWAY")
                        || evidence.fields.contains("SOCKET")) category="BACKEND";
            }
            reasons.add("FIELD");
            strength++;
        }
        for (String source:evidence.sources) {
            if (associated.getOrDefault(source,Set.of()).contains(category)) {
                reasons.add("LIBRARY");
                strength++;
                break;
            }
        }
        if (evidence.config) {
            reasons.add("CONFIG_FILE");
            strength++;
        }
        if (evidence.structured) {
            reasons.add("STRUCTURE");
            strength++;
        }
        if (a.port()!=null) reasons.add("PORT");
        if (evidence.sources.size()>1) {
            reasons.add("MULTIPLE_SOURCES");
            strength++;
        }
        if (reasons.isEmpty()) reasons.add("LITERAL");
        boolean unknown=category.isEmpty() || category.equals("UNKNOWN");
        String status=unknown ? "UNKNOWN" : strength>=2 ? "LIKELY" : "POSSIBLE";
        String confidence=unknown ? "LOW" : strength>=3 ? "HIGH" : strength>=2 ? "MEDIUM" : "LOW";
        return new Endpoint(a.value(),host,a.port(),a.transport(),unknown ? "UNKNOWN" : category,
                confidence,String.join(" ",reasons),status);
    }
}
