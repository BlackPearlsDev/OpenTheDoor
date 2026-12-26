package openthedoor.net.http;

import openthedoor.config.ServerConfig;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Locale;
import java.util.regex.Pattern;

/** Only regular files under a local, trusted directory dedicated to mock responses. */
public final class MockFiles {
    private static final int MAX_BYTES = 10 * 1024 * 1024;
    private static final Pattern WINDOWS_DEVICE = Pattern.compile(
            "(?i)(?:con|prn|aux|nul|conin\\$|conout\\$|clock\\$|com[0-9¹²³]|lpt[0-9¹²³]) *(?:\\..*)?");
    private static final Pattern UNSAFE_ENCODING = Pattern.compile("(?i)%(?:2f|5c|25)");
    private static final Pattern PRIVATE = Pattern.compile(
            "(?i).*\\.(?:p12|pfx|pem|jks|key|pkcs12|keystore|sqlite|sqlite3|db|env)(?:[-.].*)?");
    private final ServerConfig config;

    MockFiles(ServerConfig config) { this.config = config; }

    public record Reply(int status, String contentType, byte[] body) {
        public static Reply error(int status) {
            return new Reply(status, "application/json; charset=UTF-8",
                    ("{\"error\":" + status + "}").getBytes(StandardCharsets.UTF_8));
        }
    }

    /** Decode once and validate before any lookup, including in-memory routes. */
    public static String path(String target) {
        try {
            if (!target.startsWith("/") || target.startsWith("//")) return null;
            URI uri = new URI(target);
            String path = uri.getPath();
            if (uri.getRawFragment() != null || path == null || UNSAFE_ENCODING.matcher(uri.getRawPath()).find()
                    || path.contains("\uFFFD") || path.chars().anyMatch(c -> Character.isISOControl(c)
                    || "\\:<>\"|?*#".indexOf(c) >= 0)) return null;
            if (path.equals("/")) return path;
            String[] parts = path.substring(1).split("/", -1);
            if (parts.length > 64) return null;
            for (int i = 0; i < parts.length; i++) {
                String part = parts[i];
                if (i == parts.length - 1 && part.isEmpty()) continue;
                if (part.isBlank() || part.endsWith(".") || part.endsWith(" ") || part.length() > 255
                        || WINDOWS_DEVICE.matcher(part).matches()) return null;
            }
            return path;
        } catch (URISyntaxException e) {
            return null;
        }
    }

    Reply resolve(String target) {
        return resolve(config.getMockDir(), target, MAX_BYTES, config.getDefaultHttpStatus(),
                config.getDefaultHttpContentType());
    }

    public static Reply resolve(String directory, String target, int maxBytes) {
        return resolve(directory, target, Math.min(MAX_BYTES, maxBytes), 200, "application/octet-stream");
    }

    private static Reply resolve(String directory, String target, int maxBytes, int status, String fallbackType) {
        try {
            String path = path(target);
            if (path == null) return Reply.error(400);
            if (path.equals("/")) path = "/index.json";
            if (path.endsWith("/")) return Reply.error(404);
            if (PRIVATE.matcher(path).matches()) return Reply.error(403);
            if (directory == null || directory.isBlank()) return Reply.error(404);
            Path root = localDirectory(directory);
            Path file = root;
            for (String part : path.substring(1).split("/")) {
                file = file.resolve(part);
                if (link(file)) return Reply.error(403);
                file = file.toRealPath();
                if (!file.startsWith(root) || PRIVATE.matcher(file.getFileName().toString()).matches())
                    return Reply.error(403);
            }
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return Reply.error(404);
            if (Files.size(file) > maxBytes) return Reply.error(500);
            try (InputStream stream = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                byte[] body = stream.readNBytes(maxBytes + 1);
                if (body.length > maxBytes) return Reply.error(500);
                return new Reply(status, contentType(file.getFileName().toString(), fallbackType), body);
            }
        } catch (InvalidPathException e) {
            return Reply.error(400);
        } catch (AccessDeniedException e) {
            return Reply.error(403);
        } catch (NoSuchFileException e) {
            return Reply.error(404);
        } catch (IOException | SecurityException e) {
            return Reply.error(500);
        }
    }

    /** Refuse UNC and link traversal before looking up file contents. */
    public static Path localDirectory(String directory) throws IOException {
        if (directory == null || directory.isBlank() || directory.startsWith("\\\\") || directory.startsWith("//"))
            throw new AccessDeniedException("Local mock directory required");
        Path root = Path.of(directory).toAbsolutePath().normalize();
        if (root.getParent() == null || root.toString().startsWith("\\\\") || root.toString().startsWith("//"))
            throw new AccessDeniedException("Local mock directory required");
        Path cursor = root.getRoot();
        for (Path child : root) {
            cursor = cursor.resolve(child);
            if (link(cursor)) throw new AccessDeniedException("Mock directory links are disabled");
        }
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) throw new NoSuchFileException("Mock directory");
        return root.toRealPath();
    }

    private static boolean link(Path file) throws IOException {
        var attrs = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        return attrs.isOther() || attrs.isSymbolicLink();
    }

    private static String contentType(String name, String fallback) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".json")) return "application/json; charset=UTF-8";
        if (lower.endsWith(".xml")) return "application/xml; charset=UTF-8";
        if (lower.endsWith(".txt")) return "text/plain; charset=UTF-8";
        if (lower.endsWith(".html") || lower.endsWith(".htm")) return "text/html; charset=UTF-8";
        if (lower.endsWith(".bin")) return "application/octet-stream";
        return fallback;
    }
}
