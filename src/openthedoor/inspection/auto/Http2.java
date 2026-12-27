package openthedoor.inspection.auto;

import java.nio.ByteBuffer;
import java.util.Arrays;
import static java.nio.charset.StandardCharsets.US_ASCII;

/** HTTP/2 plaintext frame headers after preface and SETTINGS, not HPACK or stream content. */
final class Http2 {
    private static final byte[] PREFACE = "PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n".getBytes(US_ASCII);
    private static final String[] TYPES = {"DATA","HEADERS","PRIORITY","RST_STREAM","SETTINGS",
            "PUSH_PROMISE","PING","GOAWAY","WINDOW_UPDATE","CONTINUATION"};
    private Http2() {}

    static boolean preface(byte[] b, boolean server) {
        int base = server ? 0 : PREFACE.length;
        if (b == null || b.length < base+9 || !server && !Arrays.equals(PREFACE,0,base,b,0,base)) return false;
        int n = size(b,base);
        return b[base+3] == 4 && b[base+4] == 0 && n <= 16384 && n <= b.length-base-9
                && valid(b,base,n);
    }

    private static int size(byte[] bytes,int index) {
        return ByteBuffer.wrap(bytes,index,4).getInt() >>> 8;
    }

    private static boolean valid(byte[] b,int at,int n) {
        var in = ByteBuffer.wrap(b);
        int type = b[at+3] & 255, flags = b[at+4] & 255;
        int stream = in.getInt(at+5) & Integer.MAX_VALUE;
        int body = at+9;
        if (type == 4) {
            if (stream != 0 || n%6 != 0 || (flags & 1)!=0 && n!=0) return false;
            for (int i=body; i<body+n; i+=6) {
                int name = in.getShort(i) & 65535;
                long v = Integer.toUnsignedLong(in.getInt(i+2));
                if (name==2 && v>1 || name==4 && v>Integer.MAX_VALUE || name==5 && (v<16384 || v>16777215))
                    return false;
            }
            return true;
        }
        return switch (type) {
            case 0,1,5 -> {
                int padding = 0;
                if ((flags & 8)!=0) {
                    if (n == 0) yield false;
                    padding = (b[body]&255) + 1;
                }
                int needed = type == 5 ? 4 : type == 1 && (flags & 32)!=0 ? 5 : 0;
                yield stream != 0 && n >= padding + needed;
            }
            case 2 -> stream != 0 && n == 5;
            case 3 -> stream != 0 && n == 4;
            case 6 -> stream == 0 && n == 8;
            case 7 -> stream == 0 && n >= 8;
            case 8 -> n == 4 && (in.getInt(body) & Integer.MAX_VALUE)!=0;
            case 9 -> stream != 0;
            default -> true;
        };
    }

    static AutoDecode.View inspect(byte[] data,boolean server) {
        if (!preface(data,server)) return null;
        int cursor = server ? 0 : PREFACE.length;
        var text = new StringBuilder("HTTP/2\n");
        int count = 0;
        while (cursor+9<=data.length && count<128) {
            int n = size(data,cursor);
            if (n>data.length-cursor-9 || !valid(data,cursor,n)) break;
            int type = data[cursor+3]&255;
            int stream = ByteBuffer.wrap(data,cursor+5,4).getInt() & Integer.MAX_VALUE;
            text.append(type<TYPES.length?TYPES[type]:"#"+type).append(" · #").append(stream)
                    .append(" · ").append(n).append(" B\n");
            cursor += 9+n;
            count++;
        }
        return new AutoDecode.View("HTTP/2","READABLE","SETTINGS · …",text.toString(),
                cursor==data.length ? "DECODED" : "TRUNCATED");
    }
}
