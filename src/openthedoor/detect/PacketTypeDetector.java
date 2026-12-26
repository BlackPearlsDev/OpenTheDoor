package openthedoor.detect;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.regex.Pattern;

/** Hints about one read only. Reads may contain part of a frame or multiple frames. */
public final class PacketTypeDetector {
    private static final Pattern HTTP = Pattern.compile(
            "(?:(?:GET|POST|PUT|DELETE|PATCH|OPTIONS|HEAD|TRACE|CONNECT) \\S+ HTTP/1\\.[01]"
                    + "|HTTP/1\\.[01] [1-5]\\d\\d(?: .*)?)");

    private PacketTypeDetector() {}

    public static ProtocolGuess detect(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return ProtocolGuess.EMPTY;
        if (isTls(bytes)) return ProtocolGuess.TLS_HANDSHAKE;
        if (isGzip(bytes)) return ProtocolGuess.GZIP;
        if (isZlib(bytes)) return ProtocolGuess.ZLIB;
        if (isMqttConnect(bytes)) return ProtocolGuess.MQTT;
        if (looksLengthPrefixed(bytes)) return ProtocolGuess.LENGTH_PREFIXED;
        if (isAmfEnvelope(bytes)) return ProtocolGuess.AMF;

        String text = new String(bytes, 0, Math.min(bytes.length, 16384), StandardCharsets.UTF_8);
        int newline = text.indexOf('\n');
        if (newline >= 0 && HTTP.matcher(text.substring(0, newline).stripTrailing()).matches()) {
            return isWebSocket(text.substring(newline + 1)) ? ProtocolGuess.WEBSOCKET_HANDSHAKE : ProtocolGuess.HTTP;
        }
        boolean terminated = bytes[bytes.length - 1] == 0;
        if (bytes.length <= 16384) {
            String trimmed = (terminated ? text.substring(0, text.length() - 1) : text).strip();
            if ((trimmed.startsWith("{") && trimmed.endsWith("}")) ||
                    (trimmed.startsWith("[") && trimmed.endsWith("]"))) return ProtocolGuess.JSON;
            if (trimmed.startsWith("<") && trimmed.endsWith(">")) {
                return terminated ? ProtocolGuess.XMLSOCKET : ProtocolGuess.XML;
            }
        }
        if (isMostlyText(bytes, terminated ? bytes.length - 1 : bytes.length)) {
            return terminated ? ProtocolGuess.NULL_TERMINATED_TEXT : ProtocolGuess.TEXT;
        }
        return ProtocolGuess.BINARY;
    }

    public static String detectName(byte[] bytes) {
        return detect(bytes).name();
    }

    private static boolean isTls(byte[] b) {
        if (b.length < 9 || b[0] != 22 || b[1] != 3 || (b[2] & 255) > 3) return false;
        int length = u16(b, 3);
        int handshake = b[5] & 255;
        return length >= 4 && length <= 16384 && length + 5 <= b.length
                && handshake >= 1 && handshake <= 24;
    }

    private static boolean isWebSocket(String headers) {
        boolean upgrade = false, connection = false, key = false;
        for (String line : headers.split("\\r?\\n")) {
            if (line.isEmpty()) break;
            int colon = line.indexOf(':');
            if (colon < 1) continue;
            String name = line.substring(0, colon);
            String value = line.substring(colon + 1).trim();
            if ("Upgrade".equalsIgnoreCase(name) && "websocket".equalsIgnoreCase(value)) upgrade = true;
            if ("Connection".equalsIgnoreCase(name)) {
                connection |= Arrays.stream(value.split(",")).anyMatch(v -> "upgrade".equalsIgnoreCase(v.trim()));
            }
            if (("Sec-WebSocket-Key".equalsIgnoreCase(name) || "Sec-WebSocket-Accept".equalsIgnoreCase(name))
                    && !value.isEmpty()) key = true;
        }
        return upgrade && connection && key;
    }

    private static boolean isMqttConnect(byte[] b) {
        if (b.length < 14 || b[0] != 0x10) return false;
        int pos = 1, remaining = 0, octet;
        do {
            if (pos > 4) return false;
            octet = b[pos++] & 255;
            remaining |= (octet & 127) << (7 * (pos - 2));
        } while ((octet & 128) != 0);
        if (remaining != b.length - pos || remaining < 12) return false;
        int nameLen = u16(b, pos);
        pos += 2;
        if (nameLen != 4 && nameLen != 6) return false;
        String protocol = new String(b, pos, nameLen, StandardCharsets.US_ASCII);
        pos += nameLen;
        int version = b[pos++] & 255;
        if (!(("MQTT".equals(protocol) && (version == 4 || version == 5))
                || ("MQIsdp".equals(protocol) && version == 3))) return false;
        int flags = b[pos++] & 255;
        return (flags & 1) == 0 && pos + (version == 5 ? 5 : 4) <= b.length;
    }

    /** Conservative subset: envelope with no headers, one message and an explicit, matching body size. */
    private static boolean isAmfEnvelope(byte[] b) {
        if (b.length < 15 || (u16(b, 0) != 0 && u16(b, 0) != 3) || u16(b, 2) != 0 || u16(b, 4) != 1) return false;
        int pos = 6;
        for (int i = 0; i < 2; i++) {
            if (pos + 2 > b.length) return false;
            pos += 2 + u16(b, pos);
        }
        return pos + 4 < b.length && ByteBuffer.wrap(b).getInt(pos) == b.length - pos - 4
                && (b[pos + 4] & 255) <= 17;
    }

    private static boolean isGzip(byte[] b) {
        return b.length >= 18 && b[0] == 0x1F && (b[1] & 255) == 0x8B
                && b[2] == 8 && (b[3] & 0xE0) == 0;
    }

    private static boolean isZlib(byte[] b) {
        return b.length >= 8 && b[0] == 0x78 && u16(b, 0) % 31 == 0;
    }

    private static boolean looksLengthPrefixed(byte[] b) {
        return (b.length >= 5 && ByteBuffer.wrap(b).getInt() == b.length - 4)
                || (b.length >= 3 && u16(b, 0) == b.length - 2);
    }

    private static int u16(byte[] b, int offset) {
        return ((b[offset] & 255) << 8) | (b[offset + 1] & 255);
    }

    private static boolean isMostlyText(byte[] bytes, int length) {
        int printable = 0;
        for (int i = 0; i < length; i++) {
            int v = bytes[i] & 255;
            if (v == '\n' || v == '\r' || v == '\t' || (v >= 32 && v <= 126)) printable++;
        }
        return length > 0 && (double) printable / length >= 0.85;
    }
}
