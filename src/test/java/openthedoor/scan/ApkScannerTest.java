package openthedoor.scan;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class ApkScannerTest {
    @TempDir Path temp;

    private static byte[] archive(Map<String, byte[]> entries) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (var entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
            zip.setComment("fixture");
        }
        return bytes.toByteArray();
    }

    private Path file(byte[] bytes) throws IOException {
        return Files.write(temp.resolve("client.xapk"), bytes);
    }

    private ApkScanner scanner(byte[] bytes) throws IOException {
        return new ApkScanner(file(bytes).toString());
    }

    private static byte[] zipText(String text) throws IOException {
        return archive(Map.of("assets/config.json", text.getBytes(StandardCharsets.UTF_8)));
    }

    @Test void scansNestedByMagicAndKeepsEvidenceAndDigest() throws Exception {
        byte[] nested = zipText("wss://Login.Example.org:9443/connect?token=hidden Alpha.Test");
        byte[] input = archive(Map.of("base.apk", nested, "extra.bin", zipText("ws://other.test/")));
        ScanResult result = scanner(input).scan();
        assertEquals(4, result.entryCount());
        assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input)), result.sha256());
        assertEquals(Set.of("wss://login.example.org:9443/connect", "ws://other.test/"), result.urls());
        assertEquals(Set.of("alpha.test", "login.example.org", "other.test"), result.domains());
        assertTrue(result.findings().contains(new ScanResult.Finding("alpha.test", "base.apk!/assets/config.json", "DOMAIN")));
        assertTrue(result.protocolHints().containsAll(Set.of("ws", "wss")));
        assertTrue(result.toMarkdown().contains("extra.bin!/assets/config.json"));
        assertFalse(result.toMarkdown().contains("hidden"));
        assertFalse(result.toMarkdown().contains("mode="));
    }

    @Test void readsPastEightMiBAndAcrossBuffers() throws Exception {
        byte[] url = "https://api.example.test/v1/login".getBytes(StandardCharsets.UTF_8);
        int start = (8 << 20) + 32768 - 4;
        byte[] large = new byte[start + url.length];
        System.arraycopy(url, 0, large, start, url.length);
        ScanResult result = scanner(archive(Map.of("classes.dex", large))).scan();
        assertEquals(large.length, result.expandedBytes());
        assertEquals(Set.of("https://api.example.test/v1/login"), result.urls());
    }

    @Test void handlesAsciiInUtf16InEitherByteOrder() throws Exception {
        ScanResult result = scanner(archive(Map.of(
                "left", "wss://wide.example/ws".getBytes(StandardCharsets.UTF_16LE),
                "right", "host=another.test".getBytes(StandardCharsets.UTF_16BE)))).scan();
        assertTrue(result.urls().contains("wss://wide.example/ws"));
        assertTrue(result.domains().contains("another.test"));
    }

    @Test void escapedSlashesAndLongPrintablePaddingDoNotHideUrls() throws Exception {
        var result = scanner(zipText("z".repeat(20000) + "https://after.test/config.json "
                + "{\"url\":\"wss:\\/\\/chat.example.org\\/room\"}")).scan();
        assertEquals(Set.of("https://after.test/config.json", "wss://chat.example.org/room"), result.urls());
    }

    @Test void checksDigestAndEndRecordAfterManyBufferWraps() throws Exception {
        byte[] noisy = new byte[200000];
        new java.util.Random(42).nextBytes(noisy);
        byte[] input = archive(Map.of("random.bin", noisy));
        ScanResult result = scanner(input).scan();
        assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input)), result.sha256());
        assertEquals(noisy.length, result.expandedBytes());
        input[1024] ^= 0x20;
        assertThrows(IOException.class, () -> scanner(input).scan());
    }

    @Test void rejectsInvalidTruncatedAndMissingArchives() throws Exception {
        byte[] valid = zipText("api.test");
        assertThrows(IOException.class, () -> scanner("invalid".getBytes()).scan());
        assertThrows(IOException.class, () -> scanner(Arrays.copyOf(valid, valid.length - 1)).scan());
        assertThrows(IOException.class, () -> scanner(archive(Map.of("inner.apk",
                Arrays.copyOf(valid, valid.length - 5)))).scan());
        assertThrows(IOException.class, () -> new ApkScanner(temp.resolve("missing").toString()).scan());
        assertEquals(0, scanner(archive(Map.of())).scan().entryCount());
    }

    @ParameterizedTest
    @ValueSource(strings = {"../out", "a\\..\\out", "/root", "C:\\out", "\\\\share\\file", "a/./b", "bad\nname", "a!/b"})
    void rejectsUnsafeNames(String name) throws Exception {
        ApkScanner scanner = scanner(archive(Map.of(name, new byte[0])));
        assertThrows(IOException.class, scanner::scan);
    }

    @Test void enforcesEntryCountDepthAndExpandedLimits() throws Exception {
        byte[] bomb = archive(Map.of("a", new byte[8192], "b", new byte[8192]));
        String input = file(bomb).toString();
        ScanLimits entry = new ScanLimits(4096, 65536, 10, 1, 100);
        ScanLimits total = new ScanLimits(32768, 12000, 10, 1, 100);
        ScanLimits count = new ScanLimits(32768, 65536, 1, 1, 100);
        for (var limit : new ScanLimits[]{entry, total, count}) {
            assertThrows(IOException.class, () -> new ApkScanner(input, limit).scan());
        }
        byte[] nested = archive(Map.of("base.apk", zipText("inner.test")));
        String deep = file(archive(Map.of("bundle.zip", nested))).toString();
        assertThrows(IOException.class, () -> new ApkScanner(deep, entry).scan());
        assertTrue(new ApkScanner(deep).scan().domains().contains("inner.test"));
        assertThrows(IllegalArgumentException.class, () -> new ScanLimits(1, 1, 1, 1000, 1));
    }

    @Test void cancellationDoesNotReturnAnEmptySuccess() throws Exception {
        ApkScanner scanner = scanner(zipText("alpha.test"));
        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedIOException.class, scanner::scan);
        } finally {
            Thread.interrupted();
        }
    }

    @Test void findingLimitIsVisible() throws Exception {
        Path input = file(zipText("alpha.test beta.test gamma.test"));
        var result = new ApkScanner(input.toString(), new ScanLimits(1024, 4096, 4, 1, 2)).scan();
        assertEquals(2, result.findings().size());
        assertTrue(result.limited());
        assertTrue(result.toMarkdown().contains("Partial results"));
    }

    @Test void protectsOriginalArchiveAndWritesUtf8Report() throws Exception {
        byte[] bytes = archive(Map.of("assets/été.json", "api.test".getBytes()));
        Path input = file(bytes);
        ScanResult result = new ApkScanner(input.toString()).scan();
        assertThrows(IOException.class, () -> result.writeMarkdown(input.toString()));
        Path alias = Files.createLink(temp.resolve("alias.md"), input);
        assertThrows(IOException.class, () -> result.writeMarkdown(alias.toString()));
        assertArrayEquals(bytes, Files.readAllBytes(input));
        Path output = temp.resolve("reports/scan.md");
        result.writeMarkdown(output.toString());
        result.writeMarkdown(output.toString());
        assertEquals(result.toConsoleString(), Files.readString(output));
        assertTrue(Files.readString(output).contains("assets/été.json"));
        assertThrows(IOException.class, () -> result.writeMarkdown(temp.resolve("unsafe.bat").toString()));
        Files.delete(input);
        result.writeMarkdown(output.toString()); // The synthetic desktop sample removes its temporary input.
        assertEquals(result.toMarkdown(), Files.readString(output));
    }

    @Test void refusesUnprovenListenersAndOmitsCredentialsAndQueries() throws Exception {
        ScanResult result = scanner(zipText("https://alice:p@api.example.org:443/login?key=private.test#token "
                + "api.example.org http://api.example.org/config.json http://api.example.org:443/")).scan();
        String markdown = result.toMarkdown();
        assertTrue(markdown.contains("https://api.example.org:443/login"));
        assertFalse(markdown.contains("alice"));
        assertFalse(markdown.contains("private.test"));
        assertFalse(markdown.contains("token"));
        assertFalse(markdown.contains("mode="));
        assertFalse(scanner(zipText("plain.domain.net")).scan().toMarkdown().contains("mode="));
        String local = scanner(zipText("http://api.example.org:8080/login")).scan().toMarkdown();
        assertTrue(local.contains("mode=http-listen\nhost=127.0.0.1\nport=8080"));
        assertTrue(local.contains("savePackets=false"));
        var credentials = scanner(zipText("https://api.example.org/token/hidden "
                + "https://api.example.org/v1;jsessionid=hidden")).scan();
        assertFalse(credentials.toMarkdown().contains("hidden"));
    }

    @Test void rejectsMalformedUrlsAndCodeSymbols() {
        assertTrue(UrlExtractor.urls("ws://invalid http://api.test: https://api.test:65536 ws://api.test:0").isEmpty());
        assertEquals(Set.of("example.org"), UrlExtractor.domains("java.util.Map android.os.Build data.json EXAMPLE.ORG"));
        assertTrue(UrlExtractor.domains("a.".repeat(10000) + "com").isEmpty());
    }
}
