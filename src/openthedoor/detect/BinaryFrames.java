package openthedoor.detect;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

import static openthedoor.detect.ProtocolDetector.*;
import static openthedoor.detect.ProtocolGuess.*;

/** Bounded probes only. Never allocate using a size from the payload. */
final class BinaryFrames {
    private static final int MAX_EXPANDED = 32 * 1024;

    private BinaryFrames() {}

    static Result detect(byte[] data) {
        int first = data[0] & 255;
        int prefix = (first << 8) | (data[1] & 255);
        if (prefix == 0x1f8b || (first == 0x78 && (prefix & 32) == 0 && prefix % 31 == 0)) {
            Result compressed = compressed(data, first == 0x1f);
            if (compressed != null) return compressed;
        }
        try {
            if (prefix == 0x1603) return hello(ByteBuffer.wrap(data));
            if (first == 0x10 && connect(ByteBuffer.wrap(data))) return result(MQTT, "MEDIUM", "ENVELOPE");
            if ((prefix == 0 || prefix == 3) && data.length >= 15 && amf(ByteBuffer.wrap(data))) {
                return result(AMF, "MEDIUM", "ENVELOPE");
            }
        } catch (BufferUnderflowException e) {
            return result(BINARY, "UNKNOWN", "INSUFFICIENT");
        }
        if ((data.length > 2 && prefix == data.length - 2)
                || (prefix == 0 && data.length > 4 && ByteBuffer.wrap(data).getInt() == data.length - 4)) {
            return result(LENGTH_PREFIXED, "LOW", "PREFIX", BINARY);
        }
        return null;
    }

    private static Result hello(ByteBuffer b) {
        if (b.remaining() < 5) return result(BINARY, "UNKNOWN", "INSUFFICIENT", TLS_HANDSHAKE);
        b.position(2);
        int version = u8(b);
        int size = u16(b);
        if (version > 3 || size < 42 || size > 16384) return null;
        if (size > b.remaining()) return result(BINARY, "UNKNOWN", "INSUFFICIENT", TLS_HANDSHAKE);
        b.limit(b.position() + size);
        int type = u8(b);
        if ((type != 1 && type != 2) || u8(b) != 0 || u16(b) != size - 4) return null;
        if (u8(b) != 3 || u8(b) > 3) return null;
        skip(b, 32);
        int session = u8(b);
        if (session > 32) return null;
        skip(b, session);
        if (type == 1) {
            int ciphers = u16(b);
            if (ciphers < 2 || (ciphers & 1) != 0) return null;
            skip(b, ciphers);
            int methods = u8(b);
            if (methods == 0) return null;
            skip(b, methods);
        } else {
            skip(b, 3);
        }
        if (b.hasRemaining() && u16(b) != b.remaining()) return null;
        while (b.hasRemaining()) {
            skip(b, 2);
            skip(b, u16(b));
        }
        return result(TLS_HANDSHAKE, "MEDIUM", "ENVELOPE");
    }

    private static boolean connect(ByteBuffer b) {
        b.get();
        if (variableInt(b) != b.remaining() || b.remaining() < 12) return false;
        int nameLength = u16(b);
        if (nameLength == 4) {
            if (b.getInt() != 0x4d515454) return false; // MQTT
        } else if (nameLength == 6) {
            if (b.getInt() != 0x4d514973 || u16(b) != 0x6470) return false; // MQIsdp
        } else return false;
        int level = u8(b);
        if (nameLength == 4 ? level != 4 && level != 5 : level != 3) return false;
        int flags = u8(b);
        boolean will = (flags & 4) != 0;
        if ((flags & 1) != 0 || (flags & 24) == 24 || (!will && (flags & 56) != 0)) return false;
        if (level < 5 && (flags & 192) == 64) return false;
        skip(b, 2);
        if (level == 5) skip(b, variableInt(b));
        int clientSize = u16(b);
        if (clientSize == 0 && ((flags & 2) == 0 || level == 3)) return false;
        skip(b, clientSize);
        if (will) {
            if (level == 5) skip(b, variableInt(b));
            skip(b, u16(b));
            skip(b, u16(b));
        }
        if ((flags & 128) != 0) skip(b, u16(b));
        if ((flags & 64) != 0) skip(b, u16(b));
        return !b.hasRemaining();
    }

    private static int variableInt(ByteBuffer b) {
        int value = 0;
        for (int shift = 0; shift < 28; shift += 7) {
            int octet = u8(b);
            value |= (octet & 127) << shift;
            if (octet < 128) return shift > 0 && octet == 0 ? -1 : value;
        }
        return -1;
    }

    // Narrow AMF envelope, no headers, exactly one sized message with a primitive value.
    private static boolean amf(ByteBuffer b) {
        b.position(2);
        if (u16(b) != 0 || u16(b) != 1) return false;
        skip(b, u16(b));
        skip(b, u16(b));
        if (b.getInt() != b.remaining()) return false;
        return switch (u8(b)) {
            case 0 -> b.remaining() == 8;
            case 1 -> b.remaining() == 1 && u8(b) <= 1;
            case 2 -> u16(b) == b.remaining();
            case 5, 6 -> !b.hasRemaining();
            case 17 -> b.remaining() == 1 && u8(b) <= 3;
            default -> false;
        };
    }

    private static int u8(ByteBuffer b) { return b.get() & 255; }
    private static int u16(ByteBuffer b) { return b.getShort() & 65535; }

    private static void skip(ByteBuffer b, int n) {
        if (n < 0 || n > b.remaining()) throw new BufferUnderflowException();
        b.position(b.position() + n);
    }

    /** A single member. Reject unconsumed input, dictionaries, and optional GZIP fields. */
    private static Result compressed(byte[] data, boolean gzip) {
        ProtocolGuess format = gzip ? GZIP : ZLIB;
        if (data.length < (gzip ? 20 : 8)) return result(BINARY, "UNKNOWN", "INSUFFICIENT", format);
        if (gzip && (data[2] != 8 || data[3] != 0)) return null;
        Inflater inflater = new Inflater(gzip);
        try {
            inflater.setInput(data, gzip ? 10 : 0, gzip ? data.length - 18 : data.length);
            CRC32 crc = new CRC32();
            byte[] chunk = new byte[2048];
            int total = 0;
            while (!inflater.finished()) {
                int count = inflater.inflate(chunk, 0, Math.min(chunk.length, MAX_EXPANDED + 1 - total));
                if (count == 0 && !inflater.finished()) return null;
                total += count;
                if (total > MAX_EXPANDED) return result(BINARY, "UNKNOWN", "LIMIT", format);
                if (gzip) crc.update(chunk, 0, count);
            }
            if (inflater.getRemaining() != 0) return null;
            if (gzip) {
                ByteBuffer trailer = ByteBuffer.wrap(data, data.length - 8, 8).order(ByteOrder.LITTLE_ENDIAN);
                if (trailer.getInt() != (int) crc.getValue() || trailer.getInt() != total) return null;
            }
            return result(format, "HIGH", "CHECKSUM");
        } catch (DataFormatException e) {
            return null;
        } finally {
            inflater.end();
        }
    }
}
