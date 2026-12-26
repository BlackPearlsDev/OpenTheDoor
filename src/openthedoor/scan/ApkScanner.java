package openthedoor.scan;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Shared, JavaFX-independent ZIP-family scanner used by the desktop and CLI. */
public class ApkScanner {
    private static final Pattern HINT = Pattern.compile("(?i)\\b(socket|xmlsocket|connect|server|gateway|api|cdn|mqtt"
            + "|websocket|amf[03]?|remoting|login|auth|endpoint|host|port)\\b");
    private static final Pattern INTERESTING = Pattern.compile(
            "(?i).*\\.(?:xml|json|txt|properties|dat|swf|air|ini|cfg)$");
    private final Path input;
    private final ScanLimits limits;

    public ApkScanner(String apkPath) {
        this(apkPath, ScanLimits.DEFAULT);
    }

    public ApkScanner(String apkPath, ScanLimits limits) {
        this.input = Path.of(apkPath).toAbsolutePath();
        this.limits = Objects.requireNonNull(limits);
    }

    public ScanResult scan() throws IOException {
        if (!Files.isRegularFile(input)) throw new IOException("Archive not found: " + input);
        if (Files.size(input) > limits.maxTotalBytes()) throw new IOException("Input file size limit exceeded");

        ScanResult result = new ScanResult(input, limits.maxFindings());
        ArchiveReader reader = new ArchiveReader(limits, (name, data) -> scanEntry(name, data, result));
        MessageDigest sha256 = sha256();
        try (InputStream source = new BufferedInputStream(new DigestInputStream(Files.newInputStream(input), sha256), 65536)) {
            reader.read(source);
        }
        result.complete(HexFormat.of().formatHex(sha256.digest()), reader.entries(), reader.expandedBytes());
        return result;
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static void scanEntry(String name, InputStream data, ScanResult result) throws IOException {
        if (INTERESTING.matcher(name).matches()) result.addInterestingFile(name);
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".swf")) result.addHint("swf/flash");
        if (lower.endsWith("application.xml") || lower.endsWith(".air")) result.addHint("adobe-air");
        addHints(name, result);

        // Recognize ASCII-compatible strings in UTF-8 and in either UTF-16 byte order.
        // Keep partial runs across read boundaries, including unaligned binary strings.
        TextRuns ascii = new TextRuns(name, result);
        TextRuns wide = new TextRuns(name, result);
        boolean zero = false;
        byte[] buffer = new byte[32768];
        int n;
        while (!result.limited() && (n = data.read(buffer)) != -1) {
            for (int i = 0; i < n; i++) {
                int b = buffer[i] & 255;
                if (b >= 33 && b <= 126 && b != '"' && b != '\'' && b != '<' && b != '>') {
                    ascii.append((char) b);
                    if (!zero) wide.boundary();
                    wide.append((char) b);
                } else {
                    ascii.boundary();
                    if (b != 0 || zero) wide.boundary();
                }
                zero = (b == 0);
            }
        }
        ascii.finish();
        wide.finish();
    }

    private static void addHints(String text, ScanResult result) {
        Matcher matcher = HINT.matcher(text);
        while (matcher.find()) result.addHint(matcher.group().toLowerCase(Locale.ROOT));
    }

    private static final class TextRuns {
        private static final int MAX_RUN = 4096;
        private final String source;
        private final ScanResult result;
        private final StringBuilder batch = new StringBuilder();
        private int runLength;
        private boolean longRun;

        TextRuns(String source, ScanResult result) {
            this.source = source;
            this.result = result;
        }

        void append(char c) {
            if (runLength == MAX_RUN) {
                // A URL may follow megabytes of printable padding in a binary entry.
                // Keep enough overlap for the longest supported URL.
                batch.delete(batch.length() - MAX_RUN, batch.length() - MAX_RUN / 2);
                runLength = MAX_RUN / 2;
                longRun = true;
            }
            batch.append(c);
            runLength++;
        }

        void boundary() {
            if (runLength == 0) return;
            int start = batch.length() - runLength;
            if (runLength < 3 || (longRun && batch.indexOf("://", start) < 0)) {
                batch.setLength(start);
            } else {
                batch.append(' ');
            }
            runLength = 0;
            longRun = false;
            if (batch.length() >= 16384) flush();
        }

        void finish() {
            boundary();
            if (!batch.isEmpty()) flush();
        }

        private void flush() {
            String text = batch.toString().replace("\\/", "/").replace('\\', ' ');
            batch.setLength(0);
            if (text.contains("://")) {
                var urls = UrlExtractor.urls(text);
                result.addUrls(urls, source);
                for (String url : urls) addHints(url, result);
                text = UrlExtractor.withoutUrls(text);
            }
            addHints(text, result);
            if (text.indexOf('.') >= 0) {
                result.addDomains(UrlExtractor.bareDomains(text), source);
                if (text.indexOf('/') >= 0) result.addPaths(UrlExtractor.barePaths(text));
            }
        }
    }
}
