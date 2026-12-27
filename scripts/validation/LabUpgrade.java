package openthedoor.desktop;

import java.nio.ByteBuffer;
import java.nio.file.*;
import java.security.*;
import java.sql.*;
import java.util.*;
import openthedoor.core.Workbench;
import openthedoor.storage.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Compile and run create against dev.7, then verify the same fixture against dev.8. */
public final class LabUpgrade {
    private static final Set<String> ADDED=Set.of("lab_profiles","lab_versions","lab_samples","lab_reports",
            "lab_outcomes","lab_bindings");

    private static void require(boolean valid,String message){
        if(!valid)throw new AssertionError(message);
    }

    private static Connection open(Path path,boolean write)throws SQLException{
        return DriverManager.getConnection("jdbc:sqlite:"+path.toUri().toASCIIString()+(write?"?mode=rw":"?mode=ro&immutable=1"));
    }

    private static String value(Connection db,String sql)throws SQLException{
        try(var q=db.createStatement();var r=q.executeQuery(sql)){
            require(r.next(),sql);
            return r.getString(1);
        }
    }

    /** Include the definition, row values and null markers independently of SQLite page placement. */
    private static String fingerprint(Connection db,int schema)throws Exception{
        require(value(db,"PRAGMA user_version").equals(""+schema),"version");
        require(value(db,"PRAGMA integrity_check").equals("ok"),"integrity");
        require(value(db,"SELECT count(*) FROM pragma_foreign_key_check").equals("0"),"foreign keys");
        var tables=new TreeSet<String>();
        try(var q=db.createStatement();var r=q.executeQuery(
                "SELECT name FROM sqlite_schema WHERE type='table' AND name NOT GLOB 'sqlite_*'")){
            while(r.next())tables.add(r.getString(1));
        }
        for(String name:ADDED){
            require(tables.remove(name)==(schema==9),"schema "+name);
            if(schema==9)require(value(db,"SELECT count(*) FROM "+name).equals("0"),"invented "+name);
        }
        require(tables.size()==44,"historical tables "+tables.size());
        var result=new StringBuilder();
        for(String table:tables){
            require(table.matches("[a-z_]+"),"table");
            var digest=MessageDigest.getInstance("SHA-256");
            int count=Integer.parseInt(value(db,"SELECT count(*) FROM pragma_table_info('"+table+"')"));
            digest.update(value(db,"SELECT sql FROM sqlite_schema WHERE name='"+table+"'").getBytes(UTF_8));
            var order=new StringJoiner(",");
            for(int i=1;i<=count;i++)order.add(""+i);
            try(var q=db.createStatement();var r=q.executeQuery("SELECT * FROM "+table+" ORDER BY "+order)){
                while(r.next())for(int i=1;i<=count;i++){
                    var bytes=r.getBytes(i);
                    digest.update(ByteBuffer.allocate(4).putInt(bytes==null?-1:bytes.length).array());
                    if(bytes!=null)digest.update(bytes);
                }
            }
            result.append(table).append('=').append(HexFormat.of().formatHex(digest.digest())).append('\n');
        }
        return result.toString();
    }

    private static void create(Path dir)throws Exception{
        Files.createDirectory(dir);
        try(var store=new ProjectStore(dir.resolve("workspace"))){
            var project=store.create("Upgrade","Synthetic");
            var prefs=new Preferences(dir.resolve("desktop.properties"));
            require(prefs.change(true,true)&&prefs.remember(store.root(),project.id()),"settings");
            Files.copy(dir.resolve("desktop.properties"),dir.resolve("original.properties"));
            var service=new InspectionService(store,project);
            var source=service.demo();
            var book=new InspectionBook(service);
            var flow=service.entry(source,1).flow();
            var a=new InspectionService.Slice(source,0,flow,false,true,0,3);
            var b=new InspectionService.Slice(source,0,flow,false,true,4,3);
            book.annotate(a,"FIELD","Local","Candidate","POSSIBLE");
            book.add(book.group(0,"Sample","Grouping"),List.of(a,b),()->false);
            book.compare(book.anchor(a,()->false),book.anchor(b,()->false),true,()->false);
            book.profile("Profile","FIXED",3,"");
            service.record(b,"ASCII","VALID");
            try(var db=store.connect(project)){
                require(value(db,"SELECT count(body) FROM capture_packets").equals("18"),"bytes");
                Files.writeString(dir.resolve("expected.txt"),fingerprint(db,8));
            }
            store.backup(project,dir.resolve("manual.sqlite"));
            Files.writeString(dir.resolve("fixture.id"),project.id());
            var bad=dir.resolve("fault/projects").resolve(project.id()).resolve("project.sqlite");
            Files.createDirectories(bad.getParent());
            Files.copy(dir.resolve("manual.sqlite"),bad);
            try(var db=open(bad,true);var q=db.createStatement()){
                require(q.executeUpdate("UPDATE captures SET stored=stored+1")==1,"inject counter fault");
            }
        }
        System.out.println("PASS "+Workbench.VERSION+" schema=8 tables=44 frames=18 inspection=7");
    }

    private static void evidence(ProjectStore store,Project project)throws Exception{
        require(store.integrity(project),"integrity");
        var book=new InspectionBook(new InspectionService(store,project));
        require(book.notes().size()==1&&book.groups().size()==1&&book.saved().size()==1,"inspection");
        require(book.verify(book.notes().getFirst().anchor(),()->false).length==3,"proof");
        require(book.profile("Profile").orElseThrow().size()==3,"framing");
    }

    private static void verify(Path dir)throws Exception{
        var id=Files.readString(dir.resolve("fixture.id"));
        require(UUID.fromString(id).toString().equals(id),"fixture id");
        var baseline=Files.readString(dir.resolve("expected.txt"));
        var root=dir.resolve("workspace");
        try(var store=new ProjectStore(root)){
            var project=store.open(id);
            try(var db=store.connect(project)){
                require(fingerprint(db,9).equals(baseline),"migration changed a historical row");
            }
            Path backup;
            try(var list=Files.list(root.resolve("backups"))){
                var files=list.toList();
                require(files.size()==1 && files.getFirst().getFileName().toString().startsWith(id+"-before-v9-"),"backup");
                backup=files.getFirst();
            }
            try(var db=open(backup,false)){require(fingerprint(db,8).equals(baseline),"old backup changed");}
            var restored=store.restore(backup,"Restored");
            require(!restored.id().equals(id),"restore");
            evidence(store,restored);
            evidence(store,store.restore(dir.resolve("manual.sqlite"),"Manual"));
        }
        try(var store=new ProjectStore(root);var db=store.connect(store.open(id))){
            require(fingerprint(db,9).equals(baseline),"reopen");
            evidence(store,store.open(id));
            require(store.list().size()==3,"restored copies");
            try(var list=Files.list(root.resolve("backups"))){require(list.count()==1,"unexpected migration");}
        }
        require(Files.mismatch(dir.resolve("desktop.properties"),dir.resolve("original.properties"))==-1,"preferences");
        try(var store=new ProjectStore(dir.resolve("fault"))){
            require(store.unavailableProjects()==1 && store.list().isEmpty(),"inconsistent snapshot accepted");
            try(var db=open(dir.resolve("fault/projects").resolve(id).resolve("project.sqlite"),false)){
                require(value(db,"PRAGMA user_version").equals("8"),"unsafe migration");
                require(value(db,"SELECT stored FROM captures").equals("19"),"fault mutated");
            }
            try(var list=Files.list(store.root().resolve("backups"))){require(list.findAny().isEmpty(),"unsafe backup");}
        }
        System.out.println("PASS "+Workbench.VERSION+" schema=9 old_tables=44 new_empty=6 before_snapshot=1 restore=2 reopen=1 proofs=3 preferences=identical inconsistent=refused");
    }

    public static void main(String[] args)throws Exception{
        if(args.length!=2)throw new IllegalArgumentException("create|verify fixture-directory");
        Path dir=Path.of(args[1]).toAbsolutePath().normalize();
        switch(args[0]){
            case "create" -> create(dir);
            case "verify" -> verify(dir);
            default -> throw new IllegalArgumentException("create|verify");
        }
    }
}
