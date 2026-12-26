package openthedoor.capture;

import java.nio.file.Path;
import java.util.Objects;

/** The workspace owns this database. A positive quota limits live SQLite pages in this project. */
public record CaptureTarget(Path database, String projectId, long quotaBytes) {
    public CaptureTarget {
        Objects.requireNonNull(database);
        if (!database.isAbsolute() || projectId == null || projectId.isBlank() || quotaBytes < 0) {
            throw new IllegalArgumentException("Invalid capture target");
        }
    }
}
