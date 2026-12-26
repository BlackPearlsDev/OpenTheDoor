import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.zip.*;
import static java.nio.charset.StandardCharsets.*;
import openthedoor.scan.*;
import openthedoor.storage.*;

/** Synthetic standalone run. No imports from personal workspaces and no network calls. */
public class AnalysisBench {
    static final int MIB=1<<20;
    static final long OFFSET=10*MIB+32759;
    static final String LATE="wss://edge.example.net/test";
    static final Analysis.Options OPT=Analysis.Options.DEFAULT;
    static final AtomicLong peak=new AtomicLong();
    static void check(boolean ok,String name) {
        if (!ok) throw new AssertionError(name);
        System.out.println("PASS "+name);
    }
    static void entry(ZipOutputStream zip,String name,byte[] content) throws IOException {
        var e=new ZipEntry(name);
        e.setTime(1700000000000L);
        zip.putNextEntry(e);
        zip.write(content);
        zip.closeEntry();
    }
    static byte[] split(String host,boolean base) throws Exception {
        var buffer=new ByteArrayOutputStream();
        try(var zip=new ZipOutputStream(buffer)){
            entry(zip,"AndroidManifest.xml",("<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\" "
                    +"package=\"org.example.sample\" android:versionCode=\"20\""+(base?"":" split=\"config.arm64\"")
                    +"><application android:label=\"Example\"/></manifest>").getBytes(UTF_8));
            if (base) {
                entry(zip,"assets/config.txt",("{\"service\":\"https://"+host+"/api/v1/login\"}").getBytes(UTF_8));
                entry(zip,"assets/utf8.dat","café 雪 🚙\0chat.example.org\0chat.example.org\0".getBytes(UTF_8));
                entry(zip,"assets/le.bin","\ufefftémoinLE 漢字\0".getBytes(UTF_16LE));
                entry(zip,"assets/be.bin","\ufefftémoinBE 漢字\0".getBytes(UTF_16BE));
                entry(zip,"assets/pretend.swf","plain text".getBytes(UTF_8));
                entry(zip,host.startsWith("one")?"assets/old":"assets/new","same".getBytes(UTF_8));
            } else {
                byte[] elf=new byte[64];
                ByteBuffer.wrap(elf).order(ByteOrder.LITTLE_ENDIAN).putInt(0,0x464c457f).put(4,(byte)2).put(5,(byte)1)
                        .put(6,(byte)1).putShort(16,(short)3).putShort(18,(short)183).putInt(20,1).putShort(52,(short)64);
                entry(zip,"lib/arm64-v8a/libsample.so",elf);
            }
        }
        return buffer.toByteArray();
    }
    static void generate(Path p,String host,int mib) throws Exception {
        try(var zip=new ZipOutputStream(Files.newOutputStream(p))) {
            entry(zip,"manifest.json","{\"name\":\"Example\"}".getBytes(UTF_8));
            entry(zip,"base.apk",split(host,true));
            entry(zip,"config.arm64.apk",split(host,false));
            ZipEntry e=new ZipEntry("assets/bulk");
            e.setTime(1700000000000L);
            zip.putNextEntry(e);
            byte[] zero=new byte[32768];
            for(int i=0;i<mib*32;i++) {
                if (i==320) {
                    zip.write(zero,0,32759);
                    zip.write(LATE.getBytes(UTF_8));
                    zip.write(zero,0,65536-32759-LATE.length());
                    i++;
                } else zip.write(zero);
            }
        }
    }
    static double ms(long start){return (System.nanoTime()-start)/1e6;}
    static Research.Run scan(Research research,Path p,Analysis.Options options) throws Exception {
        long start=System.nanoTime();
        var run=research.analyze(p,options,n->{});
        var d=run.data();
        System.out.printf(Locale.ROOT,"RUN %s archive=%d expanded=%d paths=%d ms=%.2f parser_ms=%d cache=%s peak_heap=%d sha=%s%n",
                p.getFileName(),Files.size(p),d.expandedBytes(),d.artifacts().size(),ms(start),d.durationMs(),run.cached(),peak.get(),d.sha256());
        return run;
    }
    public static void main(String[] args) throws Exception {
        Path dir=Files.createTempDirectory("otd-synth-");
        Path a=dir.resolve("a.bin"), b=dir.resolve("b.bin"), labels=dir.resolve("labels.txt");
        Thread memory=Thread.ofPlatform().daemon().start(()->{
            var rt=Runtime.getRuntime();
            try { while(true) { peak.accumulateAndGet(rt.totalMemory()-rt.freeMemory(),Math::max);Thread.sleep(5); } }
            catch (InterruptedException done) { }
        });
        try (var store=new ProjectStore(dir.resolve("workspace"))) {
            var r=new Research(store,store.create("bench",""));
            generate(a,"one.example.org",12);
            generate(b,"two.example.org",320);
            Files.writeString(labels,"chat.example.org\napi.example.com\nthird.museum\nlocalhost:8080\n192.0.2.3:40\n[2001:db8::1]:8000\n"
                    +"8080\nreadme.txt\njava.util.List\nsample.dll\nassets/icon.png\nABC.app\n");
            var expected=Set.of("chat.example.org","api.example.com","third.museum","localhost:8080","192.0.2.3:40","[2001:db8::1]:8000");
            var found=new TreeSet<String>();
            scan(r,labels,OPT).data().endpoints().forEach(e->found.add(e.value()));
            var extra=new TreeSet<>(found);extra.removeAll(expected);
            var missing=new TreeSet<>(expected);missing.removeAll(found);
            System.out.println("LABELS TP="+(expected.size()-missing.size())+" FP="+extra+" FN="+missing+" detected="+found);
            var first=scan(r,a,OPT);
            var last=scan(r,b,OPT);
            var data=last.data();
            Map<String,String> wanted=Map.of("@","XAPK","base.apk","APK","config.arm64.apk","APK","base.apk!/AndroidManifest.xml","XML",
                    "base.apk!/assets/config.txt","JSON","config.arm64.apk!/lib/arm64-v8a/libsample.so","SO",
                    "base.apk!/assets/pretend.swf","TEXT","manifest.json","JSON");
            var formats=new TreeMap<String,String>();
            data.artifacts().forEach(f->formats.put(f.path(),f.format()));
            System.out.println("FORMATS "+formats);
            check(formats.entrySet().containsAll(wanted.entrySet()),"8 labelled formats");
            var engines=data.facts().stream().filter(f->f.kind().equals("ENGINE")).map(Analysis.Fact::key).distinct().toList();
            check(engines.contains("Android native")&&!engines.contains("Flash"),"native vs fake SWF "+engines);
            for(String value:List.of("café 雪 🚙","témoinLE 漢字","témoinBE 漢字"))
                check(data.facts().stream().anyMatch(f->f.kind().equals("STRING")&&f.value().contains(value)),"Unicode "+value);
            check(data.facts().stream().anyMatch(f->f.kind().equals("ENDPOINT")&&f.value().equals(LATE)
                    &&f.offset()==OFFSET&&f.length()==LATE.length()),"late WSS at "+OFFSET);
            check(data.endpoints().stream().filter(e->e.value().equals("chat.example.org")).count()==1
                    &&data.facts().stream().filter(f->f.value().equals("chat.example.org")&&f.kind().equals("ENDPOINT")).count()>=2,
                    "one address, multiple observations");
            long start=System.nanoTime();
            var diff=r.compare(first.id(),last.id());
            System.out.printf(Locale.ROOT,"DIFF rows=%d ms=%.2f%n",diff.size(),ms(start));
            for (String code:List.of("ADDED","REMOVED","CHANGED","SAME"))
                check(diff.stream().anyMatch(c->c.kind().equals("FILE")&&code.equals(c.state())),"file "+code);
            check(diff.stream().anyMatch(c->c.kind().equals("CONFIG")&&c.state().equals("CHANGED"))
                    &&diff.stream().anyMatch(c->c.kind().equals("ENDPOINT")&&c.state().equals("ADDED")),"configuration and endpoint changes");
            var cached=scan(r,b,OPT);
            check(cached.cached() && cached.data().equals(data),"cache returns equal evidence");
            check(!scan(r,a,new Analysis.Options(OPT.limits(),800,6,true,true,true,"")).cached(),"changed parameters invalidate cache");
            int count=r.runs().size();
            AtomicBoolean decoded=new AtomicBoolean();
            AtomicLong requested=new AtomicLong();
            try {
                r.analyze(b,new Analysis.Options(OPT.limits(),900,6,true,true,true,""),n->{
                    if(n<10000) decoded.set(true);
                    if(decoded.get() && n>100000 && requested.get()==0) { requested.set(System.nanoTime());Thread.currentThread().interrupt(); }
                });
                throw new AssertionError("Cancellation not observed");
            } catch (InterruptedIOException ex) {
                Thread.interrupted();
                System.out.printf(Locale.ROOT,"CANCEL ms=%.3f%n",ms(requested.get()));
                check(r.runs().size()==count,"no cancelled run");
            }
        } finally {
            memory.interrupt();
            System.out.println("PEAK heap="+peak.get()+" max="+Runtime.getRuntime().maxMemory());
            try(var paths=Files.walk(dir)) {
                for(Path p:paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
    }
}
