package openthedoor.util;

import java.util.HexFormat;
import java.util.Locale;

public final class HexDump {
    private static final HexFormat HEX = HexFormat.of().withUpperCase();

    private HexDump() {}

    public static String pretty(byte[] bytes, int maxBytes) {
        int len = Math.min(bytes.length, maxBytes);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < len; i += 16) {
            out.append(i <= 0xffff ? HEX.toHexDigits(i, 4) : Integer.toHexString(i).toUpperCase(Locale.ROOT))
                    .append("  ");
            for (int j = 0; j < 16; j++) {
                if (i + j < len) {
                    HEX.toHexDigits(out, bytes[i + j]);
                    out.append(' ');
                } else {
                    out.append("   ");
                }
            }
            out.append(" | ");
            for (int j = 0; j < 16; j++) {
                int v = i + j < len ? bytes[i + j] & 0xff : ' ';
                out.append(v >= 32 && v <= 126 ? (char) v : '.');
            }
            out.append('\n');
        }
        if (bytes.length > maxBytes) out.append("... truncated ").append(bytes.length - maxBytes).append(" bytes\n");
        return out.toString();
    }
}
