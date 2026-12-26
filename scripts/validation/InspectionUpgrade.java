package openthedoor.desktop;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.sql.*;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import openthedoor.core.Workbench;
import openthedoor.discovery.Discovery;
import openthedoor.scan.Analysis;
import openthedoor.storage.*;

/** Compile against dev.6. Create a fresh fixture with dev.6, then verify it with dev.7. */
public final class InspectionUpgrade {
    private static final Set<String> ADDED=Set.of("inspected_streams","packet_findings","inspection_groups",
            "inspection_members","packet_annotations","binary_comparisons","inspection_profiles");

    private static void require(boolean ok,String label) {
        if(!ok)throw new AssertionError(label);
    }

    private static String value(Connection db,String sql)throws SQLException{
        try(var q=db.createStatement();var r=q.executeQuery(sql)){
            require(r.next(),sql);
            return r.getString(1);
        }
    }

    private static Connection read(Path file)throws SQLException{
        return DriverManager.getConnection("jdbc:sqlite:"+file.toUri().toASCIIString()+"?mode=ro&immutable=1");
    }

    /** Compare every old cell, table definition and identity independently of SQLite page placement. */
    private static String snapshot(Connection db,int schema)throws Exception{
        require(value(db,"PRAGMA user_version").equals(""+schema),"version");
        require(value(db,"PRAGMA integrity_check").equals("ok"),"integrity");
        require(value(db,"SELECT count(*) FROM pragma_foreign_key_check").equals("0"),"foreign keys");
        var tables=new TreeSet<String>();
        try(var q=db.createStatement();var r=q.executeQuery(
                "SELECT name FROM sqlite_schema WHERE type='table' AND name NOT GLOB 'sqlite_*'")){
            while(r.next())tables.add(r.getString(1));
        }
        for(String name:ADDED){
            require(tables.remove(name)==(schema==8),"schema "+name);
            if(schema==8)require(value(db,"SELECT count(*) FROM "+name).equals("0"),"invented "+name);
        }
        require(tables.size()==37,"historical tables "+tables.size());
        var result=new StringBuilder();
        for(String table:tables){
            require(table.matches("[a-z_]+"),"table");
            var digest=MessageDigest.getInstance("SHA-256");
            int count=Integer.parseInt(value(db,"SELECT count(*) FROM pragma_table_info('"+table+"')"));
            var definition=value(db,"SELECT sql FROM sqlite_schema WHERE name='"+table+"'");
            digest.update(definition.getBytes(StandardCharsets.UTF_8));
            var order=IntStream.rangeClosed(1,count).mapToObj(Integer::toString).collect(Collectors.joining(","));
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
        var client=Files.writeString(dir.resolve("synthetic.json"),"{\"api\":\"http://api.game.example/\"}");
        try(var store=new ProjectStore(dir.resolve("workspace"))){
            var project=store.create("Upgrade","Synthetic");
            project=store.update(project,project.name(),project.description(),"Memo","Hypothesis",64L<<20);
            var prefs=new Preferences(dir.resolve("desktop.properties"));
            require(prefs.change(true,true)&&prefs.remember(store.root(),project.id()),"settings");
            Files.copy(dir.resolve("desktop.properties"),dir.resolve("original.properties"));
            var run=new Research(store,project).analyze(client,Analysis.Options.DEFAULT,n->{});
            new Inquiries(store,project).pin(run.id(),0,"Static link");
            var captures=new DiscoveryStore(store,project);
            var demo=captures.start("DEMO",null,"","",Discovery.Options.file(true),"").await();
            require(demo.stored()==10 && demo.incomplete()==0,"fixture");
            try(var db=store.connect(project)){
                long endpoint=Long.parseLong(value(db,"SELECT endpoint FROM capture_matches WHERE flow=3 LIMIT 1"));
                captures.review(demo.id(),endpoint,3,"POSSIBLE","Synthetic match");
                require(value(db,"SELECT count(body) FROM capture_packets").equals("10"),"bytes");
                Files.writeString(dir.resolve("expected.txt"),snapshot(db,7));
            }
            store.backup(project,dir.resolve("manual.sqlite"));
            Files.writeString(dir.resolve("fixture.id"),project.id());
            var bad=dir.resolve("fault/projects").resolve(project.id()).resolve("project.sqlite");
            Files.createDirectories(bad.getParent());
            Files.copy(dir.resolve("manual.sqlite"),bad);
            try(var db=DriverManager.getConnection("jdbc:sqlite:"+bad.toUri().toASCIIString()+"?mode=rw");
                var q=db.createStatement()){
                require(q.executeUpdate("UPDATE captures SET stored=stored+1")==1,"inject counter fault");
            }
        }
        System.out.println("PASS "+Workbench.VERSION+" schema=7 tables=37 frames=10 evidence=2");
    }

    private static void verify(Path dir)throws Exception{
        var id=Files.readString(dir.resolve("fixture.id"));
        require(UUID.fromString(id).toString().equals(id),"fixture id");
        var baseline=Files.readString(dir.resolve("expected.txt"));
        var root=dir.resolve("workspace");
        Path backup;
        try(var store=new ProjectStore(root)){
            var project=store.open(id);
            require(store.integrity(project),"upgraded data");
            try(var db=store.connect(project)){
                require(snapshot(db,8).equals(baseline),"migration changed a historical row");
            }
            try(var list=Files.list(root.resolve("backups"))){
                var files=list.toList();
                require(files.size()==1 && files.getFirst().getFileName().toString().startsWith(id+"-before-v8-"),"backup");
                backup=files.getFirst();
            }
            try(var db=read(backup)){require(snapshot(db,7).equals(baseline),"old backup changed");}
            var restored=store.restore(backup,"Restored");
            require(!restored.id().equals(id)&&store.integrity(restored),"restore");
            require(new Inquiries(store,restored).list().size()==2,"restored investigations");
            require(new DiscoveryStore(store,restored).history().getFirst().progress().stored()==10,"restored capture");
        }
        try(var store=new ProjectStore(root);var db=store.connect(store.open(id))){
            require(snapshot(db,8).equals(baseline),"reopen");
            require(store.list().size()==2,"restored copy");
            try(var list=Files.list(root.resolve("backups"))){require(list.count()==1,"unexpected migration");}
        }
        require(Files.mismatch(dir.resolve("desktop.properties"),dir.resolve("original.properties"))==-1,"preferences");
        try(var store=new ProjectStore(dir.resolve("fault"))){
            require(store.unavailableProjects()==1 && store.list().isEmpty(),"inconsistent snapshot accepted");
            try(var db=read(dir.resolve("fault/projects").resolve(id).resolve("project.sqlite"))){
                require(value(db,"PRAGMA user_version").equals("7"),"unsafe migration");
                require(value(db,"SELECT stored FROM captures").equals("11"),"fault mutated");
            }
            try(var list=Files.list(store.root().resolve("backups"))){require(list.findAny().isEmpty(),"unsafe backup");}
        }
        System.out.println("PASS "+Workbench.VERSION+" schema=8 old_tables=37 new_empty=7 before_snapshot=1 restore=1 reopen=1 preferences=identical inconsistent=refused");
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
