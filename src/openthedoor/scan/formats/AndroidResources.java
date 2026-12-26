package openthedoor.scan.formats;

import openthedoor.scan.Analysis.*;
import openthedoor.scan.Modules.Sink;

import java.util.*;

/** Relate already inspected members. Never open a path taken from a resource. */
final class AndroidResources {
    private static final Set<String> INVALID=Set.of("INVALID_STRUCTURE","OUT_OF_FILE","OUT_OF_WINDOW",
            "UNSUPPORTED_XML","FACT_LIMIT");
    private static final Set<String> REFERENCES=Set.of("android.label","android.versionName",
            "android.networkSecurityConfig","android.usesCleartextTraffic","android.metadataResource",
            "android.intent.host","android.intent.scheme","android.cleartextTrafficPermitted",
            "android.includeSubdomains","android.certificates.src","android.domain");
    private static final int MAX_HOPS=16;

    private AndroidResources() {}

    private static String owner(String path) {
        int split=path.lastIndexOf("!/");
        return split<0?"@":path.substring(0,split);
    }
    private static String member(String apk,String path) {
        return apk.equals("@")?path:apk+"!/"+path;
    }
    private record Group(String parent,String pkg,String version,String major) {}
    private record Value(String name,String id,String config,String kind,Fact source) {}

    private static final class Apk {
        final String path,manifest,table;
        final Map<String,String> attrs=new HashMap<>();
        final List<Fact> references=new ArrayList<>(),resources=new ArrayList<>();
        final Map<String,String> packages=new HashMap<>();
        final Map<String,Fact> configs=new HashMap<>();
        Apk(String path) {
            this.path=path;
            manifest=member(path,"AndroidManifest.xml");
            table=member(path,"resources.arsc");
        }

        void collect(Fact f) {
            if(f.path().equals(manifest) && Set.of("android.package","android.versionCode","android.versionCodeMajor",
                    "android.split","android.configForSplit","xml.root").contains(f.key())) {
                attrs.merge(f.key(),f.value(),(a,b)->"");
            }
            if(f.path().equals(table)) {
                if(f.key().equals("android.resourcePackage"))
                    packages.merge(f.context(),f.value(),(a,b)->"");
                if(f.key().equals("android.resource")) resources.add(f);
            } else {
                if(f.key().equals("xml.root") && f.value().equals("network-security-config")) configs.put(f.path(),f);
                if(f.value().startsWith("@") && REFERENCES.contains(f.key())) references.add(f);
            }
        }

        Group group() {
            String pkg=attrs.getOrDefault("android.package","");
            String version=attrs.getOrDefault("android.versionCode","");
            String major=attrs.getOrDefault("android.versionCodeMajor","0");
            if(path.equals("@") || !pkg.matches("[A-Za-z0-9_.]{1,255}") || !version.matches("[0-9]{1,10}")
                    || !major.matches("[0-9]{1,10}")) return null;
            return new Group(owner(path),pkg,version,major);
        }
    }

    static void resolve(List<Artifact> files,List<Fact> facts,Sink sink) {
        var apks=new LinkedHashMap<String,Apk>();
        for(Artifact file:files) {
            Input.cancel();
            if(file.format().equals("APK")) apks.put(file.path(),new Apk(file.path()));
        }
        if(apks.isEmpty()) return;
        var invalid=new HashSet<String>();
        for(Fact f:facts) {
            Input.cancel();
            // A table publishes only validated entries after all default rows were checked.
            if(f.kind().equals("WARNING") && (INVALID.contains(f.key()) ||
                    (f.key().equals("ROW_LIMIT") && !f.value().equals("ARSC")))) invalid.add(f.path());
        }
        for(Fact f:facts) {
            Input.cancel();
            if(!f.kind().equals("METADATA") || invalid.contains(f.path())) continue;
            Apk apk=apks.get(owner(f.path()));
            if(apk!=null) apk.collect(f);
        }
        var groups=new LinkedHashMap<Group,List<Apk>>();
        for(Apk apk:apks.values()) {
            if(!"manifest".equals(apk.attrs.get("xml.root"))) continue;
            Group group=apk.group();
            if(group!=null) groups.computeIfAbsent(group,k->new ArrayList<>()).add(apk);
            else if(!link(List.of(apk),sink)) return;
        }
        for(List<Apk> group:groups.values()) {
            Input.cancel();
            if(coherent(group)) {
                if(!link(group,sink)) return;
            } else {
                for(Apk apk:group) if(!link(List.of(apk),sink)) return;
            }
        }
    }

    private static boolean coherent(List<Apk> group) {
        if(group.size()<2) return true;
        Set<String> splits=new HashSet<>();
        for(Apk apk:group) {
            String split=apk.attrs.get("android.split");
            if(split!=null && !split.matches("[A-Za-z0-9_.]{1,255}")) return false;
            if(!splits.add(split)) return false;
        }
        if(!splits.contains(null)) return false; // Exactly one base manifest.
        for(Apk apk:group) {
            String parent=apk.attrs.get("android.configForSplit");
            if(parent!=null && !splits.contains(parent)) return false;
        }
        return true;
    }

    private static boolean link(List<Apk> group,Sink sink) {
        var index=new Index();
        for(Apk apk:group) {
            String pkg=apk.attrs.get("android.package");
            if(pkg==null || pkg.isBlank()) continue;
            for(Fact fact:apk.resources) {
                Input.cancel();
                String[] parts=fact.context().split(" ",5);
                if(parts.length!=5 || !parts[0].matches("0x[0-9a-f]{7,8}")) continue;
                String id=parts[0];
                if(!pkg.equals(apk.packages.get("ARSC "+id.substring(2,id.length()-6)))) continue;
                Value value=new Value(parts[1],"@"+id,parts[2],parts[3],fact);
                index.put(value.id,value);
                index.put("@"+value.name,value);
            }
            index.configs.putAll(apk.configs);
        }
        for(Apk apk:group) for(Fact f:apk.references) {
            Input.cancel();
            if(!apk.manifest.equals(f.path()) && !apk.configs.containsKey(f.path())) continue;
            if(!index.resolve(f,sink)) return false;
        }
        return true;
    }

    private static final class Index {
        final Map<String,Fact> configs=new HashMap<>();
        final Map<String,Value> values=new HashMap<>();
        final Set<String> ambiguous=new HashSet<>();
        void put(String key,Value entry) {
            if(!entry.config.equals("default")) return;
            if(values.putIfAbsent(key,entry)!=null) ambiguous.add(key);
        }

        boolean resolve(Fact ref,Sink sink) {
            String id=ref.value(),apk=owner(ref.path());
            Set<String> chain=new LinkedHashSet<>();
            boolean cross=false;
            for(int i=0;i<MAX_HOPS;i++) {
                Input.cancel();
                if(!chain.add(id)) return warning(ref,"RESOURCE_CYCLE",sink);
                if(ambiguous.contains(id)) return warning(ref,"RESOURCE_AMBIGUOUS",sink);
                Value entry=values.get(id);
                if(entry==null) return warning(ref,"RESOURCE_UNRESOLVED",sink);
                Fact target=entry.source;
                cross|=!apk.equals(owner(target.path()));
                if(entry.kind.equals("ref")) {
                    id=target.value();
                    continue;
                }
                String context=ref.path()+" @"+ref.offset()+" "+String.join(" → ",chain)+" "+entry.name;
                String status=cross?"LIKELY":"CONFIRMED";
                boolean network=ref.key().equals("android.networkSecurityConfig");
                if(network && !entry.name.startsWith("xml/")) return warning(ref,"RESOURCE_UNRESOLVED",sink);
                if(!sink.add(new Fact("METADATA",ref.key()+".resolved",target.value(),target.path(),
                        target.offset(),target.length(),target.encoding(),context,status))) return false;
                if(network) {
                    String path=target.value();
                    if(!path.matches("res/(?:[A-Za-z0-9_+-]+/)?[A-Za-z0-9_.-]+\\.xml"))
                        return warning(ref,"RESOURCE_UNRESOLVED",sink);
                    Fact root=configs.get(member(owner(target.path()),path));
                    if(root==null) return warning(ref,"RESOURCE_UNRESOLVED",sink);
                    return sink.add(new Fact("METADATA","android.networkSecurityXml",path,root.path(),
                            root.offset(),root.length(),root.encoding(),context,status));
                }
                return true;
            }
            return warning(ref,"RESOURCE_UNRESOLVED",sink);
        }

        boolean warning(Fact ref,String code,Sink sink) {
            return sink.add(new Fact("WARNING",code,ref.value(),ref.path(),ref.offset(),ref.length(),
                    ref.encoding(),ref.key(),"UNKNOWN"));
        }
    }
}
