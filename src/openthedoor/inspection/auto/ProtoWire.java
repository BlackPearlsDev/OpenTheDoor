package openthedoor.inspection.auto;

import java.nio.*;
import java.util.concurrent.CancellationException;

import openthedoor.inspection.auto.AutoDecode.View;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Wire representation only. No schema, guessed names, signed conversion or nested-message inference. */
final class ProtoWire {
    private ProtoWire() {}

    static View read(byte[] bytes, boolean explicit, boolean sensitive) {
        if (bytes.length < 2 || bytes.length > 65536) return null;
        if (!explicit && bytes[0] != 8 && bytes[0] != 10) return null;
        var b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        var out = new StringBuilder();
        int count = 0, previous = 0;
        boolean number = false, text = false;
        try {
            while (b.hasRemaining()) {
                if (Thread.currentThread().isInterrupted()) throw new CancellationException();
                if (++count > 128 || out.length() > 16384) return null;
                long tag = var(b);
                if (tag < 8 || tag > 0xffff_ffffL) return null;
                int id = (int)(tag >>> 3);
                if (id >= 19000 && id <= 19999) return null;
                if (!explicit && (id <= previous || id > 127)) return null;
                previous = id;
                out.append('#').append(id).append(" · ");
                switch ((int)tag & 7) {
                    case 0 -> {
                        out.append("VARINT = ").append(Long.toUnsignedString(var(b)));
                        number = true;
                    }
                    case 1 -> out.append("I64 = ").append(Long.toUnsignedString(b.getLong()));
                    case 5 -> out.append("I32 = ").append(Integer.toUnsignedString(b.getInt()));
                    case 2 -> {
                        long length = var(b);
                        if (length < 0 || length > b.remaining()) return null;
                        int n = (int)length;
                        out.append("LEN [").append(n).append(']');
                        if (n > 0 && n <= 2048) {
                            try {
                                String s = UTF_8.newDecoder().decode(b.slice(b.position(),n)).toString();
                                if (s.codePoints().noneMatch(Character::isISOControl)) {
                                    if (s.length() >= 3 && s.codePoints().anyMatch(Character::isLetter)) text = true;
                                    // A schema-less length-delimited field could be a credential or byte array.
                                    if (sensitive) out.append(" · UTF-8 = ").append(AutoView.clean(s));
                                    else out.append(" · UTF-8 = •••");
                                }
                            } catch (java.nio.charset.CharacterCodingException ignored) {
                                // A LEN field need not contain text.
                            }
                        }
                        b.position(b.position()+n);
                    }
                    default -> { return null; }
                }
                out.append('\n');
            }
        } catch (BufferUnderflowException invalid) { return null; }
        if (!explicit && (count < 3 || !number || !text)) return null;
        return new View("PROTOBUF","READABLE","#… · " + count,out.toString(),"PROTO_WIRE");
    }

    private static long var(ByteBuffer input) {
        long value = 0;
        for (int i=0; i<10; i++) {
            int v = input.get() & 255;
            if (i == 9 && v > 1 || i > 0 && v == 0) throw new BufferUnderflowException();
            value |= (long)(v & 127) << (7*i);
            if (v < 128) return value;
        }
        throw new BufferUnderflowException();
    }
}
