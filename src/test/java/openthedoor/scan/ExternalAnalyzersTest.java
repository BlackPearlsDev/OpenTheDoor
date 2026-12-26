package openthedoor.scan;

import openthedoor.scan.Analysis.Fact;
import openthedoor.scan.Analysis.Options;
import openthedoor.scan.ExternalAnalyzers.State;
import openthedoor.storage.ProjectStore;
import openthedoor.storage.Research;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.zip.*;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

/** Only the test JVM is ever started. The mock SDK contains inert bytes. */
final class ExternalAnalyzersTest {
    @TempDir Path temp;
    private static final String VERSION="36.0.0";
    private static final boolean WINDOWS=File.separatorChar=='\\';

    private Path sdkFile(Path sdk,String version,String declaredVersion) throws IOException {
        Path folder=Files.createDirectories(sdk.resolve("build-tools").resolve(version));
        Files.writeString(folder.resolve("source.properties"),"Pkg.Revision="+declaredVersion+"\n");
        return Files.writeString(folder.resolve(WINDOWS?"aapt2.exe":"aapt2"),"test data only");
    }

    @Test void discoveryChecksLocalSdkRevisionAndPinsContentWithoutRunningIt() throws Exception {
        Path sdk=temp.toRealPath().resolve("SDK with spaces");
        var roots=List.of(sdk);
        assertEquals(State.NOT_INSTALLED,ExternalAnalyzers.detect(roots).state());
        sdkFile(sdk,"35.0.0","34.0.0");
        assertEquals(State.INCOMPATIBLE,ExternalAnalyzers.detect(roots).state());
        var incomplete=sdkFile(sdk,"36.1.0","36.1.0");
        Files.delete(incomplete.resolveSibling("source.properties"));
        sdkFile(sdk,"34.0.0","34.0.0");
        Path file=sdkFile(sdk,VERSION,VERSION);
        var tool=ExternalAnalyzers.detect(roots);
        assertEquals(State.AVAILABLE,tool.state());
        assertEquals(file,tool.binary());
        assertEquals(VERSION,tool.version());
        assertEquals(sha(file),tool.hash());
        Files.writeString(file,"other version");
        assertNotEquals(tool.cacheId(),ExternalAnalyzers.detect(roots).cacheId());
        assertEquals(State.NOT_INSTALLED,ExternalAnalyzers.detect(List.of(sdk.resolve("..").resolve(sdk.getFileName()))).state());
    }

    private static String sha(Path input) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(input)));
    }

    private Path apk(String... names) throws IOException {
        Path input=Files.createTempFile(temp,"local ",".apk");
        try(var out=new ZipOutputStream(Files.newOutputStream(input))){
            for(String name:names){
                out.putNextEntry(new ZipEntry(name));
                out.write(("bytes "+name).getBytes(UTF_8));
                out.closeEntry();
            }
        }
        return input;
    }

    @Test void stagedArchiveContainsOnlyTheTwoVerifiedRootResources() throws Exception {
        var input=apk("AndroidManifest.xml","resources.arsc","classes.dex","lib/worker.dll",
                "assets/AndroidManifest.xml","assets/input.apk");
        var output=temp.resolve("input.apk");
        String hash=sha(input);
        ExternalAnalyzers.prepare(input,output,Options.DEFAULT,hash);
        try(var archive=new ZipFile(output.toFile())){
            assertEquals(2,archive.size());
            for(String name:List.of("AndroidManifest.xml","resources.arsc")){
                var member=archive.getEntry(name);
                assertNotNull(member);
                try(var in=archive.getInputStream(member)){
                    assertEquals("bytes "+name,new String(in.readAllBytes(),UTF_8));
                }
            }
        }
        assertEquals(hash,sha(input));
        assertThrows(IOException.class,()->ExternalAnalyzers.prepare(input,output,Options.DEFAULT,hash));
        assertThrows(IOException.class,()->ExternalAnalyzers.prepare(input,temp.resolve("edited"),Options.DEFAULT,"0".repeat(64)));
        var reduced=new Options(new ScanLimits(2048,4096,2,1,1),1,4,false,false,false,"");
        assertThrows(IOException.class,()->ExternalAnalyzers.prepare(input,temp.resolve("over"),reduced,hash));
        for(var bad:List.of(apk("classes.dex"),apk("../outside","AndroidManifest.xml"))){
            assertThrows(IOException.class,()->ExternalAnalyzers.prepare(bad,temp.resolve(bad.getFileName()+".tmp"),Options.DEFAULT,sha(bad)));
        }
        assertFalse(Files.exists(temp.resolve("outside")));
    }

    @Test void missingSdkAfterApprovalAllowsRetryAndKeepsTheOfflineCacheIndependent() throws Exception {
        var sdk=temp.toRealPath().resolve("SDK");
        var binary=sdkFile(sdk,VERSION,VERSION);
        var approved=ExternalAnalyzers.detect(List.of(sdk));
        assertEquals(State.AVAILABLE,approved.state());
        Files.delete(binary);
        var input=apk("AndroidManifest.xml");
        try(var store=new ProjectStore(temp.resolve("workspace"))){
            var research=new Research(store,store.create("offline",""));
            var internal=research.analyze(input,Options.DEFAULT,n->{});
            assertFalse(internal.cached());
            for(int i=0;i<2;i++){
                var failed=research.analyze(input,Options.DEFAULT,n->{},approved);
                assertFalse(failed.cached());
                assertTrue(failed.data().limited());
                assertEquals(internal.data().sha256(),failed.data().sha256());
                assertEquals(1,failed.data().facts().stream().filter(f->f.kind().equals("WARNING")
                        && f.key().equals("AAPT2_ERROR") && f.analyzer().equals("aapt2")).count());
            }
            var cached=research.analyze(input,Options.DEFAULT,n->{});
            assertTrue(cached.cached());
            assertEquals(internal.data(),cached.data());
        }
    }

    @Test void badgingOutputIsBoundedAndHasNoFabricatedOffset() throws Exception {
        String result="""
                package: name='org.example.app' versionCode='42' versionName='4.2' platformBuildVersionName='16'
                application-label:'Café 雪'
                application-label-es:'Otro'
                uses-permission: name='android.permission.INTERNET'
                debug private material
                """;
        var facts=ExternalAnalyzers.parse(result,VERSION);
        assertEquals(Map.of("aapt2.label","Café 雪","aapt2.package","org.example.app",
                "aapt2.versionCode","42","aapt2.versionName","4.2"),
                facts.stream().collect(Collectors.toMap(Fact::key,Fact::value)));
        for(var f:facts){
            assertEquals("@",f.path());
            assertEquals(-1,f.offset());
            assertEquals(0,f.length());
            assertEquals("aapt2",f.analyzer());
            assertEquals(VERSION,f.analyzerVersion());
        }
        for(String invalid:List.of("application-label:'only'","package: name='"+"x".repeat(5000)+"'","diagnostic"))
            assertThrows(IOException.class,()->ExternalAnalyzers.parse(invalid,VERSION));
    }

    /** A controlled child, unrelated to the selected client or any installed SDK. */
    public static final class Probe {
        public static void main(String[] args) throws Exception {
            switch(args[0]){
                case "ok" -> System.out.print("ok");
                case "tooLarge" -> System.out.write(new byte[600000]);
                case "error" -> { System.err.print("private diagnostic"); System.exit(2); }
                case "wait" -> {
                    Files.writeString(Path.of("started"),String.valueOf(ProcessHandle.current().pid()));
                    Thread.sleep(20000);
                }
            }
        }
    }

    private ProcessBuilder probe(String mode) throws Exception {
        Path java=Path.of(System.getProperty("java.home"),"bin",WINDOWS?"java.exe":"java");
        String classes=Path.of(Probe.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        var builder=new ProcessBuilder(java.toString(),"-cp",classes,Probe.class.getName(),mode)
                .directory(temp.toFile()).redirectErrorStream(true);
        for(String key:List.of("JAVA_TOOL_OPTIONS","_JAVA_OPTIONS","JDK_JAVA_OPTIONS"))
            builder.environment().remove(key);
        return builder;
    }

    @Test @Timeout(30) void subprocessBoundsOutputAndLifetimeAndWithholdsDiagnostics() throws Exception {
        assertEquals("ok",new String(ExternalAnalyzers.execute(probe("ok"),10000),UTF_8));
        var error=assertThrows(IOException.class,()->ExternalAnalyzers.execute(probe("error"),10000));
        assertFalse(error.toString().contains("private diagnostic"));
        assertThrows(IOException.class,()->ExternalAnalyzers.execute(probe("tooLarge"),10000));
        assertTimeout(Duration.ofSeconds(8),()->
                assertThrows(IOException.class,()->ExternalAnalyzers.execute(probe("wait"),250)));
    }

    @Test @Timeout(25) void interruptionStopsTheActualChildAndPropagatesCancellation() throws Exception {
        var builder=probe("wait");
        var error=new AtomicReference<Throwable>();
        var worker=Thread.ofPlatform().start(()->{
            try { ExternalAnalyzers.execute(builder,15000); }
            catch(Throwable failure){error.set(failure);}
        });
        Path marker=temp.resolve("started");
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
        String pid="";
        try {
            while(worker.isAlive() && System.nanoTime()<deadline){
                if(Files.exists(marker) && !(pid=Files.readString(marker)).isBlank())break;
                Thread.sleep(20);
            }
            assertFalse(pid.isBlank());
        } finally {
            worker.interrupt();
            worker.join(3000);
        }
        assertFalse(worker.isAlive());
        assertInstanceOf(InterruptedIOException.class,error.get());
        var process=ProcessHandle.of(Long.parseLong(pid));
        if(process.isPresent())process.get().onExit().get(3,TimeUnit.SECONDS);
        assertTrue(process.isEmpty() || !process.get().isAlive());
    }
}
