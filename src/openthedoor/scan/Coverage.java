package openthedoor.scan;

import java.util.*;
import openthedoor.scan.Analysis.*;

/** Disjoint structural outcomes. A generic string pass is never structural validation. */
public record Coverage(int inventoried,int analyzed,int partial,int ignored,int unsupported,int invalid,
                       int recognized,int fragments,int backends,int thirdParty,List<String> missing,List<String> disabled) {
    private static final Set<String> INVALID=Set.of("INVALID_STRUCTURE","OUT_OF_FILE","MALFORMED");
    private static final Set<String> EXTERNAL=Set.of("THIRD_PARTY","ADS","TELEMETRY","ANALYTICS","UNITY","ANDROID_SDK","CRASH","SYSTEM");
    public static boolean priority(Endpoint e) {
        return Set.of("BACKEND","LOGIN","API").contains(e.category()) && !"LOW".equals(e.confidence());
    }
    public static Coverage of(Analysis data) {
        if(data==null) return new Coverage(0,0,0,0,0,0,0,0,0,0,List.of(),List.of());
        Set<String> invalid=new HashSet<>(), warnings=new HashSet<>(), unknown=new HashSet<>();
        Set<String> missing=new TreeSet<>(), disabled=new TreeSet<>();
        int fragments=0;
        for(var f:data.facts()) switch(f.kind()) {
            case "WARNING" -> {
                if(INVALID.contains(f.key())) invalid.add(f.path());
                else if(f.key().startsWith("UNSUPPORTED_") || f.key().equals("IL2CPP_LAYOUT")) unknown.add(f.path());
                else if(!"budget".equals(f.key()) && !"aapt2".equals(f.analyzer())) warnings.add(f.path());
            }
            case "FRAGMENT" -> fragments++;
            case "SCOPE" -> disabled.add(f.key());
            default -> {}
        }
        int full=0,partial=0,ignored=0,unsupported=0,bad=0,recognized=0;
        for(var a:data.artifacts()) {
            if(invalid.contains(a.path())) bad++;
            else if(disabled.contains("METADATA")) ignored++;
            else if(unknown.contains(a.path()) || a.support().equals("UNSUPPORTED") || a.support().equals("RECOGNIZED")) {
                unsupported++;
                missing.add(a.format());
                if(!"UNSUPPORTED".equals(a.support())) recognized++;
            } else if(warnings.contains(a.path()) || !Set.of("STRUCTURE","DEEP").contains(a.support())) partial++;
            else full++;
        }
        int backend=0,third=0;
        for(var e:data.endpoints()) {
            if(e.category().equals("BACKEND")) backend++;
            if(EXTERNAL.contains(e.category())) third++;
        }
        return new Coverage(data.artifacts().size(),full,partial,ignored,unsupported,bad,recognized,
                fragments,backend,third,List.copyOf(missing),List.copyOf(disabled));
    }

    /** Do not merge competing identities from unrelated embedded clients. */
    public static String value(Analysis data,String... keys) {
        for(String key:keys) {
            var values=data.facts().stream().filter(f->f.kind().equals("METADATA") && f.key().equals(key))
                    .map(Fact::value).filter(s->!s.isBlank() && !s.startsWith("@")).distinct().limit(2).toList();
            if(values.size()>1) return "";
            if(!values.isEmpty()) return values.getFirst();
        }
        return "";
    }
    public static String name(Analysis data) {return value(data,"android.label.resolved","android.label","android.package","aapt2.label");}
    public static String version(Analysis data) {return value(data,"android.versionName.resolved","android.versionName","aapt2.versionName","cli.assemblyVersion");}

    /** A display hint only. The caller must separately establish the installed package, version and UID. */
    public static String androidLabel(Analysis data,String packageName,int versionCode) {
        if(packageName.isBlank() || versionCode<0) return "";
        var manifests=new HashSet<String>();
        if(data.format().equals("APK")) manifests.add("AndroidManifest.xml");
        else if(Set.of("XAPK","APKS","APKM").contains(data.format())) {
            for(var file:data.artifacts()) {
                if(file.format().equals("APK") && !file.path().contains("!/"))
                    manifests.add(file.path()+"!/AndroidManifest.xml");
            }
        } else return "";
        // A feature split or an embedded library can carry its own application label.
        for(var f:data.facts()) {
            if(f.kind().equals("METADATA") && f.key().equals("android.split")) manifests.remove(f.path());
        }
        if(manifests.size()!=1) return "";
        var manifest=manifests.iterator().next();
        var table=manifest.substring(0,manifest.length()-"AndroidManifest.xml".length())+"resources.arsc";
        var attrs=new HashMap<String,String>();
        for(var f:data.facts()) {
            if(Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
            if(f.kind().equals("WARNING") && f.path().equals(manifest) &&
                    (INVALID.contains(f.key()) || f.key().startsWith("OUT_OF_") || f.key().equals("FACT_LIMIT"))) return "";
            if(!f.kind().equals("METADATA") || !f.status().equals("CONFIRMED")) continue;
            boolean eligible=switch(f.key()) {
                case "android.package","android.versionCode","android.versionCodeMajor","android.label" ->
                        f.path().equals(manifest);
                case "android.label.resolved" -> f.path().equals(table) && f.context().startsWith(manifest+" @");
                case "aapt2.package","aapt2.versionCode","aapt2.label" ->
                        data.format().equals("APK") && f.path().equals("@") && f.analyzer().equals("aapt2");
                default -> false;
            };
            if(eligible && attrs.putIfAbsent(f.key(),f.value())!=null) return "";
        }
        String code=Integer.toString(versionCode);
        if(!packageName.equals(attrs.get("android.package")) || !code.equals(attrs.get("android.versionCode"))
                || !attrs.getOrDefault("android.versionCodeMajor","0").equals("0")) return "";
        String label=attrs.getOrDefault("android.label","");
        if(label.startsWith("@")) label=attrs.getOrDefault("android.label.resolved","");
        if(attrs.containsKey("aapt2.label")) {
            String sdk=attrs.get("aapt2.label");
            if(!packageName.equals(attrs.get("aapt2.package")) || !code.equals(attrs.get("aapt2.versionCode"))
                    || !label.isBlank() && !label.equals(sdk)) return "";
            label=sdk;
        }
        if(label.length()>128 || label.matches("(?s).*[\\p{Cc}\\p{Cf}\\p{Cs}\\p{Zl}\\p{Zp}\\uFFFD].*")) return "";
        label=label.strip();
        return label.startsWith("@") || label.startsWith("?") || label.equals(packageName) ? "" : label;
    }
}
