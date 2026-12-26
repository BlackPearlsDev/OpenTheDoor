import java.nio.file.*;
import java.util.*;
import openthedoor.scan.*;
import openthedoor.storage.*;
/** Run only with explicit local approval, after reviewing the SDK path and expected digest. */
public class CheckAdapter {
    public static void main(String[] args)throws Exception {
        var tool=ExternalAnalyzers.detect();
        System.out.println("state="+tool.state()+" version="+tool.version()+" SHA256="+tool.hash());
        if(args.length<3||tool.state()!=ExternalAnalyzers.State.AVAILABLE||!tool.hash().equalsIgnoreCase(args[0]))
            throw new IllegalStateException("Check the installed SDK first");
        try(var store=new ProjectStore(Files.createDirectory(Path.of(args[1])))){
            var project=store.create("sdk","local lab");
            var r=new Research(store,project);
            for(int i=2;i<args.length;i++){
                Path f=Path.of(args[i]);
                long t=System.nanoTime();
                var run=r.analyze(f,Analysis.Options.DEFAULT,n->{},tool);
                long elapsed=(System.nanoTime()-t)/1000000;
                var d=run.data();
                var values=d.facts().stream().filter(a->a.analyzer().equals("aapt2")).toList();
                System.out.printf("%s full_ms=%d scan_ms=%d %s%n",f.getFileName(),elapsed,d.durationMs(),
                        values.stream().map(a->a.key()+"="+a.value()).toList());
                var label=Coverage.value(d,"aapt2.label");
                if(run.cached()||label.isBlank()||!Coverage.value(d,"android.label.resolved","android.label").equals(label)
                   ||!Coverage.value(d,"android.package").equals(Coverage.value(d,"aapt2.package"))
                   ||!Coverage.value(d,"android.versionName.resolved","android.versionName").equals(Coverage.value(d,"aapt2.versionName")))
                    throw new AssertionError("Disagreement");
                var again=r.analyze(f,Analysis.Options.DEFAULT,n->{},tool);
                if(!again.cached()||!again.data().equals(d))throw new AssertionError("Cache");
            }
        }
    }
}
