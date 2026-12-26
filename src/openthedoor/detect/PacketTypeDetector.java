package openthedoor.detect;

/** Compatibility facade for the legacy logger and callers that only consume a format. */
public final class PacketTypeDetector {
    private PacketTypeDetector() {}

    public static ProtocolGuess detect(byte[] bytes) {
        return ProtocolGuess.valueOf(detectName(bytes));
    }

    public static String detectName(byte[] bytes) {
        return ProtocolDetector.detect(bytes).format();
    }
}
