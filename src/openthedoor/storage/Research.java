package openthedoor.storage;

import com.google.re2j.Pattern;
import openthedoor.core.SampleArchive;
import openthedoor.scan.*;
import openthedoor.scan.Analysis.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.function.LongConsumer;

import static openthedoor.storage.Database.*;

/** Project boundary for reproducible analyses. The original client is never copied into SQLite. */
public final class Research implements Modules.EvidenceProvider, Modules.ReportExporter {
    public record Run(long id,Analysis data,boolean cached,ScanResult result,long created,String name) {}
    public record Summary(long id,String name,long created,String sha256,String format,boolean cached) {}
    public record Change(String kind,String state,String key,String before,String after) {}
    private final ProjectStore store;
    private final Project project;

    public Research(ProjectStore store,Project project) {
        this.store=store;
        this.project=project;
    }
    public Modules.Descriptor descriptor() {
        return new Modules.Descriptor("project.research","2",List.of("SQLite","JSON","CSV","Markdown","HTML"),
                List.of("evidence","comparison","report"),List.of("private fields withheld"),List.of("artifact","SQLite","RE2/J"));
    }

    private static String cacheKey(String hash,Options options,UniversalAnalyzer engine) {
        try {
            String key="3.0.0-dev.4/3\n"+engine.modules()+"\n"+hash+"\n"+options;
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    public Run analyze(Path source,Options options,LongConsumer progress) throws IOException {
        return analyze(source,options,progress,null);
    }

    public Run analyze(Path source,Options options,LongConsumer progress,ExternalAnalyzers.Tool approved) throws IOException {
        var engine=new UniversalAnalyzer();
        Path file=source==null ? SampleArchive.create() : source;
        try {
            String sha=UniversalAnalyzer.fingerprint(file,options,progress);
            String key=cacheKey(sha+(approved==null?"":approved.cacheId()),options,engine);
            UniversalAnalyzer.checkpoint();
            Analysis previous=store.query(project,db->{
                long cache=ResearchData.find(db,key);
                return cache==0 ? null : ResearchData.load(db,cache);
            });
            Analysis data=previous==null ? ExternalAnalyzers.enrich(approved,file,options,
                    engine.analyze(file,options,progress)) : previous;
            // Keep failed optional checks visible, but permit a retry with the same tool.
            String storageKey=data.facts().stream().anyMatch(f->f.key().equals("AAPT2_ERROR"))
                    ? UUID.randomUUID().toString() : key;
            if (!data.sha256().equals(sha)) throw new IOException("Input changed while being read");
            UniversalAnalyzer.checkpoint();
            var result=ScanResult.from(data,source);
            String report=result.toMarkdown();
            long id=store.write(project,db->{
                long run=AnalysisData.record(db,source,result,report);
                ResearchData.persist(db,storageKey,run,data);
                execute(db,"INSERT INTO research_history(at,kind,ref,subject,previous,current,detail) VALUES(?,?,?,?,?,?,?)",
                        System.currentTimeMillis(),"RUN",run,data.format(),"","",data.sha256());
                return run;
            });
            return run(id,data,previous!=null,result);
        } catch (IllegalStateException ex) {
            UniversalAnalyzer.checkpoint();
            throw ex;
        } finally {
            if (source==null) Files.deleteIfExists(file);
        }
    }

    public List<Summary> runs() {
        return store.query(project,db->rows(db,"""
                SELECT a.id,a.file_name,a.created,c.sha,c.format,r.cached FROM analysis_runs a
                JOIN research_runs r ON r.run=a.id JOIN research_cache c ON r.cache=c.id ORDER BY a.id DESC
                """,r->new Summary(r.getLong(1),r.getString(2),r.getLong(3),r.getString(4),r.getString(5),r.getBoolean(6))));
    }

    Analysis data(long id) {
        return store.query(project,db->ResearchData.load(db,number(db,"SELECT cache FROM research_runs WHERE run=?",id)));
    }
    public Run load(long id) {
        var data=data(id);
        boolean cached=store.query(project,db->number(db,"SELECT cached FROM research_runs WHERE run=?",id)!=0);
        return run(id,data,cached,ScanResult.from(data,null));
    }
    private Run run(long id,Analysis data,boolean cached,ScanResult result) {
        return store.query(project,db->one(db,"SELECT created,file_name FROM analysis_runs WHERE id=?",
                r->new Run(id,data,cached,result,r.getLong(1),r.getString(2)),id));
    }
    public List<Fact> evidence(long run) {
        return store.query(project,db->ResearchData.observations(db,number(db,"SELECT cache FROM research_runs WHERE run=?",run)));
    }

    public static List<Fact> strings(Analysis data,String filter,boolean regex,String category) {
        if (filter.length()>(regex ? 128:1024) || (regex && (filter.indexOf('{')>=0 || filter.indexOf('}')>=0)))
            throw new IllegalArgumentException("Search limit exceeded");
        Pattern pattern=regex && !filter.isBlank() ? Pattern.compile(filter) : null;
        String term=filter.toLowerCase(Locale.ROOT);
        return data.facts().stream().filter(f->f.kind().equals("STRING") && (category.isEmpty() || category.equals(f.key())))
                .filter(f->pattern!=null ? pattern.matcher(f.value()).find() :
                        term.isBlank() || f.value().toLowerCase(Locale.ROOT).contains(term)).toList();
    }

    private record Item(String kind,String key) {}
    private static Map<Item,String> index(Analysis data) {
        Map<Item,String> index=new LinkedHashMap<>();
        for (var file:data.artifacts()) {
            String value=file.format()+" · "+file.size()+" B · "+file.sha256();
            index.put(new Item("FILE",file.path()),value);
            if (Set.of("CONFIG","MANIFEST").contains(file.category())) index.put(new Item("CONFIG",file.path()),value);
            if ("NATIVE".equals(file.category())) index.put(new Item("LIBRARY",file.path()),value);
        }
        for (var e:data.endpoints()) index.put(new Item("ENDPOINT",e.value()),e.transport()+" · "+e.category()+" · "+e.status());
        Map<Item,SortedSet<String>> groups=new LinkedHashMap<>();
        for (Fact f:data.facts()) {
            switch(f.kind()) {
                case "ENGINE","PROTOCOL" -> groups.computeIfAbsent(new Item(f.kind(),f.key()),k->new TreeSet<>())
                        .add(f.status()+" · "+f.value());
                case "METADATA" -> groups.computeIfAbsent(new Item(f.kind(),f.path()+" · "+f.key()),k->new TreeSet<>()).add(f.value());
                case "LIBRARY","ASSEMBLY","CLASS","METHOD","NAMESPACE" ->
                    index.put(new Item(f.kind().equals("NAMESPACE")?"METADATA":f.kind(),f.path()+" · "+f.key()+" · "+f.value()),f.status());
                default -> { }
            }
        }
        groups.forEach((k,v)->index.put(k,String.join("\n",v)));
        return index;
    }

    public List<Change> compare(long before,long after) { return compare(data(before),data(after)); }
    static List<Change> compare(Analysis before,Analysis after) {
        var left=index(before);
        var right=index(after);
        var keys=new LinkedHashSet<>(left.keySet());
        keys.addAll(right.keySet());
        return keys.stream().map(k->{
            var a=left.get(k);
            var b=right.get(k);
            return new Change(k.kind(),a==null?"ADDED":b==null?"REMOVED":a.equals(b)?"SAME":"CHANGED",
                    k.key(),Objects.requireNonNullElse(a,""),Objects.requireNonNullElse(b,""));
        }).toList();
    }
    public void export(long run,Path destination,boolean french) throws IOException {
        ReviewReport.write(data(run),new Inquiries(store,project).list(),destination,french);
    }
    public void exportStrings(long run,Path destination,String filter,boolean regex,String category) throws IOException {
        exportStrings(run,destination,filter,regex,category,false);
    }
    public void exportStrings(long run,Path destination,String filter,boolean regex,String category,boolean includeValues)
            throws IOException {
        ReviewReport.strings(strings(data(run),filter,regex,category),destination,includeValues);
    }
}
