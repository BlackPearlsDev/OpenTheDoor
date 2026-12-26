package openthedoor.config;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

public final class PropertyFiles {
    private PropertyFiles() {}

    public static void save(Path path, Properties properties) throws IOException {
        Path target = path.toAbsolutePath();
        if (Files.isSymbolicLink(target)) throw new IOException("Choose a regular file.");
        Path dir = Files.createDirectories(target.getParent());
        Path temp = Files.createTempFile(dir, ".openthedoor-", ".tmp");
        try {
            try (var stream = Files.newOutputStream(temp)) {
                properties.store(stream, "OpenTheDoor");
            }
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
