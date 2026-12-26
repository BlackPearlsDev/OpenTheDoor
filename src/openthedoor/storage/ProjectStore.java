package openthedoor.storage;

import openthedoor.capture.CaptureSchema;
import openthedoor.scan.ScanResult;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import static openthedoor.storage.Database.*;

/** One exclusive workspace. Blocking operations must be dispatched off the desktop thread. */
public final class ProjectStore implements AutoCloseable {
    public record Summary(long artifacts, long endpoints, long runs, long lastAnalysis, long usedBytes) {}
    public record Artifact(long id, Path path, String sha256, boolean missing) {}
    public record Report(long runId, long created, String fileName) {}
    public record Diagnostic(long created, String kind, String result) {}
    public record Endpoint(long id, String value, String domain, Integer port, String transport, String category,
                           String confidence, String reason, long discovered, String annotation, long occurrences) {}
    public record Source(long runId, long discovered, String client, String source, String context) {}

    private final WorkspaceFiles files;
    private final Set<String> ready = ConcurrentHashMap.newKeySet();
    private final Set<String> unavailable = ConcurrentHashMap.newKeySet();

    public ProjectStore(Path root) {
        try {
            files = new WorkspaceFiles(root);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        try {
            for (String id : files.ids()) {
                Path file = files.database(id);
                try {
                    WorkspaceFiles.existing(file);
                    try (var db = Database.connect(file, false)) {
                        Database.initialise(db,false,files.root.resolve("backups")
                                .resolve(id+"-before-v"+Database.VERSION+"-"+UUID.randomUUID()+".sqlite"));
                        read(db,file,id);
                        CaptureSchema.recover(db);
                        DiscoverySchema.recover(db);
                        ready.add(id);
                    }
                } catch (SQLException | RuntimeException e) {
                    unavailable.add(id);
                }
            }
        } catch (IOException | RuntimeException e) {
            close();
            throw new IllegalStateException("Cannot list projects",e);
        }
    }

    public Path root() { return files.root; }
    public int unavailableProjects() { return unavailable.size(); }

    public List<Project> list() {
        files.ensureOpen();
        var result = new ArrayList<Project>();
        for (String id : ready) {
            try {
                result.add(open(id));
                unavailable.remove(id);
            } catch (IllegalStateException | IllegalArgumentException failure) {
                unavailable.add(id);
            }
        }
        result.sort(Comparator.comparing(Project::archived).thenComparing(
                Comparator.comparingLong(Project::modified).reversed()).thenComparing(Project::id));
        return List.copyOf(result);
    }

    public Project open(String id) {
        Path path = files.database(id);
        if (!ready.contains(id)) throw new IllegalArgumentException("Unknown or unavailable project");
        try {
            WorkspaceFiles.existing(path);
            try (var db = Database.connect(path,false)) {
                return read(db,path,id);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot open project",e);
        }
    }

    private static Project read(Connection db, Path file, String id) throws SQLException {
        var p = one(db, """
                SELECT id,name,description,created,modified,archived,mode,port,mock_dir,quota_bytes,
                  coalesce((SELECT body FROM notes WHERE kind='notes'),''),
                  coalesce((SELECT body FROM notes WHERE kind='hypotheses'),'')
                FROM projects WHERE id=? AND (SELECT count(*) FROM projects)=1""",
                r -> new Project(r.getString(1),r.getString(2),r.getString(3),r.getLong(4),r.getLong(5),
                        r.getBoolean(6),r.getString(11),r.getString(12),r.getString(7),r.getInt(8),
                        r.getString(9),r.getLong(10),file), id);
        Project.title(p.name());
        Project.checked(p.notes(),100_000);
        Project.checked(p.hypotheses(),100_000);
        Project.checked(p.description(),10_000);
        WorkspaceFiles.requireLocal(Path.of(Project.checked(p.mockDir(),4096)));
        Project.validateSettings(p.mode(),p.port(),p.quotaBytes());
        return p;
    }

    public static Connection connectExisting(Project p) throws SQLException {
        Path path = p.database();
        if (!path.isAbsolute() || path.getNameCount()<2 || !path.normalize().equals(path)
                || !path.getFileName().toString().equals("project.sqlite")
                || !path.getParent().getFileName().toString().equals(p.id())) throw new SQLException("Invalid project");
        WorkspaceFiles.existing(path);
        Connection db = Database.connect(path,false);
        try {
            if (number(db,"SELECT count(*) FROM projects WHERE id=?",p.id()) != 1) throw new SQLException("Project mismatch");
            return db;
        } catch (SQLException e) {
            db.close();
            throw e;
        }
    }

    public Connection connect(Project project) throws SQLException {
        if (!files.database(project.id()).equals(project.database()) || !ready.contains(project.id())) {
            throw new IllegalArgumentException("Project is not in this workspace");
        }
        return connectExisting(project);
    }

    <T> T query(Project project, Database.Operation<T> operation) {
        try (var db = connect(project)) {
            return operation.run(db);
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot access project data",e);
        }
    }

    <T> T write(Project p, Database.Operation<T> operation) {
        try(var permit=openthedoor.capture.ProjectWrite.acquire(p.database())){
            return writeTransaction(p,operation);
        }
    }

    private <T> T writeTransaction(Project p, Database.Operation<T> operation) {
        return query(p, db -> Database.transaction(db, c -> {
            execute(c,"UPDATE projects SET modified=? WHERE id=?",System.currentTimeMillis(),p.id());
            T result = operation.run(c);
            long quota = number(c, "SELECT quota_bytes FROM projects");
            if (quota > 0) {
                long liveBytes = (number(c,"PRAGMA page_count") - number(c,"PRAGMA freelist_count"))
                        * number(c,"PRAGMA page_size");
                if (liveBytes > quota) throw new SQLException("Project quota exceeded");
            }
            return result;
        }));
    }

    public Project create(String name, String description) {
        return create(name,description,"tcp-listen",8080,"", Project.DEFAULT_QUOTA);
    }

    private Project create(String name, String description, String mode, int port, String dir, long quota) {
        String title = Project.title(name);
        Project.checked(description,10_000);
        Project.validateSettings(mode,port,quota);
        String id = UUID.randomUUID().toString();
        return publish(id, file -> {
            try (var db = Database.connect(file,true)) {
                Database.initialise(db,true);
                long now = System.currentTimeMillis();
                execute(db, """
                        INSERT INTO projects(id,name,description,created,modified,mode,port,mock_dir,quota_bytes)
                        VALUES(?,?,?,?,?,?,?,?,?)""", id,title,description,now,now,mode,port,dir,quota);
            }
        });
    }

    private Project publish(String id, WorkspaceFiles.Initializer init) {
        try {
            files.stage(id,init);
            ready.add(id);
            return open(id);
        } catch (IOException | SQLException failure) {
            throw new IllegalStateException("Cannot create project",failure);
        }
    }

    public Project update(Project p,String name,String description,String notes,String hypotheses,long quotaBytes) {
        String title = Project.title(name);
        Project.checked(description,10_000);
        Project.checked(notes,100_000);
        Project.checked(hypotheses,100_000);
        Project.validateSettings(p.mode(),p.port(),quotaBytes);
        write(p, db -> {
            execute(db,"UPDATE projects SET name=?,description=?,quota_bytes=?",title,description,quotaBytes);
            execute(db,"INSERT OR REPLACE INTO notes(kind,body) VALUES('notes',?),('hypotheses',?)",notes,hypotheses);
            return null;
        });
        return open(p.id());
    }

    public Project listener(Project p,String mode,int port,String mockDir) {
        Project.validateSettings(mode,port,p.quotaBytes());
        WorkspaceFiles.requireLocal(Path.of(Project.checked(mockDir,4096)));
        write(p, db -> execute(db,"UPDATE projects SET mode=?,port=?,mock_dir=?",mode,port,mockDir));
        return open(p.id());
    }

    public Project duplicate(Project p,String name) {
        Project profile = query(p,db -> read(db,p.database(),p.id()));
        return create(name,"",profile.mode(),profile.port(),profile.mockDir(),profile.quotaBytes());
    }

    private static void requireIdle(Connection db) throws SQLException {
        if (number(db,"SELECT EXISTS(SELECT 1 FROM sessions WHERE status='ACTIVE') OR EXISTS(SELECT 1 FROM captures WHERE state='ACTIVE')") != 0) {
            throw new SQLException("Stop the listener before changing this project");
        }
    }

    public Project archive(Project p,boolean archived) {
        write(p, db -> {
            requireIdle(db);
            return execute(db,"UPDATE projects SET archived=?",archived ? 1 : 0);
        });
        return open(p.id());
    }

    public void delete(Project p) {
        query(p, db -> { requireIdle(db); return null; });
        try {
            files.deleteDatabase(p.id());
            ready.remove(p.id());
            unavailable.remove(p.id());
        } catch (IOException | SQLException e) {
            throw new IllegalStateException("Cannot remove project", e);
        }
    }

    public void exportConfig(Project p, Path file) {
        Project profile = query(p,db -> read(db,p.database(),p.id()));
        try {
            ProjectExchange.export(profile,files.newOutput(file,".json"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public Project importConfig(Path file,String name) {
        try {
            var profile = ProjectExchange.read(file);
            return create(name,"",profile.mode(),profile.port(),"",profile.quota());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public void backup(Project p, Path destination) {
        query(p, db -> {
            try {
                ProjectExchange.backup(db,files.newOutput(destination,".sqlite"));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return null;
        });
    }

    public Project restore(Path source,String name) {
        String title = Project.title(name);
        String id = UUID.randomUUID().toString();
        return publish(id, dbFile -> {
            ProjectExchange.restore(source,dbFile,id,title);
            try (var db = Database.connect(dbFile,false)) {
                read(db,dbFile,id);
            }
        });
    }

    public boolean integrity(Project p) { return query(p, Database::integrity); }

    public void compact(Project p) {
        query(p, db -> {
            requireIdle(db);
            try (var s = db.createStatement()) {
                s.execute("VACUUM");
                s.execute("PRAGMA wal_checkpoint(TRUNCATE)");
            }
            return null;
        });
    }

    public long usedBytes(Project p) {
        if (!files.database(p.id()).equals(p.database()) || !ready.contains(p.id())) {
            throw new IllegalArgumentException("Project is not in this workspace");
        }
        try {
            return WorkspaceFiles.used(p.database());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public Summary summary(Project p) {
        long size = usedBytes(p);
        return query(p, db -> one(db, """
                SELECT (SELECT count(*) FROM artifacts),(SELECT count(*) FROM endpoints),
                    count(*),coalesce(max(created),0) FROM analysis_runs""",
                r -> new Summary(r.getLong(1),r.getLong(2),r.getLong(3),r.getLong(4),size)));
    }

    public long recordScan(Project p,Path source,ScanResult result) {
        String report = result.toMarkdown();
        return write(p, db -> AnalysisData.record(db,source,result,report));
    }

    public List<Artifact> artifacts(Project p) {
        return query(p, db -> rows(db,"SELECT id,path,sha256 FROM artifacts ORDER BY id DESC",r -> {
            Path path = Path.of(r.getString(2));
            return new Artifact(r.getLong(1),path,r.getString(3), !path.isAbsolute() || !WorkspaceFiles.readableArtifact(path));
        }));
    }

    public String verify(Artifact artifact) {
        Path path = artifact.path().normalize();
        if (!path.isAbsolute() || !WorkspaceFiles.readableArtifact(path)) return "MISSING";
        return AnalysisData.digest(path).equals(artifact.sha256()) ? "OK" : "CHANGED";
    }

    public void relink(Project p, long artifactId, Path candidate) {
        Path replacement = candidate.toAbsolutePath().normalize();
        if (!WorkspaceFiles.readableArtifact(replacement)) throw new IllegalArgumentException("File not found");
        String hash = AnalysisData.digest(replacement);
        write(p, db -> {
            if (execute(db,"UPDATE artifacts SET path=? WHERE id=? AND sha256=?",
                    replacement.toString(),artifactId,hash) != 1) {
                throw new IllegalArgumentException("File does not match the recorded SHA-256");
            }
            return null;
        });
    }

    public List<Report> reports(Project p) {
        return query(p, db -> rows(db,"SELECT id,created,file_name FROM analysis_runs ORDER BY id DESC",
                r -> new Report(r.getLong(1),r.getLong(2),r.getString(3))));
    }

    public String report(Project p,long run) {
        return query(p, db -> one(db,"SELECT markdown FROM reports WHERE run_id=?",r -> r.getString(1),run));
    }

    public void diagnostic(Project p,String kind,String result) {
        Project.checked(kind,128);
        Project.checked(result,4096);
        write(p, db -> execute(db,"INSERT INTO diagnostics(created,kind,result) VALUES(?,?,?)",
                System.currentTimeMillis(),kind,result));
    }

    public List<Diagnostic> diagnostics(Project p) {
        return query(p, db -> rows(db, "SELECT created,kind,result FROM diagnostics ORDER BY id DESC LIMIT 100",
                r -> new Diagnostic(r.getLong(1),r.getString(2),r.getString(3))));
    }

    public List<Endpoint> endpoints(Project p,String search,String category,String sort,
                                    boolean asc,int offset,int limit) {
        return endpoints(p,search,category,"",sort,asc,offset,limit);
    }

    public List<Endpoint> endpoints(Project p,String search,String category,String confidence,String sort,
                                    boolean asc,int offset,int limit) {
        return query(p, db -> AnalysisData.endpoints(db,search,category,confidence,sort,asc,offset,limit));
    }

    public long endpointCount(Project p,String search,String category) {
        return endpointCount(p,search,category,"");
    }

    public long endpointCount(Project p,String search,String category,String confidence) {
        return query(p, db -> AnalysisData.endpointCount(db,search,category,confidence));
    }

    public List<String> categories(Project p) {
        return query(p, db -> rows(db,"SELECT DISTINCT category FROM endpoints ORDER BY category",r -> r.getString(1)));
    }

    public long sourceCount(Project p,long endpointId) {
        return query(p,db -> Database.number(db,"SELECT count(*) FROM findings WHERE endpoint_id=?",endpointId));
    }

    public List<Source> sources(Project p,long endpointId,int offset,int limit) {
        return query(p, db -> AnalysisData.sources(db,endpointId,offset,limit));
    }

    public void annotate(Project p,long endpointId,String category,String annotation) {
        String label = Project.title(category);
        Project.checked(annotation,10_000);
        write(p, db -> {
            execute(db,"""
                    INSERT INTO research_history(at,kind,ref,subject,previous,current,detail)
                    SELECT ?,'ENDPOINT',id,value,category,?,? FROM endpoints WHERE id=?""",
                    System.currentTimeMillis(),label,annotation,endpointId);
            if (execute(db,"UPDATE endpoints SET category=?,annotation=? WHERE id=?",label,annotation,endpointId) != 1) {
                throw new IllegalArgumentException("Unknown endpoint");
            }
            return null;
        });
    }

    @Override public void close() { files.close(); }
}
