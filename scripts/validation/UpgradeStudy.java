import java.nio.file.*;
import java.util.*;
import openthedoor.scan.*;
import openthedoor.storage.*;
import openthedoor.core.Workbench;
/** Compile with dev.3. Reopen using dev.4, then check restoration of both dev.3 snapshots. */
public class UpgradeStudy {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args)throws Exception {
        var root=Path.of(args[0]);
        try(var store=new ProjectStore(root.resolve("workspace"))){
            if(args[1].equals("create")){
                var p=store.create("migration","data");
                p=store.update(p,p.name(),p.description(),"marker","test",p.quotaBytes());
                var run=new Research(store,p).analyze(null,Analysis.Options.DEFAULT,x->{});
                check(run.data().facts().size()>0);
                Files.writeString(root.resolve("counts"),run.data().facts().size()+":"+store.endpointCount(p,"",""));
                store.backup(p,root.resolve("dev3.sqlite"));
            }else{
                var old=store.list().getFirst();
                Path backup;
                try(var files=Files.list(store.root().resolve("backups"))){backup=files.filter(f->f.toString().contains("before-v5")).findFirst().orElseThrow();}
                var restored=store.restore(root.resolve("dev3.sqlite"),"From dev3");
                var safety=store.restore(backup,"Safety");
                for(var p:List.of(old,restored,safety)){
                    var r=new Research(store,p);
                    check(p.notes().equals("marker")&&store.integrity(p)&&store.reports(p).size()==1);
                    var run=r.load(r.runs().getFirst().id());
                    check(Files.readString(root.resolve("counts")).equals(run.data().facts().size()+":"+store.endpointCount(p,"","")));
                    try(var c=store.connect(p);var s=c.createStatement();var result=s.executeQuery("PRAGMA user_version")){
                        check(result.next()&&result.getInt(1)==5);
                    }
                    check(!r.analyze(null,Analysis.Options.DEFAULT,x->{}).cached());
                }
            }
            System.out.println("PASS "+args[1]+" "+Workbench.VERSION+" "+Files.readString(root.resolve("counts")));
        }
    }
}
