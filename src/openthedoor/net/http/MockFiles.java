package openthedoor.net.http;

import openthedoor.config.ServerConfig;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Pattern;

/** Only regular files under the configured, trusted mock directory may be served. */
final class MockFiles {
    private static final int MAX_BYTES = 10 * 1024 * 1024;
    private static final Pattern WINDOWS_DEVICE = Pattern.compile(
            "(?i)(?:con|prn|aux|nul|com[0-9¹²³]|lpt[0-9¹²³])(?:\\..*)?");
    private final ServerConfig config;

    MockFiles(ServerConfig config) {
        this.config = config;
    }

    record Reply(int status, String contentType, byte[] body) {
        static Reply error(int status) {
            return new Reply(status, "application/json; charset=UTF-8",
                    ("{\"error\":" + status + "}").getBytes(StandardCharsets.UTF_8));
        }
    }

    Reply resolve(String target) {
        try {
            URI uri = new URI(target);
            String path = uri.getPath();
            if (!target.startsWith("/") || target.startsWith("//") || uri.getRawFragment() != null
                    || path == null || path.contains("\\") || path.contains(":") || path.contains("\uFFFD")
                    || path.chars().anyMatch(Character::isISOControl)) return Reply.error(400);
            if (path.equals("/")) path = "/index.json";
            String[] parts = path.substring(1).split("/", -1);
            for (String part : parts) {
                if (part.isBlank() || part.endsWith(".") || part.endsWith(" ") || WINDOWS_DEVICE.matcher(part).matches()) {
                    return Reply.error(400);
                }
            }

            Path root = Path.of(config.getMockDir()).toRealPath();
            Path file = root;
            for (String part : parts) {
                file = file.resolve(part);
                if (Files.isSymbolicLink(file)) return Reply.error(403);
                file = file.toRealPath();
                if (!file.startsWith(root)) return Reply.error(403);
            }
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return Reply.error(404);
            if (Files.size(file) > MAX_BYTES) return Reply.error(500);
            try (InputStream stream = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                byte[] body = stream.readNBytes(MAX_BYTES + 1);
                if (body.length > MAX_BYTES) return Reply.error(500);
                return new Reply(config.getDefaultHttpStatus(), contentType(file.getFileName().toString()), body);
            }
        } catch (URISyntaxException | InvalidPathException e) {
            return Reply.error(400);
        } catch (NoSuchFileException e) {
            return Reply.error(404);
        } catch (IOException e) {
            System.err.println("[HTTP] Cannot read mock: " + e.getClass().getSimpleName());
            return Reply.error(500);
        }
    }

    private String contentType(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".json")) return "application/json; charset=UTF-8";
        if (lower.endsWith(".xml")) return "application/xml; charset=UTF-8";
        if (lower.endsWith(".txt")) return "text/plain; charset=UTF-8";
        if (lower.endsWith(".html") || lower.endsWith(".htm")) return "text/html; charset=UTF-8";
        if (lower.endsWith(".bin")) return "application/octet-stream";
        return config.getDefaultHttpContentType();
    }
}
