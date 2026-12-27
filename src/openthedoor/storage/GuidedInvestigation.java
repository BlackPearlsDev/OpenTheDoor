package openthedoor.storage;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.Strictness;
import openthedoor.scan.Analysis;
import openthedoor.scan.Coverage;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static openthedoor.storage.Database.*;

/** Private bookmark. Opening a project never starts a listener or reads a saved client. */
public final class GuidedInvestigation {
    public record Attempt(long at,long run,String session,String capture,String action,String outcome) {
        private void validate() {
            if(at<0 || run<0) throw new IllegalArgumentException("Invalid attempt");
            code(session); code(capture); code(action); code(outcome);
        }
    }
    public record State(int step,Path file,long run,boolean demo,String session,String capture,String method,
                        List<Attempt> history) {
        public State {
            if(step<1 || step>7 || run<0 || history==null || history.size()>LIMIT)
                throw new IllegalArgumentException("Invalid bookmark");
            code(session); code(capture); code(method);
            if(!session.isEmpty() && !capture.isEmpty()) throw new IllegalArgumentException("Choose one observation");
            if(file!=null) {
                WorkspaceFiles.requireLocal(file);
                if(!file.isAbsolute() || !file.equals(file.normalize()) || file.toString().length()>8192)
                    throw new IllegalArgumentException("Invalid file path");
            }
            history=List.copyOf(history);
            history.forEach(Attempt::validate);
        }
    }
    public record Preview(String name,long size,String format,String platform) {}
    public record Discovery(String name,String version,String format,String platform,List<String> architectures,
                            List<String> engines,int files,boolean limited,List<Analysis.Endpoint> endpoints,
                            List<String> important,List<String> warnings,Coverage coverage) {}

    private static final int LIMIT=24;
    private static final State EMPTY=new State(1,null,0,false,"","","",List.of());
    private static final Gson JSON=new GsonBuilder().setStrictness(Strictness.STRICT).create();
    private final ProjectStore store;
    private final Project project;

    public GuidedInvestigation(ProjectStore store,Project project) {
        this.store=store;
        this.project=project;
    }

    private static void code(String value) {
        if(value==null || !value.matches("[a-zA-Z0-9._-]{0,64}")) throw new IllegalArgumentException("Invalid code");
    }

    private record Bookmark(int step,String file,long run,boolean demo,String session,String capture,String method,
                            List<Attempt> history) {}

    public State load() { return store.query(project,GuidedInvestigation::read); }

    private static State read(Connection db) throws SQLException {
        var documents=rows(db,"""
                SELECT detail FROM research_history WHERE kind='GUIDE' AND subject='v1'
                AND length(CAST(detail AS BLOB))<=65536 ORDER BY id DESC LIMIT 1
                """,r->r.getString(1));
        if(documents.isEmpty()) return EMPTY;
        try {
            var b=JSON.fromJson(documents.getFirst(),Bookmark.class);
            if(b==null || b.file()==null) return EMPTY;
            Path file=b.file().isEmpty()?null:Path.of(b.file());
            return resolve(db,new State(b.step(),file,b.run(),b.demo(),b.session(),b.capture(),b.method(),b.history()),false);
        } catch(IllegalArgumentException | JsonParseException | NullPointerException malformed) {
            // An obsolete or damaged bookmark must not block opening a valid project.
            return EMPTY;
        }
    }

    public State save(int step,Path file,long run,boolean demo,String session,String capture,String method) {
        Path path=file==null?null:file.toAbsolutePath().normalize();
        return store.write(project,db->{
            var next=new State(step,path,run,demo,session,capture,method,read(db).history());
            return write(db,resolve(db,next,true));
        });
    }

    public State attempt(String action,String outcome) {
        return store.write(project,db->{
            State s=read(db);
            var history=new ArrayList<>(s.history());
            history.addFirst(new Attempt(System.currentTimeMillis(),s.run(),s.session(),s.capture(),action,outcome));
            if(history.size()>LIMIT) history.removeLast();
            return write(db,new State(s.step(),s.file(),s.run(),s.demo(),s.session(),s.capture(),s.method(),history));
        });
    }

    private static State resolve(Connection db,State s,boolean saving) throws SQLException {
        Path path=s.file();
        boolean demo=s.demo();
        if(s.run()!=0) {
            // A relink updates artifacts.path. Never recover the path from an unrelated later run.
            var rows=rows(db,"""
                    SELECT coalesce(a.path,'') FROM research_runs r
                    JOIN analysis_runs x ON x.id=r.run JOIN research_cache c ON c.id=r.cache
                    LEFT JOIN artifacts a ON a.id=x.artifact_id
                    WHERE r.run=? AND (x.artifact_id IS NULL OR (a.sha256=c.sha AND length(a.path) BETWEEN 1 AND 8192))
                    """,r->r.getString(1),s.run());
            if(rows.isEmpty()) {
                if(saving) throw new IllegalArgumentException("Unknown analysis");
                return EMPTY;
            }
            Path original=rows.getFirst().isEmpty()?null:Path.of(rows.getFirst());
            if(saving && path!=null && !path.equals(original)) throw new IllegalArgumentException("Wrong analysis file");
            path=original;
            demo|=original==null;
        }
        boolean missing=(!s.session().isEmpty() && number(db,"""
                SELECT EXISTS(SELECT 1 FROM listener_sessions l JOIN sessions s ON s.id=l.session_id
                              WHERE l.session_id=? AND s.project_id=(SELECT id FROM projects))
                """,s.session())==0)
                || (!s.capture().isEmpty() && (!s.capture().matches("[1-9][0-9]{0,18}") ||
                    number(db,"SELECT EXISTS(SELECT 1 FROM captures WHERE id=?)",s.capture())==0));
        if(missing && saving) throw new IllegalArgumentException("Unknown observation");
        return new State(missing?Math.min(s.step(),4):s.step(),path,s.run(),demo,
                missing?"":s.session(),missing?"":s.capture(),missing?"":s.method(),s.history());
    }

    private static State write(Connection db,State s) throws SQLException {
        String pending=s.run()==0 && s.file()!=null?s.file().toString():"";
        String json=JSON.toJson(new Bookmark(s.step(),pending,s.run(),s.demo(),s.session(),s.capture(),s.method(),s.history()));
        execute(db,"DELETE FROM research_history WHERE kind='GUIDE' AND subject='v1'");
        execute(db,"""
                INSERT INTO research_history(at,kind,ref,subject,previous,current,detail)
                VALUES(?,'GUIDE',?,'v1','','',?)
                """,System.currentTimeMillis(),s.run(),json);
        return s;
    }

    public static Preview preview(Path file) throws IOException { return ClientPreview.read(file); }
    public static List<Path> suggest(Path directory) throws IOException { return ClientPreview.suggest(directory); }

    static String platform(String format) {
        return switch(format) {
            case "APK","APKS","AAB","APKM","XAPK","DEX","AXML","ARSC","OBB" -> "Android";
            case "EXE","DLL","PE" -> "Windows";
            case "JAR","CLASS" -> "JVM";
            case ".NET" -> ".NET";
            default -> "";
        };
    }

    /** Keep the original hypotheses and confidence in Research. These names are hints only. */
    public static Discovery describe(Research.Run run) {
        var data=run.data();
        var coverage=Coverage.of(data);
        var invalid=new HashSet<String>();
        for(var f:data.facts()) if(f.kind().equals("WARNING") &&
                Set.of("INVALID_STRUCTURE","OUT_OF_FILE","MALFORMED").contains(f.key())) invalid.add(f.path());
        var cpus=data.artifacts().stream().filter(a->!invalid.contains(a.path())).map(Analysis.Artifact::cpu)
                .filter(cpu->!cpu.isBlank() && !"UNKNOWN".equals(cpu)).distinct().toList();
        var engines=data.facts().stream().filter(f->f.kind().equals("ENGINE") && !f.status().equals("UNKNOWN"))
                .sorted(Comparator.comparing(f->!f.value().startsWith("PRIMARY")))
                .map(Analysis.Fact::key).distinct().toList();
        var important=data.artifacts().stream().filter(a->!a.path().equals("@") &&
                (a.interesting() || Set.of("CONFIG","MANIFEST","ASSEMBLY","NATIVE").contains(a.category())))
                .sorted(Comparator.comparing(a->!Set.of("CONFIG","MANIFEST").contains(a.category())))
                .map(Analysis.Artifact::path).limit(12).toList();
        var warnings=data.facts().stream().filter(f->f.kind().equals("WARNING"))
                .map(Analysis.Fact::key).distinct().toList();
        String name=Coverage.name(data);
        String system=invalid.contains("@")?"":platform(data.format());
        return new Discovery(name.isEmpty()?run.name():name,Coverage.version(data),data.format(),system,
                cpus,engines,coverage.inventoried(),data.limited(),data.endpoints(),important,warnings,coverage);
    }
}
