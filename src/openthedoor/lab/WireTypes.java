package openthedoor.lab;

import static openthedoor.lab.Protocol.*;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Set;
import java.util.regex.Pattern;

/** Shared scalar checks. All lengths are in bytes, all numeric literals in decimal. */
final class WireTypes {
    static final int LIMIT = 1 << 20;
    static final int MAX_ELEMENTS = 4096;
    static final Set<String> VARIABLE = Set.of("BYTES", "RESERVED", "ASCII", "UTF8", "UTF16LE", "UTF16BE");
    private static final Pattern INTEGER = Pattern.compile("-?(?:0|[1-9][0-9]*)");
    private static final Pattern REAL = Pattern.compile("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?");

    private WireTypes() {}

    static void require(boolean valid, String code) {
        if (!valid) throw new IllegalArgumentException(code);
    }

    static int width(Field f) {
        return switch (f.type()) {
            case "INT8", "UINT8", "BOOLEAN" -> 1;
            case "INT16", "UINT16" -> 2;
            case "INT32", "UINT32", "FLOAT32" -> 4;
            case "INT64", "UINT64", "FLOAT64" -> 8;
            case "ENUM", "FLAGS" -> f.size() == -1 ? 1 : f.size();
            case "VARINT", "STRUCT" -> 0;
            default -> {
                require(VARIABLE.contains(f.type()), "TYPE");
                yield -1;
            }
        };
    }

    static boolean integer(Field f) {
        return f.type().startsWith("INT") || f.type().startsWith("UINT") || f.type().equals("VARINT");
    }

    static ByteOrder order(Field f) {
        return f.order().equals("LE") ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN;
    }

    static long number(Field f, String text) {
        require(text.length() <= 21 && INTEGER.matcher(text).matches(), "INTEGER");
        BigInteger n = new BigInteger(text);
        int bits = f.type().equals("VARINT") ? 64 : width(f) * 8;
        boolean signed = f.type().startsWith("INT");
        require((signed || n.signum() >= 0) && n.bitLength() <= bits - (signed ? 1 : 0), "INTEGER_RANGE");
        return n.longValue();
    }

    static String decimal(Field f, long raw) {
        if (!f.type().startsWith("INT")) return Long.toUnsignedString(raw);
        int shift = 64 - width(f) * 8;
        return Long.toString(raw << shift >> shift);
    }

    static String real(Field f, String text) {
        require(text.length() <= 64 && REAL.matcher(text).matches(), "FLOAT");
        if (f.type().equals("FLOAT32")) {
            float n = Float.parseFloat(text);
            require(Float.isFinite(n) && (n != 0 || exactZero(text)), "FLOAT_RANGE");
            return Float.toString(n);
        }
        double n = Double.parseDouble(text);
        require(Double.isFinite(n) && (n != 0 || exactZero(text)), "FLOAT_RANGE");
        return Double.toString(n);
    }

    private static boolean exactZero(String literal) {
        for (int i = 0; i < literal.length(); i++) {
            char c = literal.charAt(i);
            if (c == 'e' || c == 'E') break;
            if (c >= '1' && c <= '9') return false;
        }
        return true;
    }

    static String canonical(Field f, String raw) {
        if (VARIABLE.contains(f.type())) {
            if (isHex(f)) return HexFormat.of().formatHex(hex(raw));
            return raw;
        }
        if (f.type().equals("BOOLEAN")) {
            require(raw.equals("true") || raw.equals("false"), "BOOLEAN");
            return raw;
        }
        if (f.type().startsWith("FLOAT")) return real(f, raw);
        return decimal(f, number(f, raw));
    }

    static int compare(Field f, String a, String b) {
        if (f.type().startsWith("FLOAT"))
            return Double.compare(Double.parseDouble(real(f, a)), Double.parseDouble(real(f, b)));
        return new BigInteger(canonical(f, a)).compareTo(new BigInteger(canonical(f, b)));
    }

    static void constrain(Field f, String value) {
        if (!f.constant().isEmpty()) require(value.equals(canonical(f, f.constant())), "CONSTANT");
        if (!f.min().isEmpty()) require(compare(f, value, f.min()) >= 0, "MIN");
        if (!f.max().isEmpty()) require(compare(f, value, f.max()) <= 0, "MAX");
        if (f.type().equals("ENUM")) require(f.labels().containsKey(value), "ENUM");
        if (f.type().equals("FLAGS")) {
            long mask = 0;
            for (String key : f.labels().keySet()) mask |= Long.parseUnsignedLong(key);
            require((Long.parseUnsignedLong(value) & ~mask) == 0, "FLAGS");
        }
    }

    static byte[] hex(String s) {
        try {
            return HexFormat.of().parseHex(s);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("HEX");
        }
    }

    private static boolean isHex(Field f) {
        return f.type().equals("BYTES") || f.type().equals("RESERVED");
    }

    static int alignment(Field f) {
        return f.type().startsWith("UTF16") ? 2 : 1;
    }

    private static Charset charset(Field f) {
        return switch (f.type()) {
            case "ASCII" -> StandardCharsets.US_ASCII;
            case "UTF8" -> StandardCharsets.UTF_8;
            case "UTF16LE" -> StandardCharsets.UTF_16LE;
            case "UTF16BE" -> StandardCharsets.UTF_16BE;
            default -> throw new IllegalArgumentException("TYPE");
        };
    }

    static String content(Field f, byte[] bytes, int start, int end) {
        if (isHex(f)) return HexFormat.of().formatHex(bytes, start, end);
        try {
            return charset(f).newDecoder().decode(ByteBuffer.wrap(bytes, start, end - start)).toString();
        } catch (CharacterCodingException ex) {
            throw new IllegalArgumentException("TEXT");
        }
    }

    static byte[] content(Field f, String value) {
        require(value.length() <= (isHex(f) ? 2 * LIMIT : LIMIT), "SIZE");
        if (isHex(f)) return hex(value);
        try {
            ByteBuffer data = charset(f).newEncoder().encode(CharBuffer.wrap(value));
            require(data.remaining() <= LIMIT, "SIZE");
            byte[] bytes = new byte[data.remaining()];
            data.get(bytes);
            return bytes;
        } catch (CharacterCodingException ex) {
            throw new IllegalArgumentException("TEXT");
        }
    }

    static void put(ByteBuffer bytes, int width, long value) {
        switch (width) {
            case 1 -> bytes.put((byte) value);
            case 2 -> bytes.putShort((short) value);
            case 4 -> bytes.putInt((int) value);
            case 8 -> bytes.putLong(value);
            default -> throw new IllegalArgumentException("WIDTH");
        }
    }

    static long get(ByteBuffer bytes, int width) {
        return switch (width) {
            case 1 -> Byte.toUnsignedInt(bytes.get());
            case 2 -> Short.toUnsignedInt(bytes.getShort());
            case 4 -> Integer.toUnsignedLong(bytes.getInt());
            case 8 -> bytes.getLong();
            default -> throw new IllegalArgumentException("WIDTH");
        };
    }
}
