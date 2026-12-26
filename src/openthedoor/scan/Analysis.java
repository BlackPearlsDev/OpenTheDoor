package openthedoor.scan;

import java.util.List;
import java.util.Set;

/** Portable, bounded analysis. Paths are virtual and relative. @ denotes the input itself. */
public record Analysis(String sha256, String format, int entries, long expandedBytes, long durationMs,
                       boolean limited, List<Artifact> artifacts, List<Fact> facts, List<Endpoint> endpoints) {
    public Analysis {
        artifacts=List.copyOf(artifacts);
        facts=List.copyOf(facts);
        endpoints=List.copyOf(endpoints);
    }

    public record Options(ScanLimits limits, int maxStrings, int minLength, boolean metadata, boolean engines,
                          boolean protocols, String signatures) {
        public static final Options DEFAULT=new Options(ScanLimits.DEFAULT,10000,4,true,true,true,"");
        public static final Set<String> CATEGORIES=Set.of("UNKNOWN","LOCAL","API","CONFIG","CDN","THIRD_PARTY",
                "REFERENCE","DYNAMIC","LOGIN","BACKEND","SIMULATION","UPDATE","TELEMETRY","ANALYTICS","ADS","CONTENT","UNITY","ANDROID_SDK","CRASH","SYSTEM");
        public Options {
            if (limits.maxFindings()>50000 || limits.maxEntries()>50000 || limits.maxTotalBytes()>(8L<<30)
                    || limits.maxEntryBytes()>(2L<<30) || maxStrings<0 || maxStrings>50000 || minLength<2
                    || minLength>128 || signatures.length()>5000 || signatures.lines().count()>50)
                throw new IllegalArgumentException("Invalid analysis limits");
            for (String line:signatures.lines().toList()) {
                if (line.isBlank()) continue;
                String[] pair=line.split("=",-1);
                if (pair.length!=2 || !pair[0].matches("[-a-zA-Z0-9._/]{2,80}") || !CATEGORIES.contains(pair[1]))
                    throw new IllegalArgumentException("Invalid signature");
            }
        }
    }

    public record Artifact(String path,String format,String category,String support,String cpu,long size,
                           long compressed,String sha256,String text,String hex,boolean interesting) {}
    public record Fact(String kind,String key,String value,String path,long offset,int length,String encoding,
                       String context,String status,String analyzer,String analyzerVersion) {
        public Fact(String kind,String key,String value,String path,long offset,int length,String encoding,
                    String context,String status) {
            this(kind,key,value,path,offset,length,encoding,context,status,"","");
        }
        public Fact by(String module,String version) {
            return new Fact(kind,key,value,path,offset,length,encoding,context,status,module,version);
        }
    }
    public record Endpoint(String value,String domain,Integer port,String transport,String category,
                           String confidence,String reason,String status) {}
}
