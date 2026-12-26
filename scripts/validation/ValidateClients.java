import java.nio.file.*;
import java.util.*;
import java.util.stream.*;
import java.util.zip.*;
import static java.nio.charset.StandardCharsets.*;
import openthedoor.scan.*;
import openthedoor.scan.Analysis.*;
import openthedoor.storage.*;

/** Offline study, cross-compiled against both releases. Contents never loaded into the VM. */
public class ValidateClients {
    static String join(Stream<String> names){return names.distinct().sorted().collect(Collectors.joining("|"));}
    static long ms(long t){return (System.nanoTime()-t)/1_000_000;}
    static void client(Path file,Path work) throws Exception {
        try(var store=new ProjectStore(work)){
            var r=new Research(store,store.create("study",""));
            var minimal=new Options(ScanLimits.DEFAULT,0,4,false,false,false,"");
            long t=System.nanoTime();
            var quick=r.analyze(file,minimal,x->{});
            long fast=ms(t);
            t=System.nanoTime();
            var first=r.analyze(file,Options.DEFAULT,x->{});
            long full=ms(t);
            var d=first.data();
            t=System.nanoTime();
            var second=r.analyze(file,Options.DEFAULT,x->{});
            long warm=ms(t);
            if(quick.cached()||first.cached()||!second.cached()||!second.data().equals(d))throw new AssertionError("Cache");
            var facts=d.facts();
            var markers=List.of("https://api.orchid.example.org/v1/profile","wss://chat.orchid.example.org/lobby",
                "https://login.example.net/session","https://native.example.net/api","https://orchid.example.org/api/config",
                "wss://orchid.example.org/lobby","cdn.orchid.example.net");
            System.out.printf("%s,%s,%d,%s,%d,%s,%s,%s,%s,%d,%d,%d,%d,%d,%d,%s,%s,%s%n",file.getFileName(),
              d.sha256(),Files.size(file),d.format(),d.artifacts().size(),
              join(facts.stream().filter(f->f.kind().equals("ENGINE")).map(Fact::key)),
              join(facts.stream().filter(f->Set.of("android.versionCode","android.label.resolved","android.versionName.resolved","android.versionName","android.package","il2cpp.version","cli.assemblyVersion").contains(f.key())&&!f.value().startsWith("@")).map(Fact::value)),
              join(d.artifacts().stream().map(Artifact::format)),d.artifacts().getFirst().support(),
              fast,full,warm,d.durationMs(),facts.size(),d.endpoints().size(),
              join(d.endpoints().stream().map(e->markers.indexOf(e.value())+1).filter(i->i>0).map(String::valueOf)),
              d.limited(),join(facts.stream().filter(f->f.kind().equals("WARNING")).map(Fact::key)));
        }
    }

    static void truth(Path dir)throws Exception{
        List<String> truth=List.of("player-auth.services.api.unity.com","playintegrity.googleapis.com","docs.unity3d.com",
            "www.msftconnecttest.com","connectivitycheck.gstatic.com","firebasecrashlytics.googleapis.com","o7.ingest.sentry.io",
            "www.googleapis.com","playintegrity.googleapis.com.example.test","notmsftconnecttest.com","localhost",
            "127.0.0.1","cdn.example.net","192.0.2.115","x.org","2001:db8::17","short.fr","example.co.uk");
        List<String> expected=List.of("UNITY","ANDROID_SDK","REFERENCE","SYSTEM","SYSTEM","CRASH","CRASH","THIRD_PARTY",
            "UNKNOWN","UNKNOWN","LOCAL","LOCAL","CDN");
        List<String> negative=List.of("999.1.1.1","1.2.3.999","3.4.5","System.Net","java.util.List","com.example.Client",
            "C:\\config\\settings.json","/usr/local/bin","2..0","-bad.example.com","a..host.example.com");
        String text=String.join("\n",truth)+"\n"+String.join("\n",negative)+"\n";
        var sample=Files.writeString(dir.resolve("labels.txt"),text,UTF_8);
        var d=new UniversalAnalyzer().analyze(sample,Options.DEFAULT,x->{});
        var roles=new LinkedHashMap<String,String>();
        d.endpoints().forEach(e->roles.put(e.value(),e.category()));
        var miss=new LinkedHashSet<>(truth);miss.removeAll(roles.keySet());
        var fp=new LinkedHashSet<>(roles.keySet());fp.removeAll(truth);
        long ok=IntStream.range(0,expected.size()).filter(i->expected.get(i).equals(roles.get(truth.get(i)))).count();
        System.err.printf("LABELS %s bytes=%d SHA=%s TP=%d FP=%d FN=%d classified=%d/%d missing=%s extra=%s %s%n",
             dir, Files.size(sample),d.sha256(),truth.size()-miss.size(),fp.size(),miss.size(),ok,expected.size(),miss,fp,roles);
        var enc=dir.resolve("encodings.zip");
        int found=0,offsets=0,charsets=0;
        var codecs=List.of(UTF_8,UTF_16LE,UTF_16BE);
        String prefix="café 雪 🚙\0",suffix="wss://edge.example.net/test";
        try(var zip=new ZipOutputStream(Files.newOutputStream(enc))){
            for(var charset:codecs){
                var entry=new ZipEntry(charset.name()+".bin");
                entry.setTime(1700000000000L);
                zip.putNextEntry(entry);zip.write((prefix+suffix+"\0").getBytes(charset));zip.closeEntry();
            }
        }
        var e=new UniversalAnalyzer().analyze(enc,Options.DEFAULT,x->{});
        for(var c:codecs){
            var observations=e.facts().stream().filter(f->f.kind().equals("ENDPOINT") && f.path().endsWith(c.name()+".bin") && f.value().equals(suffix)).toList();
            if(!observations.isEmpty()) found++;
            if(observations.stream().anyMatch(f->f.offset()==prefix.getBytes(c).length&&f.length()==suffix.getBytes(c).length))offsets++;
            if(observations.stream().anyMatch(f->f.encoding().equals(c.name()) || c.equals(UTF_8)&&f.encoding().equals("ASCII")))charsets++;
            System.err.println(observations);
        }
        System.err.printf("ENC bytes=%d SHA=%s found=%d offsets=%d encodings=%d /3%n",Files.size(enc),e.sha256(),found,offsets,charsets);
    }
    public static void main(String[] args)throws Exception{
        var dir=Files.createDirectory(Path.of(args[0]));
        truth(dir);
        System.out.println("sample,sha256,bytes,format,files,engines,versions,formats,support,quick_ms,full_ms,cached_ms,scan_ms,facts,addresses,markers,limited,warnings");
        for(int i=1;i<args.length;i++){
            Path f=Path.of(args[i]);
            try{client(f,dir.resolve("sample"+i));}catch(Exception|AssertionError ex){System.err.println("FAIL "+f.getFileName());ex.printStackTrace();}
        }
    }
}
