package openthedoor.inspection.auto;

import java.nio.*;
import java.util.Arrays;
import java.util.concurrent.CancellationException;

import openthedoor.inspection.binary.BinaryTools;
import static java.nio.ByteOrder.LITTLE_ENDIAN;

/** Narrow frame readers. Only LZ4 frames without a dictionary or optional checksums are expanded. */
final class FrameCompression {
    record Result(String name, byte[] output) {}
    private FrameCompression() {}

    static Result inspect(byte[] data, int budget) {
        if (data.length < 8 || data[0] != 4 && data[0] != 40) return null;
        ByteBuffer b = ByteBuffer.wrap(data).order(LITTLE_ENDIAN);
        try {
            return switch (b.getInt()) {
                case 0x184d2204 -> lz4(b, Math.min(budget, Math.min(BinaryTools.MAX_BYTES, data.length * 128)));
                case 0xfd2fb528 -> zstd(b);
                default -> null;
            };
        } catch (BufferUnderflowException malformed) {
            return null;
        }
    }

    private static Result lz4(ByteBuffer in, int capacity) {
        int flags = in.get() & 255, descriptor = in.get() & 255;
        if ((flags & 0xc2) != 0x40 || (descriptor & 0x8f)!=0 || descriptor<64) return null;
        int maximum = 1 << (8 + 2*(descriptor >>> 4));
        long expected = -1;
        if ((flags & 8)!=0) {
            expected = in.getLong();
            if (expected < 0) return null;
        }
        if ((flags & 1)!=0) in.getInt();
        int checksum = descriptorChecksum(in);
        if ((in.get() & 255)!=checksum) return null;
        boolean supported = (flags & 0x35)==0x20 && capacity>0 && expected<=capacity;
        byte[] out = supported ? new byte[capacity] : null;
        int used = 0;
        for (int blocks=0; blocks<=256; blocks++) {
            check();
            int header = in.getInt();
            if (header==0) {
                if ((flags & 4)!=0) in.getInt();
                if (in.hasRemaining() || supported && expected>=0 && expected!=used) return null;
                return new Result("LZ4",supported ? Arrays.copyOf(out,used) : null);
            }
            int size = header & Integer.MAX_VALUE;
            if (size > maximum || size > in.remaining()) return null;
            if (supported) {
                if (header<0) {
                    if (size > capacity-used) return null;
                    in.get(out,used,size);
                    used += size;
                } else {
                    var block = in.slice(in.position(),size).order(LITTLE_ENDIAN);
                    used = block(block,out,used,Math.min(capacity,used+maximum));
                    if (used < 0) return null;
                }
            }
            if (!supported || header>=0) in.position(in.position()+size);
            if ((flags & 16)!=0) in.getInt();
        }
        return null;
    }

    private static int block(ByteBuffer input,byte[] out,int base,int limit) {
        int pos = base, lastMatch = -1;
        while (input.hasRemaining()) {
            check();
            int token = input.get() & 255;
            int n = length(input,token >>> 4);
            if (n > limit-pos || n > input.remaining()) return -1;
            input.get(out,pos,n);
            pos += n;
            if (!input.hasRemaining())
                return lastMatch>=0 && (n<5 || pos-lastMatch<12) ? -1 : pos;
            int offset = input.getShort() & 65535;
            if (offset==0 || offset>pos-base) return -1;
            n = length(input,token & 15)+4;
            if (n>limit-pos) return -1;
            lastMatch = pos;
            for (int i=0; i<n; i++,pos++) out[pos] = out[pos-offset];
        }
        return -1;
    }

    private static int length(ByteBuffer input,int n) {
        if (n<15) return n;
        int next;
        do {
            next = input.get() & 255;
            n += next;
        } while (next==255);
        return n;
    }

    // XXH32 seed 0, descriptor only (2 through 14 bytes), bits 8..15.
    private static int descriptorChecksum(ByteBuffer input) {
        ByteBuffer d = input.slice(4,input.position()-4).order(LITTLE_ENDIAN);
        int h = 0x165667b1+d.remaining();
        while (d.remaining()>=4) h = Integer.rotateLeft(h + d.getInt()*0xc2b2ae3d,17)*0x27d4eb2f;
        while (d.hasRemaining()) h = Integer.rotateLeft(h + (d.get()&255)*0x165667b1,11)*0x9e3779b1;
        h = (h ^ h>>>15)*0x85ebca77;
        h = (h ^ h>>>13)*0xc2b2ae3d;
        return ((h ^ h>>>16) >>> 8) & 255;
    }

    /** Validate Zstandard frame and block bounds only. No checksum, entropy or dictionary support. */
    private static Result zstd(ByteBuffer in) {
        int flags = in.get() & 255;
        if ((flags & 24)!=0) return null;
        boolean single = (flags & 32)!=0;
        long window = 0;
        if (!single) {
            int w = in.get() & 255;
            long base = 1L << (10 + (w>>>3));
            window = base + (base>>>3)*(w&7);
        }
        int dict = flags&3;
        for (int i=0; i<(dict==3?4:dict); i++) in.get();
        long expected = switch (flags>>>6) {
            case 0 -> single ? in.get()&255 : -1;
            case 1 -> (in.getShort()&65535)+256L;
            case 2 -> Integer.toUnsignedLong(in.getInt());
            default -> in.getLong();
        };
        if (single) window = expected;
        if (window<0) return null;
        boolean last = false, compressed = false;
        int bytes = 0;
        for (int blocks=0; !last && blocks<256; blocks++) {
            int header = (in.getShort()&65535) | (in.get()&255)<<16;
            last = (header & 1)!=0;
            int kind = header>>>1 & 3, n = header>>>3;
            if (kind==3 || n>Math.min(window,131072) || kind==2 && n<2) return null;
            compressed |= kind==2;
            if (kind!=2) bytes+=n;
            int consumed = kind==1 ? 1 : n;
            if (consumed>in.remaining()) return null;
            in.position(in.position()+consumed);
        }
        if ((flags&4)!=0) in.getInt();
        if (!last || in.hasRemaining() || expected>=0 && (bytes>expected || !compressed && bytes!=expected))
            return null;
        return new Result("ZSTD",null);
    }

    private static void check() {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
    }
}
