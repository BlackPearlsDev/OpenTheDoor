package openthedoor.storage;

import java.nio.file.*;
import java.sql.*;
import java.util.*;
import openthedoor.android.Pcapdroid;

/** Explicit offline review of one closed Android recording. Aggregate measurements only. */
public final class ReadOnly95 {
    public static void main(String[] args)throws Exception{
        if(args.length!=5 || !args[0].equals("--closed-android") || !openthedoor.android.AndroidDevices.validPackage(args[2]))
            throw new IllegalArgumentException("--closed-android DATABASE PACKAGE EXPECTED_STORED NEW_TEMP_FOLDER");
        var path=Path.of(args[1]).toAbsolutePath().normalize();
        WorkspaceFiles.rejectLinks(path);
        if(!Files.isRegularFile(path) || !path.getFileName().toString().equals("project.sqlite")
                || Files.exists(Path.of(path+"-wal")) || Files.exists(Path.of(path+"-journal")))throw new IllegalArgumentException("Need a closed project");
        var folder=Files.createDirectory(Path.of(args[4]));
        try(var db=DriverManager.getConnection("jdbc:sqlite:"+path.toUri()+"?immutable=1&mode=ro");
            var workspace=new ProjectStore(folder)){
            db.createStatement().execute("PRAGMA query_only=ON");
            db.createStatement().execute("PRAGMA trusted_schema=OFF");
            db.setAutoCommit(false);
            var project=workspace.create("Review","");
            String key;
            try(var query=Database.prepare(db,"""
                    SELECT id FROM captures WHERE source='ANDROID' AND filter=? AND state<>'ACTIVE'
                    AND keep_bytes=1 AND stored=? ORDER BY started DESC LIMIT 1""",args[2],Integer.parseInt(args[3]));
                var rs=query.executeQuery()){
                if(!rs.next())throw new IllegalArgumentException("Missing session");
                key=rs.getString(1);
            }
            if(Database.number(db,"SELECT count(*) FROM lab_bindings")!=0)
                throw new IllegalStateException("Profile association requires manual review");
            var source=new InspectionService.Source(true,key);
            var window=AutoWindow.read(db,project,source,0);
            var page=new AutoMessages(workspace,project,source).page(false,window);
            int extensions=0,unknown=0,truncated=0;
            for(var item:window.items()){
                if(item.size()!=item.original())truncated++;
                var trailer=Pcapdroid.trailer(item.link(),item.original(),item.bytes());
                if(trailer.isPresent()){
                    extensions++;
                    if(trailer.get().uid()==-1)unknown++;
                }
            }
            System.out.printf("events=%d validExtensions=%d unknownUid=%d truncated=%d%n",
                    window.items().size(),extensions,unknown,truncated);
            System.out.println(page.stats());
            long sourceBytes=0;
            int readableJson=0,named=0;
            var tally=new TreeMap<String,Integer>();
            for(var row:page.rows()){
                String format=row.format().matches("[A-Z0-9/ →-]{1,48}")?row.format():"OTHER";
                sourceBytes+=row.size();
                if(row.format().equals("JSON") && !row.content().isBlank() && !row.content().equals("•••"))readableJson++;
                if(!row.identity().display().isBlank())named++;
                tally.merge(format+"/"+row.category()+"/"+row.note(),1,Integer::sum);
            }
            System.out.printf("rowSourceBytes=%d jsonWithContent=%d named=%d%n",sourceBytes,readableJson,named);
            System.out.println("rows="+page.rows().size()+" "+tally);
            db.rollback();
        }
        try(var files=Files.walk(folder)){
            if(files.anyMatch(p->p.getFileName().toString().endsWith(".stream")))throw new IllegalStateException("Cleanup");
        }
    }
}
