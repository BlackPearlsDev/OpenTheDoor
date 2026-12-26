package openthedoor.scan;

/** Counts are shared by the root archive and all nested archives. */
public record ScanLimits(long maxEntryBytes, long maxTotalBytes, int maxEntries, int maxDepth, int maxFindings) {
    public static final ScanLimits DEFAULT = new ScanLimits(512L << 20, 1L << 30, 20_000, 2, 20_000);

    public ScanLimits {
        if (maxEntryBytes < 1 || maxTotalBytes < 1 || maxEntries < 1
                || maxDepth < 0 || maxDepth > 8 || maxFindings < 1) {
            throw new IllegalArgumentException("Invalid archive limits (nested depth must be 0 to 8)");
        }
    }
}
