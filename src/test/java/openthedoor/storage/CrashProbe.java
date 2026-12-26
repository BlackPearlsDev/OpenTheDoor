package openthedoor.storage;

import java.nio.file.*;
import java.util.Arrays;

public final class CrashProbe {
    public static void main(String[] args) throws Exception {
        Path root=Path.of(args[1]).toAbsolutePath();
        byte[] binary={0,1,2,3,(byte)255};
        if("write".equals(args[0])) {
            var store=new ProjectStore(root);
            var project=store.create("interrupted","");
            var db=store.connect(project);
            try(var stmt=db.createStatement()) { stmt.execute("PRAGMA wal_autocheckpoint=0"); }
            Database.transaction(db,c->{
                Database.execute(c,"""
                    INSERT INTO sessions(id,project_id,name,mode,started_at,status,received,recorded,bytes,raw)
                    VALUES('test',?,'example','tcp-listen',1,'ACTIVE',1,1,5,1)""", project.id());
                Database.execute(c,"INSERT INTO network_events VALUES ('test',1,0,1,'TCP','READ',5,?)",binary);
                return true;
            });
            db.setAutoCommit(false);
            Database.execute(db,"INSERT INTO network_events VALUES ('test',2,0,2,'TCP','READ',4194304,zeroblob(4194304))");
            Database.execute(db,"UPDATE sessions SET received=2,recorded=2,bytes=4194309");
            System.out.printf("WAL before crash %d bytes, 1 committed row and 1 uncommitted row%n",
                Files.size(project.database().resolveSibling("project.sqlite-wal")));
            System.out.flush();
            Runtime.getRuntime().halt(0);
        }
        Path wal;
        try (var dirs=Files.list(root.resolve("projects"))) {
            wal=dirs.findFirst().orElseThrow().resolve("project.sqlite-wal");
        }
        System.out.printf("WAL after crash %d bytes%n",Files.size(wal));
        try(var store=new ProjectStore(root)) {
            var project=store.list().getFirst();
            try(var db=store.connect(project)) {
                String status=Database.one(db,"SELECT status FROM sessions", r->r.getString(1));
                long events=Database.number(db,"SELECT count(*) FROM network_events");
                byte[] restored=Database.one(db,"SELECT payload FROM network_events WHERE seq=1",r->r.getBytes(1));
                if (!status.equals("INTERRUPTED")||events!=1||!Arrays.equals(restored,binary)||!store.integrity(project))
                    throw new AssertionError("Unexpected recovered state");
                System.out.printf("PASS, recovered %s with %d committed row, 0 uncommitted rows, matching BLOB, integrity OK%n",status,events);
            }
        }
    }
}
