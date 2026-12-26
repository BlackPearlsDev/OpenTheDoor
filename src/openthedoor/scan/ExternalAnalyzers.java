package openthedoor.scan;

import openthedoor.scan.Analysis.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import java.util.zip.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Explicitly registered local tools only. Discovery never starts a process. */
public final class ExternalAnalyzers {
    private ExternalAnalyzers() {}
    public enum State { AVAILABLE, NOT_INSTALLED, INCOMPATIBLE, DISABLED, ERROR, UPDATE_AVAILABLE }
    public static final class Tool {
        private final Path binary;
        private final State state;
        private final String version,hash;
        private Tool(Path binary,State state,String version,String hash) {
            this.binary=binary; this.state=state; this.version=version; this.hash=hash;
        }
        public Path binary(){return binary;}
        public State state(){return state;}
        public String version(){return version;}
        public String hash(){return hash;}
        public String cacheId(){return "aapt2/1/"+version+"/"+hash;}
    }
    private static final Pattern REV=Pattern.compile("([1-9][0-9])\\.([0-9]{1,3})\\.([0-9]{1,3})");
    private static final System.Logger LOG=System.getLogger(ExternalAnalyzers.class.getName());
    private static MessageDigest sha(){
        try{return MessageDigest.getInstance("SHA-256");}
        catch(NoSuchAlgorithmException e){throw new AssertionError(e);}
    }
    private static boolean local(Path file)throws IOException{
        if(!file.isAbsolute() || file.toString().startsWith("\\\\") || !file.normalize().equals(file))return false;
        Path current=file.getRoot();
        for(Path part:file){
            current=current.resolve(part);
            var info=Files.readAttributes(current,java.nio.file.attribute.BasicFileAttributes.class,NOFOLLOW_LINKS);
            if(info.isSymbolicLink()||info.isOther())return false;
        }
        return true;
    }
    private static String hash(Path file)throws IOException{
        if(!local(file)||!Files.isRegularFile(file,NOFOLLOW_LINKS))throw new IOException("Invalid SDK executable");
        try(var in=Files.newInputStream(file,NOFOLLOW_LINKS)){
            var digest=sha();
            byte[] buf=new byte[32768];
            int total=0,n;
            while((n=in.read(buf))!=-1) {
                UniversalAnalyzer.checkpoint();
                if((total+=n)>(64<<20))throw new IOException("SDK executable too large");
                digest.update(buf,0,n);
            }
            if(total==0)throw new IOException("Empty SDK executable");
            return HexFormat.of().formatHex(digest.digest());
        }
    }
    public static Tool detect(){
        try {
            var roots=new LinkedHashSet<Path>();
            for(var key:List.of("ANDROID_HOME","ANDROID_SDK_ROOT","LOCALAPPDATA")){
                var env=System.getenv(key);
                if(env!=null && !env.isBlank())roots.add(key.equals("LOCALAPPDATA")?Path.of(env,"Android","Sdk"):Path.of(env));
            }
            return detect(roots);
        } catch(RuntimeException e){return new Tool(null,State.ERROR,"","");}
    }
    static Tool detect(Collection<Path> roots) {
        Tool result=new Tool(null,State.NOT_INSTALLED,"","");
        int best=0;
        for(var sdk:roots) {
            var builds=sdk.resolve("build-tools");
            try {
                if(!local(builds))continue;
                try(var dirs=Files.list(builds)){
                    for(Path dir:dirs.limit(128).toList()){
                        String version=dir.getFileName().toString();
                        var m=REV.matcher(version);
                        if(!m.matches() || !local(dir))continue;
                        var binary=dir.resolve(File.separatorChar=='\\'?"aapt2.exe":"aapt2");
                        if(!Files.isRegularFile(binary,NOFOLLOW_LINKS))continue;
                        int major=Integer.parseInt(m.group(1));
                        int number=major*1000000+Integer.parseInt(m.group(2))*1000+Integer.parseInt(m.group(3));
                        if(number<=best)continue;
                        var source=dir.resolve("source.properties");
                        var props=new Properties();
                        if(Files.isRegularFile(source,NOFOLLOW_LINKS)&&local(source)&&Files.size(source)<=65536)
                            try(var in=Files.newInputStream(source,NOFOLLOW_LINKS)){props.load(in);}
                        if(!version.equals(props.getProperty("Pkg.Revision")) || major<30 || major>36){
                            if(best==0)result=new Tool(binary,State.INCOMPATIBLE,version,"");
                            continue;
                        }
                        result=new Tool(binary,State.AVAILABLE,version,hash(binary));
                        best=number;
                    }
                }
            }catch(NoSuchFileException absent){/* optional SDK */}
            catch(IOException|RuntimeException e){if(best==0)result=new Tool(null,State.ERROR,"","");}
        }
        return result;
    }

    /** Rebuild a minimal archive. Neither file names nor executable code from the APK enter argv. */
    static void prepare(Path source,Path apk,Options options,String expected)throws IOException {
        var digest=sha();
        try(var input=new DigestInputStream(Files.newInputStream(source,NOFOLLOW_LINKS),digest);
            var out=new ZipOutputStream(Files.newOutputStream(apk,StandardOpenOption.CREATE_NEW))){
            var copied=new HashSet<String>();
            new ArchiveReader(options.limits(),(path,in)->{
                if(!Set.of("AndroidManifest.xml","resources.arsc").contains(path))return;
                copied.add(path);
                out.putNextEntry(new ZipEntry(path));
                int total=0,n;
                byte[] buf=new byte[32768];
                while((n=in.read(buf))!=-1){
                    UniversalAnalyzer.checkpoint();
                    if((total+=n)>(16<<20))throw new IOException("SDK entry too large");
                    out.write(buf,0,n);
                }
                out.closeEntry();
            }).read(input);
            if(!copied.contains("AndroidManifest.xml")||!HexFormat.of().formatHex(digest.digest()).equals(expected))
                throw new IOException("Unverified APK");
        }
    }
    static byte[] execute(ProcessBuilder builder,long timeoutMs)throws IOException {
        var process=builder.start();
        try {
            process.getOutputStream().close();
            var reader=new FutureTask<byte[]>(()->{
                try(var in=process.getInputStream()){
                    var bytes=in.readNBytes(524289);
                    if(bytes.length>524288)throw new IOException("SDK output limit");
                    return bytes;
                }
            });
            Thread.ofVirtual().start(reader);
            long deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(timeoutMs);
            try {
                while(!process.waitFor(40,TimeUnit.MILLISECONDS)){
                    if(System.nanoTime()>=deadline)throw new IOException("SDK timeout");
                    if(reader.isDone())reader.get();
                }
                if(process.exitValue()!=0)throw new IOException("SDK exit "+process.exitValue());
                return reader.get(1,TimeUnit.SECONDS);
            } catch(InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("SDK cancelled");
            } catch(ExecutionException|TimeoutException e){throw new IOException("SDK output error");}
            finally{reader.cancel(true);}
        } finally {
            if(process.isAlive()){
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
                try{process.waitFor(1,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
            }
            process.getInputStream().close();
            process.getErrorStream().close();
        }
    }
    private static final Pattern FIELD=Pattern.compile("(?:^package: | )(name|versionName|versionCode)='([^'\\p{Cntrl}]{1,256})'");
    static List<Fact> parse(String text,String version)throws IOException {
        Map<String,String> values=new LinkedHashMap<>();
        for(String line:text.lines().limit(8192).toList()){
            if(line.startsWith("package: ") && line.length()<=4096){
                var match=FIELD.matcher(line);
                while(match.find())values.putIfAbsent(match.group(1).equals("name")?"package":match.group(1),match.group(2));
            }
            if(line.matches("application-label:'[^'\\p{Cntrl}]{1,256}'"))
                values.putIfAbsent("label",line.substring(19,line.length()-1));
        }
        if(!values.containsKey("package"))throw new IOException("SDK output unrecognized");
        var facts=new ArrayList<Fact>();
        values.forEach((key,value)->facts.add(new Fact("METADATA","aapt2."+key,value,"@",-1,0,
                "STRUCTURED","AAPT2_BADGING","CONFIRMED","aapt2",version)));
        return facts;
    }
    public static Analysis enrich(Tool tool,Path source,Options options,Analysis data)throws IOException {
        if(tool==null||!data.format().equals("APK"))return data;
        long start=System.nanoTime();
        var facts=new ArrayList<>(data.facts());
        boolean failed=false;
        try {
            if(tool.state()!=State.AVAILABLE)throw new IOException("SDK unavailable");
            Path dir=Files.createTempDirectory("otd-aapt2-");
            Path apk=dir.resolve("input.apk");
            try {
                prepare(source,apk,options,data.sha256());
                UniversalAnalyzer.checkpoint();
                if(!hash(tool.binary()).equals(tool.hash()))throw new IOException("SDK changed");
                var builder=new ProcessBuilder(tool.binary().toString(),"dump","badging","input.apk")
                        .directory(dir.toFile()).redirectErrorStream(true);
                builder.environment().keySet().removeIf(k->!k.equalsIgnoreCase("SystemRoot")&&!k.equalsIgnoreCase("WINDIR"));
                for(String key:List.of("TMP","TEMP","TMPDIR"))builder.environment().put(key,dir.toString());
                var result=parse(new String(execute(builder,15000),UTF_8),tool.version());
                facts.addAll(result);
                for(var field:result) {
                    String internal=switch(field.key()){
                        case "aapt2.label" -> Coverage.value(data,"android.label.resolved","android.label");
                        case "aapt2.versionName" -> Coverage.value(data,"android.versionName.resolved","android.versionName");
                        case "aapt2.versionCode" -> Coverage.value(data,"android.versionCode");
                        default -> Coverage.value(data,"android.package");
                    };
                    if(!internal.isBlank() && !internal.equals(field.value()))
                        facts.add(new Fact("WARNING","AAPT2_DIFFERENCE",field.key(),"@",-1,0,
                                "STRUCTURED","AAPT2_BADGING","UNKNOWN","aapt2",tool.version()));
                }
                LOG.log(System.Logger.Level.INFO,"AAPT2 dump badging completed");
            } finally {
                Files.deleteIfExists(apk);
                Files.deleteIfExists(dir);
            }
        } catch(InterruptedIOException interrupted){throw interrupted;}
        catch(IOException|RuntimeException error) {
            UniversalAnalyzer.checkpoint();
            failed=true;
            LOG.log(System.Logger.Level.WARNING,"AAPT2 check failed ({0})",error.getClass().getSimpleName());
            facts.add(new Fact("WARNING","AAPT2_ERROR","APK","@",-1,0,"","AAPT2_BADGING","UNKNOWN","aapt2",tool.version()));
        }
        return new Analysis(data.sha256(),data.format(),data.entries(),data.expandedBytes(),
                data.durationMs()+(System.nanoTime()-start)/1000000,data.limited()||failed,data.artifacts(),facts,data.endpoints());
    }
}
