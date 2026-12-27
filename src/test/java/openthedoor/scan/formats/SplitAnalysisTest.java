package openthedoor.scan.formats;

import openthedoor.scan.Analysis;
import openthedoor.scan.Coverage;
import openthedoor.scan.UniversalAnalyzer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

import static java.nio.charset.StandardCharsets.UTF_8;
import static openthedoor.scan.formats.FixturesTestData.*;
import static org.junit.jupiter.api.Assertions.*;

final class SplitAnalysisTest {
    private static byte[] archive(Map<String,byte[]> entries) throws IOException {
        var bytes=new ByteArrayOutputStream();
        try(var zip=new ZipOutputStream(bytes)) {
            for(var item:new TreeMap<>(entries).entrySet()) {
                var entry=new ZipEntry(item.getKey());
                entry.setTime(1_700_000_000_000L);
                zip.putNextEntry(entry);
                zip.write(item.getValue());
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    @Test void splitEvidenceSurvivesActualStreamingAndProtocolClassification(@TempDir Path home) throws IOException {
        String split="<manifest package='test.synthetic' versionCode='42' split='config.arm64_v8a'/>";
        byte[] base=archive(Map.of("AndroidManifest.xml",binaryManifest(false),"classes.dex",dex(),
                "assets/global-metadata.dat",il2cpp(29)));
        byte[] binaries=archive(Map.of("AndroidManifest.xml",split.getBytes(UTF_8),
                "lib/arm64-v8a/libil2cpp.so",linkedElf(true,false)));
        byte[] bundle=archive(Map.of("manifest.json","{}".getBytes(UTF_8),"base.apk",base,"config.apk",binaries));
        Path file=Files.write(home.resolve("example.data"),bundle);
        var result=new UniversalAnalyzer().analyze(file,Analysis.Options.DEFAULT,n->{});
        assertEquals("XAPK",result.format());
        assertEquals("Synthétique",Coverage.androidLabel(result,"test.synthetic",42));
        assertEquals("",Coverage.androidLabel(result,"test.synthetic",43));
        assertEquals("",Coverage.androidLabel(result,"test.other",42));
        assertEquals("",Coverage.androidLabel(result,"test.synthetic",-1));
        assertEquals(8,result.entries());
        assertEquals(2,result.artifacts().stream().filter(a->a.format().equals("APK")).count());
        assertEquals(2,result.facts().stream().filter(f->f.key().equals("android.splitGroup")).count());
        assertTrue(result.facts().stream().anyMatch(f->f.key().equals("Unity IL2CPP")
                && f.path().equals("config.apk!/lib/arm64-v8a/libil2cpp.so") && f.status().equals("LIKELY")));
        assertTrue(result.facts().stream().anyMatch(f->f.key().equals("IL2CPP_LITERAL")
                && f.path().equals("base.apk!/assets/global-metadata.dat") && f.offset()==264));
        assertTrue(result.facts().stream().anyMatch(f->f.key().equals("elf.needed") && f.value().equals("libsample.so")));
        assertTrue(result.endpoints().stream().anyMatch(e->e.value().equals("wss://example.test/play")));
        assertTrue(result.facts().stream().noneMatch(f->f.kind().equals("WARNING") && f.value().endsWith("_ERROR")));
        try(var entries=Files.list(home)) { assertEquals(List.of(file),entries.toList()); }
    }
}
