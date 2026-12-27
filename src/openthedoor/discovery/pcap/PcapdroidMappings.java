package openthedoor.discovery.pcap;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;
import openthedoor.android.AndroidDevices;
import openthedoor.discovery.ApplicationIdentity;
import openthedoor.discovery.Wire;

/** PCAPdroid PEN 62652, version 1. File claims are never live device evidence. */
final class PcapdroidMappings {
    private record App(String packageName, String label) {}
    private static final App CONFLICT = new App("", "");
    private static final Pattern UNSAFE = Pattern.compile("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]");
    private final Map<Integer, App> apps = new HashMap<>();

    void clear() { apps.clear(); }

    boolean accept(byte[] body) {
        var data = ByteBuffer.wrap(body);
        // A copied custom block can carry a payload in the original writer's byte order.
        if (data.getShort(0) == 0x0100) data.order(ByteOrder.LITTLE_ENDIAN);
        if (data.getShort(0) != 1 || data.get(2) != 1) return false;
        int uid = data.getInt(4);
        int pkg = data.get(8) & 255, label = data.get(9) & 255;
        int end = 10 + pkg + label;
        if (uid < 0 || pkg > 63 || label > 63 || body.length != ((end + 3) & ~3)) return false;
        for (int i = end; i < body.length; i++) if (body[i] != 0) return false;
        if (apps.size() >= 4096 && !apps.containsKey(uid)) return false;
        try {
            var decoder = StandardCharsets.UTF_8.newDecoder();
            String name = decoder.decode(ByteBuffer.wrap(body, 10, pkg)).toString();
            String text = decoder.decode(ByteBuffer.wrap(body, 10 + pkg, label)).toString();
            if (!AndroidDevices.validPackage(name) && !name.equals("android")) return false;
            if (UNSAFE.matcher(text).find()) return false;
            return apps.merge(uid, new App(name, text), (a, b) -> a.equals(b) ? a : CONFLICT) != CONFLICT;
        } catch (CharacterCodingException invalid) {
            return false;
        }
    }

    static int uid(byte[] comment) {
        if (comment[0] != 'u' || comment[1] != '-' || comment.length > 3 && comment[2] == '0') return -1;
        long result = 0;
        for (int i = 2; i < comment.length; i++) {
            if (comment[i] < '0' || comment[i] > '9') return -1;
            result = result * 10 + comment[i] - '0';
        }
        return result <= Integer.MAX_VALUE ? (int) result : -1;
    }

    Wire.Packet attach(Wire.Packet packet, int uid) {
        if (uid < 0 || packet.link().type() != 101) return packet;
        App app = apps.get(uid);
        if (app == null || app == CONFLICT) return packet;
        Long at = Wire.millis(packet.link(), packet.ticks());
        var identity = new ApplicationIdentity("", app.label, app.packageName, uid, "", -1, "",
                "PCAPNG", "MEDIUM", at == null ? -1 : at, "UNKNOWN", "UNKNOWN", "");
        return new Wire.Packet(packet.link(), packet.ticks(), packet.original(), packet.dataOffset(),
                packet.bytes(), identity);
    }
}
