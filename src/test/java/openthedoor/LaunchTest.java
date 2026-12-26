package openthedoor;

import openthedoor.cli.Commands;
import openthedoor.config.PropertyFiles;
import openthedoor.config.ServerConfig;
import openthedoor.core.SampleArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class LaunchTest {
    @TempDir Path temp;

    @Test void defaultIsPrivateAndExplicitFilesAreRequired() {
        var file = temp.resolve("absent");
        var c = Commands.configuration(new String[]{"--cli"}, 1, file);
        assertEquals("127.0.0.1", c.getHost());
        assertFalse(c.isSavePackets());
        assertThrows(UncheckedIOException.class, () -> Main.launch(new String[]{"--cli", file.toString()}));
    }

    @Test void existingSettingsAndUnknownKeysSurviveOverrides() throws IOException {
        var path = temp.resolve("config.properties");
        var p = new Properties();
        p.setProperty("mode", "tcp-proxy");
        p.setProperty("savePackets", "true");
        p.setProperty("host", "0.0.0.0");
        p.setProperty("targetHost", "localhost");
        p.setProperty("owner.note", "éléphant");
        PropertyFiles.save(path,p);
        byte[] before = Files.readAllBytes(path);
        assertEquals("0.0.0.0", ServerConfig.load(path.toString()).getHost());
        var c = Commands.configuration(new String[]{"--cli", path.toString(),"127.0.0.1","1234"},1,path);
        assertEquals(1234, c.getPort());
        assertEquals("localhost", c.getTargetHost());
        assertTrue(c.isSavePackets());
        assertEquals("127.0.0.1", c.getHost());
        assertArrayEquals(before, Files.readAllBytes(path));
        assertEquals("éléphant", ServerConfig.read(path).getProperty("owner.note"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"port=0","port=65536","port=text","targetPort=-1","host= ",
            "maxPrintableBytes=-1","maxPrintableBytes=65537","defaultHttpStatus=100","defaultHttpStatus=700",
            "savePackets=yes","defaultHttpContentType=x\r\nheader","mockDir="})
    void invalidOptionsFailBeforeBinding(String option) {
        var p = new Properties();
        String[] parts = option.split("=", 2);
        p.setProperty(parts[0],parts[1]);
        assertThrows(IllegalArgumentException.class, () -> ServerConfig.from(p));
    }

    @Test void scanAliasAndLegacyPathInvocationPreserveInputs() throws Exception {
        Path input = temp.resolve("client spécial.apk"), output = temp.resolve("rapport.md");
        try (var zip = new ZipOutputStream(Files.newOutputStream(input))) {
            zip.putNextEntry(new ZipEntry("test.txt"));
            zip.write("wss://service.example.org/path?token=PRIVATE".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        byte[] before = Files.readAllBytes(input);
        Path path = temp.resolve("client.properties");
        var p = new Properties();
        p.setProperty("mode","apk");
        p.setProperty("apkPath",input.toString());
        p.setProperty("scanOutput",output.toString());
        PropertyFiles.save(path,p);
        Main.launch(new String[]{path.toString()});
        assertTrue(Files.readString(output).contains("service.example.org"));
        assertFalse(Files.readString(output).contains("PRIVATE"));
        for (var unsafe : new Path[]{input,path}) {
            p.setProperty("scanOutput",unsafe.toString());
            PropertyFiles.save(path,p);
            byte[] settings = Files.readAllBytes(path);
            assertThrows(IOException.class, () -> Main.launch(new String[]{"--cli", path.toString()}));
            assertArrayEquals(settings, Files.readAllBytes(path));
        }
        assertArrayEquals(before, Files.readAllBytes(input));
    }

    @Test void sampleUsesTheActualScannerAndCanExportAfterCleanup() throws Exception {
        var result = SampleArchive.analyze();
        assertTrue(result.urls().contains("wss://play.example.org/session"));
        assertTrue(result.domains().contains("backup.example.net"));
        var out = Files.createFile(temp.resolve("sample.md"));
        result.writeMarkdown(out.toString());
        assertTrue(Files.readString(out).contains(result.sha256()));
    }
}
