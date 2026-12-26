package openthedoor.storage;

import com.google.gson.Gson;
import openthedoor.scan.Analysis;
import openthedoor.scan.Analysis.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;

/** Only enumerated labels, numerical measurements and file digests leave the project by default. */
final class ReviewReport {
    private static final Gson JSON=new Gson();
    private static final Pattern SHA=Pattern.compile("[0-9a-f]{64}");
    private static final Set<String> LABELS=new HashSet<>();
    static {
        Collections.addAll(LABELS,("ARSC FRAGMENT SCOPE DISABLED AAPT2_DIFFERENCE AAPT2_ERROR ARSC_UNSUPPORTED RESOURCE_UNRESOLVED RESOURCE_AMBIGUOUS RESOURCE_CYCLE "+
                "IL2CPP_LAYOUT CLI_SIGNATURE CLI_ATTRIBUTE IL2CPP_LITERAL WEAK_CONTEXT BINARY_BOUNDARY CODE_SYMBOL "+
                "android.label android.resource android.label.resolved android.versionName.resolved android.networkSecurityConfig.resolved "+
                "android.resourcePackage android.resourcePackages android.networkSecurityXml cli.attribute cli.signature il2cpp.signature "+
                "aapt2.package aapt2.label aapt2.versionCode aapt2.versionName APK XAPK APKS APKM AAB OBB ZIP JAR CLASS DEX AXML ELF SO PE MZ EXE DLL .NET IL2CPP SWF AIR "+
                "JSON XML YAML INI PROPERTIES TEXT HTML AIR_XML UNITYFS GODOT_PACK ARCHIVE CONFIG CODE NATIVE MANIFEST ASSEMBLY "+
                "METADATA RESOURCE OTHER STRUCTURE RECOGNIZED PARTIAL UNSUPPORTED DEEP x86 x86-64 ARM ARM64 MIPS RISC-V PPC PPC64 "+
                "AnyCPU AMD64 x64 UNKNOWN LIBRARY ENGINE PROTOCOL WARNING METHOD NAMESPACE ENDPOINT STRING FILE ADDRESS SYMBOL "+
                "STRUCTURED ASCII UTF-8 UTF-16LE UTF-16BE UTF8 UTF16LE UTF16BE BINARY RAW DEX_STRING CLI_STRING "+
                "Unity Android Java Flash Godot Cocos2d HTML5 Electron Unknown TCP UDP HTTP HTTPS WS WSS WebSocket TLS MQTT MQTTS "+
                "AMF gRPC GRPC GRPCS MessagePack BSON CBOR GZIP ZLIB DEFLATE LZ4 Zstandard URL DOMAIN IPV4 IPV6 IP LOCAL URI ROUTE "+
                "CONFIRMED LIKELY POSSIBLE REFUTED LOW MEDIUM HIGH STREAM UNSUPPORTED_IL2CPP_VERSION UNSUPPORTED_DEX_VERSION "+
                "FIELD_OMITTED ROW_LIMIT ZIP_OBB_HINT UNSUPPORTED_XML TEXT_LIMIT TRUNCATED INVALID MALFORMED LIMIT PREFIX "+
                "OUT_OF_FILE OUT_OF_WINDOW INVALID_STRUCTURE FACT_LIMIT CLI_STREAM_LAYOUT CLI_TABLE PE_RVA UNSUPPORTED_CLASS_VERSION "+
                "ENGINE_ERROR CLASSIFIER_ERROR METADATA_ERROR STRINGS_ERROR METADATA_PREFIX prefix budget").split(" "));
        LABELS.addAll(List.of("Unity IL2CPP","Unity Mono","Android native","Unreal Engine","Adobe AIR","Protocol Buffers"));
        Collections.addAll(LABELS,("android.apkEntries android.domain android.package android.versionCode android.versionName android.abi "+
                "android.splitGroup android.split android.permission android.activity android.service android.minSdkVersion android.targetSdkVersion "+
                "android.nativeLibrary android.networkSecurityConfig archive.entries cli.assemblyVersion cli.cpu cli.flags cli.methods cli.types "+
                "cli.version cpu dex.classDefs dex.methodIds dex.stringIds dex.typeIds dex.version elf.bits elf.endian elf.type godot.build "+
                "godot.packVersion html.root il2cpp.images il2cpp.methods il2cpp.types il2cpp.version json.root jvm.constants jvm.major jvm.methods "+
                "obb.footerVersion pe.image pe.machine pe.sections swf.compression swf.frames swf.length swf.version text.charset unity.bundleRevision "+
                "unity.bundleVersion xml.root MUTF-8 UTF-16 HOST REFERENCE FIELD CONFIG_FILE PORT OVERRIDE LITERAL MULTIPLE_SOURCES SIGNATURE SHORT_LITERAL").split(" "));
        LABELS.addAll(Options.CATEGORIES);
    }
    static String label(String s) { return s!=null && LABELS.contains(s)?s:"UNKNOWN"; }
    private static final Set<String> NUMERIC=Set.of("cli.types","cli.methods","il2cpp.version","il2cpp.images","il2cpp.types",
            "il2cpp.methods","dex.version","dex.classDefs","dex.methodIds","elf.bits","jvm.major","jvm.methods","swf.version",
            "unity.bundleVersion","archive.entries","android.apkEntries","obb.footerVersion","godot.packVersion","pe.sections");
    private static final Set<String> ROLES=Set.of("PRIMARY?","RUNTIME","COMPONENT","ASSET");
    private static final Set<String> BUILDS=Set.of("AOT","CIL","JVM","NATIVE","SWF","DEX","UNKNOWN");

    private static String detail(Fact f) {
        if (f.kind().equals("METADATA") && NUMERIC.contains(f.key()) && f.value().matches("[0-9]{1,10}")) return f.value();
        if (f.kind().equals("ENGINE")) {
            String[] fields=f.value().split(" · ",3);
            if (fields.length>=2 && ROLES.contains(fields[0]) && BUILDS.contains(fields[1])) return fields[0]+" "+fields[1];
        }
        return "";
    }

    private static String hash(String sha) { return SHA.matcher(sha).matches()?sha:""; }

    @FunctionalInterface interface WriterAction { void write(Writer writer) throws IOException; }
    private static void create(Path dest,WriterAction action) throws IOException {
        Path path=dest.toAbsolutePath().normalize();
        WorkspaceFiles.rejectLinks(path);
        if (Files.exists(path,LinkOption.NOFOLLOW_LINKS)) throw new FileAlreadyExistsException("Choose a new report");
        Path temp=Files.createTempFile(path.getParent(),".otd-", ".partial");
        try {
            try (Writer out=Files.newBufferedWriter(temp,StandardCharsets.UTF_8)) { action.write(out); }
            Files.move(temp,path);
        } finally { Files.deleteIfExists(temp); }
    }

    private static String cell(String s) {
        String value=s.replaceAll("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]"," ");
        String trimmed=value.stripLeading();
        if (!trimmed.isEmpty() && "=+-@＝＋－＠".indexOf(trimmed.charAt(0))>=0) value="'"+value;
        return "\""+value.replace("\"","\"\"")+"\"";
    }
    static void strings(List<Fact> facts,Path dest,boolean raw) throws IOException {
        if (!dest.toString().toLowerCase(Locale.ROOT).endsWith(".csv")) throw new IOException("CSV required");
        create(dest,out->{
            out.write("file,category,offset,bytes,encoding"+(raw?",value":"")+"\r\n");
            Map<String,Integer> ids=new LinkedHashMap<>();
            for (var f:facts) {
                int id=ids.computeIfAbsent(f.path(),p->ids.size()+1);
                out.write("file-"+id+","+label(f.key())+","+f.offset()+","+f.length()+","+label(f.encoding())
                        +(raw?","+cell(f.value()):"")+"\r\n");
            }
        });
    }

    record Row(String kind,String ref,String file,String label,String status,long offset,int bytes,String encoding,
               String related,String sha256,long size,long compressed,String cpu,String group,Integer port,
               String analyzer,String analyzerVersion) {}
    static String analyzer(String s) {
        return s!=null && Set.of("openthedoor.formats","artifact","signals","aapt2").contains(s)?s:"UNKNOWN";
    }
    static String version(String id,String v) {
        if(v==null) return "";
        return switch(analyzer(id)){
            case "artifact","signals" -> v.equals("4")?v:"";
            case "openthedoor.formats" -> v.equals("2.0")?v:"";
            case "aapt2" -> v.matches("3[0-6]\\.[0-9]{1,3}\\.[0-9]{1,3}")?v:"";
            default -> "";
        };
    }
    @FunctionalInterface interface Rows { void add(Row row) throws IOException; }
    private final Analysis data;
    private final Map<String,String> fileIds=new HashMap<>();
    private final Map<String,String> addresses;
    private final Map<String,String> firstProof=new HashMap<>();
    private boolean modern;
    ReviewReport(Analysis data,Map<String,String> aliases) {
        this.data=data;
        addresses=aliases==null ? new HashMap<>():aliases;
        if (data==null) return;
        for (int i=0;i<data.facts().size();i++) {
            var f=data.facts().get(i);
            if(!analyzer(f.analyzer()).equals("UNKNOWN")) modern=true;
            if(f.kind().equals("ENDPOINT")) firstProof.putIfAbsent(f.value(),"proof-"+(i+1));
        }
        for (var a:data.artifacts()) fileIds.put(a.path(),"file-"+(fileIds.size()+1));
        if (aliases==null) for (var e:data.endpoints()) addresses.put(e.value(),"endpoint-"+(addresses.size()+1));
    }
    void files(Rows out) throws IOException {
        if (data==null) return;
        for (var a:data.artifacts()) {
            int i=a.path().lastIndexOf("!/");
            String parent=a.path().equals("@")?"":fileIds.getOrDefault(i<0?"@":a.path().substring(0,i),"");
            out.add(new Row("FILE",fileIds.get(a.path()),parent,label(a.format()),label(a.support()),-1,0,"","",
                    hash(a.sha256()),a.size(),a.compressed(),label(a.cpu()),label(a.category()),null,modern?"artifact":"UNKNOWN",modern?"4":""));
        }
    }
    void facts(Rows out) throws IOException {
        if (data==null) return;
        for (int i=0;i<data.facts().size();i++) {
            var f=data.facts().get(i);
            String key=label(f.key());
            if ("WARNING".equals(f.kind()) && key.equals("UNKNOWN")) key=label(f.value());
            String ref="ENDPOINT".equals(f.kind())?addresses.getOrDefault(f.value(),""):"";
            out.add(new Row(label(f.kind()),"proof-"+(i+1),fileIds.getOrDefault(f.path(),""),key,label(f.status()),
                    f.offset(),f.length(),label(f.encoding()),ref,"",-1,-1,"",detail(f),null,analyzer(f.analyzer()),version(f.analyzer(),f.analyzerVersion())));
        }
    }
    void endpoints(Rows out) throws IOException {
        if (data==null) return;
        for (var e:data.endpoints()) out.add(new Row("ROLE",addresses.getOrDefault(e.value(),""),"",label(e.category()),
                label(e.status()),-1,0,label(e.transport()),firstProof.getOrDefault(e.value(),""),"",-1,-1,"",
                label(e.confidence()),e.port(),modern?"signals":"UNKNOWN",modern?"4":""));
    }

    static void write(Analysis data,List<Inquiries.Inquiry> inquiries,Path dest,boolean fr) throws IOException {
        String ext=dest.getFileName().toString().toLowerCase(Locale.ROOT);
        if (!ext.matches(".*\\.(csv|json|md|html)$")) throw new IOException("Unsupported report extension");
        var report=new ReviewReport(data,null);
        var stats=new LinkedHashMap<String,Object>();
        stats.put("schema","openthedoor.analysis/2");
        stats.put("format",label(data.format()));
        stats.put("sha256",hash(data.sha256()));
        stats.put("files",data.artifacts().size());
        stats.put("expanded_bytes",data.expandedBytes());
        stats.put("analysis_ms",data.durationMs());
        stats.put("limited",data.limited());
        stats.put("observations",data.facts().size());
        stats.put("endpoints",data.endpoints().size());
        stats.put("warnings",data.facts().stream().filter(f->f.kind().equals("WARNING")).count());
        stats.put("partial_files",data.artifacts().stream().filter(f->f.support().equals("PARTIAL")).count());
        stats.put("unsupported",data.artifacts().stream().filter(f->f.support().equals("UNSUPPORTED")).count());
        String limit=fr?"Analyse statique bornée. Les adresses, noms et contenus restent privés. Une présence ne prouve aucun échange."
                :"Bounded static analysis. Addresses, names and contents are private. Presence does not prove communication.";
        String next=data.endpoints().isEmpty() ?
                (fr?"Examiner les fichiers partiels et les limites des lecteurs.":"Review partial files and reader limitations.") :
                (fr?"Comparer les sources indépendantes puis examiner les sessions autorisées déjà enregistrées."
                        :"Compare independent sources and review existing authorized recordings.");
        stats.put("limitations",limit);
        stats.put("recommendation",next);
        create(dest,out->{
            boolean json=ext.endsWith(".json"),csv=ext.endsWith(".csv"),html=ext.endsWith(".html");
            String name=fr?"Analyse du client":"Client analysis";
            if (json) out.write("{\"summary\":"+JSON.toJson(stats)+",\"rows\":[");
            else if (csv) out.write("kind,ref,file,label,status,offset,bytes,encoding,related,sha256,size,compressed,cpu,group,port\r\n");
            else {
                if (html) out.write("<!doctype html><html lang=\""+(fr?"fr":"en")+"\"><meta charset=\"utf-8\">"
                        +"<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; style-src 'unsafe-inline'\">"
                        +"<title>"+name+"</title><style>body{margin:4%;font:16px system-ui;color:#173451}pre{white-space:pre-wrap;"
                        +"overflow-wrap:anywhere;line-height:1.55}h1{color:#006d71}</style><h1>"+name+"</h1><pre>");
                else out.write("# "+name+"\n\n");
                out.write(label(data.format())+"   ·   SHA-256 "+hash(data.sha256())+"\n\n"
                        +data.artifacts().size()+(fr?" fichiers":" files")+"   ·   "+data.expandedBytes()+" B   ·   "
                        +data.durationMs()+" ms   ·   "+data.endpoints().size()+(fr?" adresses":" endpoints")+"   ·   "
                        +stats.get("warnings")+(fr?" avertissements":" warnings")+"\n\n"+limit+"\n\n"+next+"\n\n");
                if (data.limited()) out.write(fr?"Résultats partiels\n\n":"Partial inventory\n\n");
                out.write(stats.get("partial_files")+(fr?" fichiers partiellement lus et ":" partially read files and ")
                        +stats.get("unsupported")+(fr?" sans lecteur structurel.\n\n":" without a structural reader.\n\n"));
                out.write(fr?"La position @ compte les octets après décompression. Chaque alias relie une hypothèse à ses sources.\n\n"
                        :"Offsets after @ count decompressed bytes. Match aliases to follow each hypothesis back to its sources.\n\n");
                out.write(fr?"## Fichiers et empreintes\n\n":"## Files and fingerprints\n\n");
            }
            boolean[] first={true};
            Rows rows=r->{
                if (json) {
                    if (!first[0]) out.write(",");
                    out.write(JSON.toJson(r));
                    first[0]=false;
                } else if (csv) {
                    out.write(String.join(",",r.kind,r.ref,r.file,r.label,r.status,""+r.offset,""+r.bytes,r.encoding,r.related,
                            r.sha256,""+r.size,""+r.compressed,r.cpu,r.group,r.port==null?"":r.port.toString())+"\r\n");
                } else {
                    if (r.kind.equals("STRING") || r.kind.equals("METHOD") || r.kind.equals("CLASS")) return;
                    out.write("- "+r.ref+"   "+r.kind+"   "+r.label+"   "+r.status+"   "+r.group+"   "+r.file
                            +(r.offset>=0?" @"+r.offset+" +"+r.bytes:"")+"   "+r.encoding+"   "+r.related+"   "+r.cpu
                            +(r.port==null?"":"   port "+r.port)+(r.size<0?"":"   "+r.size+" B   "+r.sha256)+"\n");
                }
            };
            report.files(rows);
            if (!json && !csv) out.write(fr?"\n## Rôles possibles des adresses\n\n":"\n## Candidate endpoint roles\n\n");
            report.endpoints(rows);
            if (!json && !csv) out.write(fr?"\n## Technologies, observations et limites\n\n":"\n## Technologies, observations and limits\n\n");
            report.facts(rows);
            if (!json && !csv) out.write(fr?"\n## Hypothèses du projet\n\n":"\n## Project hypotheses\n\n");
            int i=0;
            for (var q:inquiries) rows.add(new Row("HYPOTHESIS","hypothesis-"+(++i),"","",label(q.status()),-1,0,
                    "","","",-1,-1,"",q.pinned()?"PINNED":"",null,"HUMAN",""));
            if (json) out.write("]}");
            if (html) out.write("</pre></html>");
        });
    }
}
