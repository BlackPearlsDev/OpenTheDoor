package openthedoor.scan.signals;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Tokenizes bounded text windows. URI validates syntax without a DNS lookup. */
final class AddressProbe {
    private AddressProbe() {}

    private static final Pattern URI_TOKEN = Pattern.compile(
            "(?i)(https?|wss?|tcp|udp|mqtts?|grpcs?|amqps?|rtmps?|ftps?|sftp):(?:\\\\?/){2}[^\\s\"'<>\\x60,|{}()]++");
    private static final Pattern BARE = Pattern.compile(
            "(?i)(?<![\\p{L}\\p{M}\\p{N}._@/\\\\%:-])(?:\\[[0-9a-f:.]{2,45}\\](?::[0-9]++)?|[a-z0-9.:-]++)"
                    + "(?![\\p{L}\\p{M}\\p{N}._@%:-])");
    private static final Pattern ROUTE = Pattern.compile(
            "(?i)(?<![\\p{L}\\p{M}\\p{N}._/\\\\:-])/(?:api|v[0-9]{1,3}|graphql|rpc|rest)(?:/[a-z0-9_{}~%/-]{1,180})?(?![\\p{L}\\p{M}\\p{N}./\\\\_-])");
    private static final Pattern LABEL = Pattern.compile("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?");
    private static final Pattern SENSITIVE_SEGMENT = Pattern.compile(
            "(?i)(/(?:access[-_]?token|token|password|passwd|api[-_]?key|secret|session[-_]?id|bearer)[/=])[^/]+");
    private static final Pattern OPAQUE_SEGMENT = Pattern.compile("(?<=/)[a-zA-Z0-9_-]{32,}+");
    private static final Pattern CODE_PREFIX = Pattern.compile(
            "(?i)^(?:androidx?|java|javax|kotlinx?|dalvik|flash|vnd|window|document|navigator|resources|properties"
                    + "|unityengine|system|cordova|regex|stringbuilder|org\\.apache|org\\.json|com\\.(?:android|google\\.(?:android|gms|firebase)"
                    + "|facebook|unity3d|amazon\\.android))\\.");
    // Plain tokens are ambiguous with file names and class names. Full URIs use their own syntax.
    private static final Set<String> SUFFIXES = Set.of(("com org net mobi info biz app cloud online xyz invalid"
            + " local example test localhost network tech game games live site world museum travel shop dev internal lan home arpa"
            + " studio space fun website digital systems software services agency education store today solutions zone"
            + " global pro name social club company team top media email support one art center finance"
            + " video host hosting technology link design work rocks chat news download international"
            + " academy computer engineering tools expert community ninja events io co me tv jp uk de fr us ca cn hk kr"
            + " ru br in au nl se no fi dk pl it es eu ch be nz ai gg id ie sg pt za at cz hu sk vn tr lu il th cl mx tw"
            + " md cc ly by ua is ar ph sa ae bg ec uy cy gr ke lt my rs pw ro si ee lv hr").split(" "));

    record Address(String value, String host, Integer port, String transport, String kind) {}

    @FunctionalInterface interface Visitor {
        void found(Address address, int from, int to, String field);
    }

    /** Occurrences have indices in the original UTF-16 Java string, including escaped JSON slashes. */
    static void scan(String input,int minimum,int maximum,String context,Visitor visitor) {
        if (input.indexOf('.') < 0 && input.indexOf(':') < 0 && input.indexOf('/') < 0
                && (input.length()<9 || !input.toLowerCase(Locale.ROOT).contains("localhost"))) return;
        String remainder = input;
        if (input.contains("://") || input.contains(":\\/\\/")) {
            var match = URI_TOKEN.matcher(input);
            StringBuilder blank = null;
            while (match.find()) {
                int from = match.start(), to = match.end();
                while (to > from && ".;!?".indexOf(input.charAt(to - 1)) >= 0) to--;
                if (to - from <= 2048 && schemeBoundary(input,from)) {
                    String raw = input.substring(from,to);
                    Address a = uri(raw.replace("\\/","/"));
                    if (a != null && from>=minimum && from<maximum) {
                        String field = networkField(field(input,from));
                        if (field.isEmpty()) field=networkField(context);
                        visitor.found(a,from,to,field);
                        if (!isIp(a.host) && a.host.contains(".")) {
                            int authority = raw.indexOf('/',raw.indexOf('/')+1)+1;
                            int start = raw.toLowerCase(Locale.ROOT).indexOf(a.host,authority);
                            int at=raw.indexOf('@',authority);
                            int end=raw.length();
                            for (char c : new char[]{'/','?','#'}) {
                                int pos=raw.indexOf(c,authority);
                                if (pos>=0) end=Math.min(end,pos);
                            }
                            if (at>=authority && at<end) start=at+1;
                            if (start>=authority) visitor.found(new Address(a.host,a.host,null,"UNKNOWN","DOMAIN"),
                                    from+start,from+start+a.host.length(),field);
                        }
                    }
                }
                // Suppress nested false positives in userinfo, query values, paths and rejected URIs.
                if (blank == null) blank = new StringBuilder(input);
                for (int i=from;i<match.end();i++) blank.setCharAt(i,' ');
            }
            if (blank!=null) remainder = blank.toString();
        }
        if (remainder.indexOf('/') >= 0) {
            var route = ROUTE.matcher(remainder);
            while (route.find()) {
                if (route.start()<minimum || route.start()>=maximum) continue;
                String value = route.group();
                String field = field(input,route.start());
                if (field.isEmpty()) field=context;
                if (field.equals("FILE") || field.equals("CODE_SYMBOL")
                        || value.indexOf('/',1)<0 && networkField(field).isEmpty()) continue;
                visitor.found(new Address(safePath(value),"",null,"UNKNOWN","ROUTE"),route.start(),route.end(),field);
            }
        }
        var token = BARE.matcher(remainder);
        while (token.find()) {
            int from = token.start(), to = token.end();
            if (to-from > 265 || to-from < 2) continue;
            String value = token.group().toLowerCase(Locale.ROOT);
            if (!value.contains(".") && !value.contains(":") && !value.equals("localhost")) continue;
            if (value.endsWith(".")) {
                to--;
                value=value.substring(0,value.length()-1);
            }
            if (value.startsWith(":") && !value.startsWith("::")) {
                value=value.substring(1);
                from++;
            }
            int colon = value.indexOf(':');
            if (colon>0 && !fieldHint(value.substring(0,colon)).isEmpty()) {
                from+=colon+1;
                value=value.substring(colon+1);
            }
            if (from<minimum || from>=maximum) continue;
            String field = field(input,from);
            if (field.isEmpty()) field=context;
            boolean explicit=!networkField(field).isEmpty();
            // The value of a generic "url" or "api" key can also be a local file.
            boolean hostField=field.equals("HOST") || field.equals("HOSTNAME") || field.equals("DOMAIN");
            Address a = bare(value,!hostField);
            if (a==null) continue;
            if (field.equals("VERSION") && a.port==null) continue;
            if (field.equals("FILE")) continue;
            // Do not recover a valid interior substring from an invalid surrounding IPv6 literal.
            if (a.kind.equals("IP") && !value.startsWith("[") && value.indexOf(':')>=0
                    && (from>0 && input.charAt(from-1)=='[' || to<input.length() && input.charAt(to)==']')) continue;
            if (!explicit && a.kind.equals("DOMAIN") && (CODE_PREFIX.matcher(a.host).find()
                    || to<input.length() && input.charAt(to)=='(')) field="CODE_SYMBOL";
            visitor.found(a,from,to,field);
        }
    }

    private static boolean schemeBoundary(String input,int start) {
        if (start==0) return true;
        char prior=input.charAt(start-1);
        if (!Character.isLetterOrDigit(prior) && "._+-".indexOf(prior)<0) return true;
        // A uniform padding run can directly precede an embedded URI. An identifier cannot.
        int i=start-1;
        while (i>0 && input.charAt(i-1)==prior) i--;
        return start-i>=4 && (i==0 || !Character.isJavaIdentifierPart(input.charAt(i-1)));
    }

    static Address parse(String clean) {
        if (clean.startsWith("/")) return new Address(clean,"",null,"UNKNOWN","ROUTE");
        return clean.contains("://") ? uri(clean) : bare(clean,false);
    }

    private static Address uri(String raw) {
        try {
            URI u = new URI(raw);
            String host = u.getHost();
            if (host==null || u.getRawAuthority().endsWith(":") || u.getPort()==0 || u.getPort()>65535) return null;
            if (u.getPort()!=-1 && u.getRawAuthority().length()-u.getRawAuthority().lastIndexOf(':')>6) return null;
            host=host.toLowerCase(Locale.ROOT);
            boolean singleLabel=LABEL.matcher(host).matches() && host.chars().anyMatch(Character::isLetter);
            if (!singleLabel && !isIp(host) && !domain(host,false)) return null;
            String scheme=u.getScheme().toLowerCase(Locale.ROOT);
            String path=u.getRawPath();
            int matrix = path.indexOf(';');
            if (matrix>=0) path=path.substring(0,matrix);
            Integer port=u.getPort()<0 ? null : u.getPort();
            String clean=scheme+"://"+host+(port==null ? "" : ":"+port)+safePath(path);
            String type = switch (scheme) {
                case "http", "https", "ws", "wss" -> "URL";
                default -> "URI";
            };
            return new Address(clean,host,port,scheme.toUpperCase(Locale.ROOT),type);
        } catch (IllegalArgumentException | URISyntaxException malformed) {
            return null;
        }
    }

    private static String safePath(String path) {
        return OPAQUE_SEGMENT.matcher(SENSITIVE_SEGMENT.matcher(path).replaceAll("$1REDACTED")).replaceAll("REDACTED");
    }

    private static Address bare(String value,boolean standalone) {
        int split = value.indexOf(':');
        String host = value;
        Integer port = null;
        if (value.startsWith("[")) {
            int bracket = value.indexOf(']');
            if (bracket<0 || (bracket+1<value.length() && value.charAt(bracket+1)!=':')) return null;
            split = bracket+1==value.length() ? -1 : bracket+1;
        } else if (split != value.lastIndexOf(':')) {
            split=-1;
        }
        if (split>=0) {
            String digits = value.substring(split+1);
            if (digits.isEmpty() || digits.length()>5 || !digits.chars().allMatch(Character::isDigit)) return null;
            int n=Integer.parseInt(digits);
            if (n<1 || n>65535) return null;
            port=n;
            host=value.substring(0,split);
        }
        boolean ip = isIp(host);
        if (!ip && !host.equals("localhost") && !domain(host,standalone)) return null;
        String kind=ip ? "IP" : port!=null || host.equals("localhost") ? "HOST" : "DOMAIN";
        return new Address(host+(port==null ? "" : ":"+port),host,port,"UNKNOWN",kind);
    }

    private static boolean domain(String host,boolean plain) {
        if (host.length()>253 || !host.contains(".") || host.endsWith(".")) return false;
        String suffix = host.substring(host.lastIndexOf('.')+1);
        if (suffix.length()<2 || suffix.length()>63 || !Character.isLetter(suffix.charAt(0))) return false;
        if (plain && !SUFFIXES.contains(suffix) && !suffix.startsWith("xn--")) return false;
        for (String part : host.split("\\.",-1)) if (!LABEL.matcher(part).matches()) return false;
        return true;
    }

    private static boolean isIp(String host) {
        if (host.indexOf(':')>=0) {
            if (host.indexOf(':')==host.lastIndexOf(':')) return false;
            if (host.length()>47 || host.indexOf('%')>=0) return false;
            if (host.indexOf('.')>=0 && !isIp(host.substring(host.lastIndexOf(':')+1,
                    host.endsWith("]") ? host.length()-1 : host.length()))) return false;
            String bracketed=host.startsWith("[") ? host : "["+host+"]";
            try { return new URI("http://"+bracketed).getHost()!=null; }
            catch (URISyntaxException malformed) { return false; }
        }
        if (host.isEmpty() || !Character.isDigit(host.charAt(0)) || host.length()>15) return false;
        String[] segments = host.split("\\.",-1);
        if (segments.length!=4) return false;
        for (String part : segments) {
            if (part.isEmpty() || part.length()>3 || part.length()>1 && part.startsWith("0")) return false;
            int number=0;
            for (int i=0;i<part.length();i++) {
                int digit=part.charAt(i)-'0';
                if (digit<0 || digit>9) return false;
                number=number*10+digit;
            }
            if (number>255) return false;
        }
        return true;
    }

    static String networkField(String field) {
        String name=field.toLowerCase(Locale.ROOT).replace("_","");
        return switch (name) {
            case "host", "hostname", "domain", "hostaddress", "server", "endpoint", "address", "socket", "gateway",
                    "api", "url", "uri", "route", "ip", "urlbase", "baseurl", "auth", "login" -> name.toUpperCase(Locale.ROOT);
            case "apiurl" -> "API";
            case "authurl" -> "AUTH";
            case "loginurl" -> "LOGIN";
            case "serverurl" -> "SERVER";
            default -> "";
        };
    }

    private static String fieldHint(String name) {
        return switch (name) {
            case "path", "file", "filename" -> "FILE";
            case "package", "namespace", "using", "import", "extends", "implements", "class", "new" -> "CODE_SYMBOL";
            case "version", "versionname", "build" -> "VERSION";
            default -> networkField(name);
        };
    }

    /** Keep a whitelisted field hint instead of copying adjacent private text. */
    private static String field(String input,int start) {
        int i=start-1;
        while (i>=0 && "\"' \t:=><".indexOf(input.charAt(i))>=0) i--;
        int end=i+1;
        while (i>=0 && end-i<=32 && (Character.isLetter(input.charAt(i)) || input.charAt(i)=='_')) i--;
        String name=input.substring(i+1,end).toLowerCase(Locale.ROOT).replace("_","");
        return i>=0 && "/.\\".indexOf(input.charAt(i))>=0 ? "" : fieldHint(name);
    }
}
