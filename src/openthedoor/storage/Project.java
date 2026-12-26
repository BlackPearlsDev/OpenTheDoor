package openthedoor.storage;

import java.nio.file.Path;

/** An immutable snapshot. The database, not the snapshot, is authoritative on each write. */
public record Project(String id, String name, String description, long created, long modified,
                      boolean archived, String notes, String hypotheses, String mode, int port,
                      String mockDir, long quotaBytes, Path database) {
    public static final long DEFAULT_QUOTA = 4L << 30;

    static String title(String value) {
        String name = checked(value, 120).strip();
        if (name.isBlank() || name.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid name");
        }
        return name;
    }

    static String checked(String value, int limit) {
        if (value == null || value.length() > limit || value.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Invalid value");
        }
        return value;
    }

    static void validateSettings(String mode, int port, long quota) {
        if (!("tcp-listen".equals(mode) || "http-listen".equals(mode)) || port < 1 || port > 65535
                || (quota != 0 && (quota < (16L << 20) || quota > (1L << 40)))) {
            throw new IllegalArgumentException("Invalid listener settings or quota");
        }
    }

    @Override public String toString() { return name; }
}
