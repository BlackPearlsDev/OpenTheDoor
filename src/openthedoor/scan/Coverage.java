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
}
