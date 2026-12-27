package openthedoor.inspection.auto;

import java.nio.ByteBuffer;
import java.nio.BufferUnderflowException;
import java.util.Arrays;

/** RFC 9000 and RFC 9369 public header fields only. No protected bits are interpreted. */
final class Quic {
    private Quic() {}

    static byte[] header(byte[] data) {
        if (data == null || data.length < 28 || data.length > 65535 || (data[0] & 0xc0) != 0xc0) return null;
        var b = ByteBuffer.wrap(data);
        byte[] destination = null, source = null;
        try {
            for (int count = 0; count < 8; count++) {
                int first = b.get() & 255;
                if ((first & 0xc0) != 0xc0) return null;
                int version = b.getInt();
                if (version != 1 && version != 0x6b3343cf) return null;
                int type = ((first >>> 4) - (version == 1 ? 0 : 1)) & 3;
                if (type == 3) return null; // Retry has no packet length, insufficient evidence here.
                int dn = b.get() & 255;
                if (dn > 20) return null;
                byte[] dst = new byte[dn];
                b.get(dst);
                int sn = b.get() & 255;
                if (sn > 20 || sn + dn < 4) return null;
                byte[] src = new byte[sn];
                b.get(src);
                if (source == null) {
                    source = src;
                    destination = dst;
                } else if (!Arrays.equals(destination,dst) || !Arrays.equals(source,src)) return null;
                if (type == 0) {
                    long token = number(b);
                    if (token > b.remaining()) return null;
                    b.position(b.position() + (int)token);
                }
                long length = number(b);
                // At least four bytes at the packet number position followed by a 16-byte sample.
                if (length < 20 || length > b.remaining()) return null;
                b.position(b.position() + (int)length);
                if (!b.hasRemaining()) return source;
                if ((data[b.position()] & 0x80) == 0)
                    return AutoDecode.quicDestination(Arrays.copyOfRange(data,b.position(),data.length),destination)
                            ? source : null;
            }
        } catch (BufferUnderflowException malformed) {
            return null;
        }
        return null;
    }

    private static long number(ByteBuffer b) {
        int first = b.get() & 255;
        long n = first & 63;
        for (int i = 1; i < (1 << (first >>> 6)); i++) n = n * 256 + (b.get() & 255);
        return n;
    }
}
