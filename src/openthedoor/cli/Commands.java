package openthedoor.cli;

import openthedoor.config.ServerConfig;
import openthedoor.core.Workbench;
import openthedoor.diagnostic.LocalChecks;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** No graphical dependencies. The launcher handles GUI requests. */
public final class Commands {
    private Commands() {}

    /** Project-scoped V2. Listing never starts a service. No secrets in command arguments. */
    public static void network(String[] args) throws IOException {
        if(args.length<3 || !Files.isDirectory(Path.of(args[1]).resolve("projects")))
            throw new IllegalArgumentException("Usage: --network <workspace> <project-id> [listener-id ...]");
        try(var store=new openthedoor.storage.ProjectStore(Path.of(args[1]));
            var service=new openthedoor.network.NetworkService(store,store.open(args[2]))){
            service.load();
            if(args.length==3){
                for(var view:service.listeners())System.out.printf("%s %s %d%n",
                        view.config().id(),view.config().transport(),view.config().port());
                return;
            }
            var stop=new Thread(service::close,"network-shutdown");
            Runtime.getRuntime().addShutdownHook(stop);
            boolean failed=false;
            try{
                for(int i=3;i<args.length;i++){
                    var id=args[i];
                    try{
                        var config=service.listener(id).config();
                        if(!java.net.InetAddress.getByName(config.host()).isLoopbackAddress())
                            throw new IllegalArgumentException("Loopback required");
                        char[] password=new char[0];
                        if(config.transport().secure()){
                            var console=System.console();
                            if(console==null)throw new IllegalStateException("Console required");
                            password=console.readPassword("PKCS12 password: ");
                            if(password==null)throw new IllegalStateException("Cancelled");
                        }
                        try{service.start(id,false,password);}
                        finally{java.util.Arrays.fill(password,'\0');}
                        var view=service.listener(id);
                        System.out.printf("%s %s %s %d %s%n",id,config.transport(),view.state(),view.port(),view.error());
                        failed|=view.state()!=openthedoor.network.State.RUNNING;
                    } catch(IllegalArgumentException|IllegalStateException e){
                        failed=true;
                        System.err.println("Listener unavailable. Check ID, loopback and interactive TLS console.");
                    }
                }
                if(service.active()){
                    System.out.println("Metadata only. Press Enter to stop all listeners.");
                    while(true){int c=System.in.read();if(c<0 || c=='\n' || c=='\r')break;}
                }
            }finally{
                service.stopAll();
                try{Runtime.getRuntime().removeShutdownHook(stop);}catch(IllegalStateException ignored){}
            }
            if(failed || service.listeners().stream().anyMatch(v->v.state()==openthedoor.network.State.FAILED))
                throw new IllegalStateException("Check failed listener sessions.");
        }
    }

    public static void doctor(String[] args) {
        if (args.length > 2) throw new IllegalArgumentException("Usage: --doctor [port]");
        int port = args.length == 2 ? Integer.parseInt(args[1]) : 8080;
        var env = LocalChecks.environment();
        var result = LocalChecks.testPort(port);
        System.out.printf("Java %s%nADB file: %b (optional)%nNpcap DLL: %b (optional)%n127.0.0.1:%d %s%n",
                env.javaVersion(), env.adb(), env.npcap(), port, result);
        if (result != LocalChecks.Port.AVAILABLE) {
            throw new IllegalStateException("Cannot bind this local port. Choose another port or check access.");
        }
    }

    public static ServerConfig configuration(String[] args, int offset, Path file) {
        if (args.length > offset + 3) throw new IllegalArgumentException("Too many arguments. See --help.");
        ServerConfig config = args.length <= offset && Files.notExists(file) ? new ServerConfig()
                : ServerConfig.load(file.toString());
        if (args.length > offset + 1) config.setHost(args[offset + 1]);
        if (args.length > offset + 2) {
            int port = Integer.parseInt(args[offset + 2]);
            if (port == 0) throw new IllegalArgumentException("Port must be 1–65535");
            config.setPort(port);
        }
        return config;
    }

    public static void run(ServerConfig config, Path configPath) throws IOException, InterruptedException {
        switch (config.getMode().toLowerCase(Locale.ROOT)) {
            case "apk", "apk-scan" -> {
                var result = Workbench.analyzeAndSave(config, configPath);
                System.out.println(result.toConsoleString());
                System.out.println("[SCAN] Report written to: " + config.getScanOutput());
            }
            default -> {
                if (!config.getHost().equals("127.0.0.1") && !config.getHost().equals("::1")) {
                    System.err.println("[CONFIG] Check access. This address may accept remote clients.");
                }
                if (config.isSavePackets()) System.err.println("[CONFIG] Raw recording enabled. Files may contain secrets.");
                Workbench.listen(config).runUntilStopped();
            }
        }
    }
}
