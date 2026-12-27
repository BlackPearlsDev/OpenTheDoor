package openthedoor.scenario;

import java.io.PrintStream;
import java.nio.file.*;
import java.util.*;
import openthedoor.storage.*;
import openthedoor.network.NetworkService;
import static openthedoor.scenario.Scenario.*;

/** Entry point and explicit finite lifetime shared by the console and exported project. */
public final class ScenarioRunner {
    private ScenarioRunner(){}
    public static void main(String[] args)throws Exception{
        var definition=ServerFiles.read(Path.of("server.json"));
        if(Arrays.equals(args,new String[]{"--test"})){
            var results=ScenarioTests.run(definition,()->false);
            for(var test:results)System.out.println(test.status()+" "+test.micros()+" us "+test.error());
            String status=ScenarioTests.status(results);
            System.out.println(status+" "+results.size());
            if(!status.equals("PASS"))throw new IllegalStateException(status);
        }else if(args.length==2&&args[0].equals("--serve")){
            var dir=ServerFiles.local(Path.of("workspace"),false);
            if(!Files.exists(dir))Files.createDirectory(dir);
            if(!Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS))throw new IllegalArgumentException("WORKSPACE");
            try(var store=new ProjectStore(dir)){
                var project=store.create("Lab "+UUID.randomUUID(),"");
                var db=new ServerStore(store,project);
                // A fresh local project isolates every standalone process.
                var saved=db.create(definition.version(1));
                serve(store,project,saved,Integer.parseInt(args[1]),System.out);
            }
        }else throw new IllegalArgumentException("--test | --serve 1..3600");
    }
    public static void serve(ProjectStore store,Project project,Server server,int seconds,PrintStream out)throws Exception{
        if(seconds<1||seconds>3600)throw new IllegalArgumentException("DURATION");
        try(var network=new NetworkService(store,project);
            var app=new ServerRuntime(new ServerStore(store,project),server,network,false,false,"",new char[0])){
            var hook=new Thread(app::close);
            Runtime.getRuntime().addShutdownHook(hook);
            try{
                app.live().listeners().forEach((endpoint,slot)->out.println("LISTEN "+endpoint+" 127.0.0.1 "+network.listener(slot).port()));
                out.flush();
                for(int i=0;i<seconds&&app.live().running();i++)Thread.sleep(1000);
                if(!app.live().running())throw new IllegalStateException("INTERRUPTED");
            }finally{Runtime.getRuntime().removeShutdownHook(hook);}
        }
    }
}
