package openthedoor.android;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Optional;
import java.util.zip.CRC32;
import static java.nio.charset.StandardCharsets.UTF_8;

/** PCAPdroid 2.0.5 classic PCAP metadata. Never modifies the captured record. */
public final class Pcapdroid {
    private Pcapdroid() {}
    private static final int ETHERNET = 14, TRAILER = 32, MAGIC = 0x01072021;
    private static final byte[] VPN4 = {10, (byte)215, (byte)173, 1};
    private static final byte[] VPN6 = HexFormat.of().parseHex("fd000002fd000001fd000001fd000001");

    /** side is relative to the provider's virtual interface. Only use for a known VPN source. */
    public record Trailer(int uid, String label, int ipOffset, int ipLength, String side) {}

    /** Explain a failed parse without accepting an unverified marker or relaxing CRC verification. */
    public static String failure(int link,int original,byte[] bytes){
        if(link!=1 || bytes==null)return "MISSING";
        if(bytes.length<original)return "SHORT";
        if(bytes.length<34)return "MISSING";
        var data=ByteBuffer.wrap(bytes);
        if(data.getLong(0)!=0 || data.getInt(8)!=0)return "MISSING";
        int type=data.getShort(12)&65535;
        int ip=type==0x0800?data.getShort(16)&65535:type==0x86dd?40+(data.getShort(18)&65535):-1;
        if(ip<0)return "MISSING";
        int at=(ETHERNET+ip+3)&~3;
        if(at>=bytes.length)return "MISSING";
        if(bytes.length-at<TRAILER)return "SHORT";
        return data.getInt(at)==MAGIC || data.getInt(bytes.length-TRAILER)==MAGIC?"INVALID":"MISSING";
    }

    public static String labelState(byte[] bytes,Trailer t){
        if(t.label().isEmpty())return bytes[bytes.length-24]==0?"LABEL_EMPTY":"LABEL_INVALID";
        return bytes[bytes.length-6]!=0?"LABEL_LIMIT":"LABEL_OK";
    }

    public static Optional<Trailer> trailer(int link, int original, byte[] bytes) {
        if (link != 1 || bytes == null || original != bytes.length || original < ETHERNET + 20 + TRAILER
                || original > ETHERNET + 65535 + 40 + 3 + TRAILER || (original & 3) != 0)
            return Optional.empty();
        int at = original - TRAILER;
        var data = ByteBuffer.wrap(bytes);
        if (data.getInt(at) != MAGIC || data.getLong(0) != 0 || data.getInt(8) != 0)
            return Optional.empty();
        int protocol = data.getShort(12) & 0xffff;
        int version = (bytes[ETHERNET] & 255) >>> 4;
        int length, source;
        byte[] address;
        if (protocol == 0x0800 && version == 4) {
            int header = (bytes[ETHERNET] & 15) * 4;
            length = data.getShort(ETHERNET + 2) & 0xffff;
            if (header < 20 || length < header) return Optional.empty();
            source = ETHERNET + 12;
            address = VPN4;
        } else if (protocol == 0x86dd && version == 6) {
            length = 40 + (data.getShort(ETHERNET + 4) & 0xffff);
            source = ETHERNET + 8;
            address = VPN6;
        } else return Optional.empty();

        int end = ETHERNET + length;
        if (end > at || at - end > 3) return Optional.empty();
        for (int i = end; i < at; i++) if (bytes[i] != 0) return Optional.empty();
        int uid = data.getInt(at + 4);
        if (uid < -1) return Optional.empty();
        int from = at + 8, until = from;
        while (until < from + 20 && bytes[until] != 0) until++;
        if (until == from + 20) return Optional.empty();
        for (int i = until; i < from + 20; i++) if (bytes[i] != 0) return Optional.empty();
        var crc = new CRC32();
        crc.update(bytes, 0, original - 4);
        // uid and magic are in network order. The Android writer stores the FCS in host order.
        if (Integer.reverseBytes(data.getInt(original - 4)) != (int) crc.getValue()) return Optional.empty();

        boolean src = Arrays.equals(bytes, source, source + address.length, address, 0, address.length);
        boolean dst = Arrays.equals(bytes, source + address.length, source + 2 * address.length,
                address, 0, address.length);
        String side = src == dst ? "UNKNOWN" : src ? "SOURCE" : "DESTINATION";
        String label = "";
        try {
            label = UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes, from, until - from)).toString().strip();
            if (label.codePoints().anyMatch(Pcapdroid::unsafe)) label = "";
        } catch (CharacterCodingException truncated) {
            // A UTF-8 character may straddle the 19-byte limit. Keep the UID for package fallback.
        }
        return Optional.of(new Trailer(uid, label, ETHERNET, length, side));
    }

    static boolean unsafe(int c) {
        return switch (Character.getType(c)) {
            case Character.CONTROL, Character.FORMAT, Character.LINE_SEPARATOR,
                 Character.PARAGRAPH_SEPARATOR, Character.SURROGATE -> true;
            default -> false;
        };
    }
}
