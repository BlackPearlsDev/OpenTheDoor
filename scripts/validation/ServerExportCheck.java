import java.net.*;
import java.util.*;
import java.io.*;
import java.nio.file.*;
import java.util.concurrent.TimeUnit;
import openthedoor.storage.*;
import openthedoor.scenario.*;

/** Create synthetic input or test an already built offline project with two independent JDK clients. */
public final class ServerExportCheck {
    private static void exchange(Socket peer,String request,String expected)throws IOException{
        peer.getOutputStream().write(HexFormat.of().parseHex(request));
        String actual=HexFormat.of().formatHex(peer.getInputStream().readNBytes(expected.length()/2));
        if(!expected.equals(actual))throw new AssertionError(request+" → "+actual+" != "+expected);
    }
    private static Socket socket(int port)throws Exception{
        var peer=new Socket("127.0.0.1",port);peer.setSoTimeout(3000);return peer;
    }
    public static void main(String[] args)throws Exception{
        var root=Path.of(args[1]).toAbsolutePath();
        if("create".equals(args[0])){
            try(var store=new ProjectStore(root)){
                var project=store.create("Orbite","");
                var db=new ServerStore(store,project);
                var s=db.create(ScenarioKit.template("DEMO"));
                System.out.println(project.id()+" "+s.id());
            }
            return;
        }
        if("export".equals(args[0])){
            long start=System.nanoTime();
            ServerFiles.write(root,"JAVA",ScenarioKit.template("DEMO"));
            System.out.printf(Locale.ROOT,"PASS export_ms=%.2f bytes=%d%n",(System.nanoTime()-start)/1e6,Files.size(root));
            return;
        }
        if(!"test".equals(args[0]))throw new IllegalArgumentException();
        var process=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java.exe").toString(),
            "-Xmx128m","-cp","build;lib/*","ServerMain","--serve","6")
            .directory(root.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try(var log=process.inputReader()){
            String line=log.readLine();System.out.println(line);
            if(line==null||!line.startsWith("LISTEN main 127.0.0.1 "))throw new AssertionError("startup");
            int port=Integer.parseInt(line.split(" ")[3]);
            try(var a=socket(port);var b=socket(port)){
                for(var client:List.of(a,b)){
                    exchange(client,"000101","000181");exchange(client,"000102","000182");
                }
                exchange(a,"000103","00058300000001");
                exchange(b,"000104","00058300000000");
                exchange(b,"000103","00058300000001");
                exchange(a,"000103","00058300000002");
                exchange(a,"000104","00058300000002");
                exchange(b,"000104","00058300000001");
                for(var client:List.of(a,b)){
                    exchange(client,"000105","000184");
                    if(client.getInputStream().read()!=-1)throw new AssertionError("close");
                }
            }
            if(!process.waitFor(20,TimeUnit.SECONDS)||process.exitValue()!=0)throw new AssertionError("exit");
            System.out.println("PASS independent counters A=2 B=1 12/12 full frames, both EOF, exit=0");
        }finally{if(process.isAlive())process.destroyForcibly();}
    }
}
