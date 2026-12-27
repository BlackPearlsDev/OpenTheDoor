package openthedoor.android;

import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.zip.CRC32;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import openthedoor.android.AndroidDevices.*;
import openthedoor.discovery.AndroidPcap;
import openthedoor.discovery.ApplicationIdentity;
import openthedoor.discovery.Wire;
import openthedoor.discovery.pcap.PcapReader;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class PcapdroidTest {
    private static final String PKG = "org.example.game";
    private static final int UID = 10123;
    private static final byte[] IP = HexFormat.of().parseHex("4500001400000000401100000ad7ad01c0000201");

    private static void fcs(byte[] bytes) {
        var crc = new CRC32();
        crc.update(bytes, 0, bytes.length - 4);
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(bytes.length - 4, (int) crc.getValue());
    }

    private static byte[] frame(boolean v6, int extra) {
        int length = (v6 ? 40 : 20) + extra;
        int trailer = (14 + length + 3) & ~3;
        var b = ByteBuffer.allocate(trailer + 32).position(12);
        if (v6) {
            b.putShort((short) 0x86dd).putInt(0x60000000).putShort((short) extra);
            b.position(38).put(HexFormat.of().parseHex("fd000002fd000001fd000001fd000001"));
        } else b.putShort((short) 0x0800).put(IP).putShort(16, (short) length);
        b.position(trailer).putInt(0x01072021).putInt(UID).put("Démo".getBytes(UTF_8));
        fcs(b.array());
        return b.array();
    }

    @Test void bothDirectionsAndEveryAlignmentPreserveTheSource() {
        for (boolean v6 : List.of(true, false)) for (int extra = 0; extra <= 3; extra++) {
            var bytes = frame(v6, extra);
            var original = bytes.clone();
            var info = Pcapdroid.trailer(1, bytes.length, bytes).orElseThrow();
            assertEquals(UID, info.uid());
            assertEquals("Démo", info.label());
            assertEquals(v6 ? "DESTINATION" : "SOURCE", info.side());
            assertEquals(14, info.ipOffset());
            assertEquals((v6 ? 40 : 20) + extra, info.ipLength());
            assertArrayEquals(original, bytes);
        }
    }

    @Test void corruptOrTruncatedTrailerCannotAttributeAnApp() {
        var bytes = frame(false, 0);
        int at = bytes.length - 32;
        assertTrue(Pcapdroid.trailer(101, bytes.length, bytes).isEmpty());
        assertTrue(Pcapdroid.trailer(1, bytes.length + 1, bytes).isEmpty());
        for (int offset : List.of(0, 12, 14, 16, at - 1, at, at + 27, bytes.length - 1)) {
            var changed = bytes.clone();
            changed[offset]++;
            if (offset < bytes.length - 4) fcs(changed);
            assertTrue(Pcapdroid.trailer(1, changed.length, changed).isEmpty(), "offset " + offset);
        }
        ByteBuffer.wrap(bytes).putInt(at + 4, -1).put(at + 8, (byte) 0xff);
        fcs(bytes);
        var unknown = Pcapdroid.trailer(1, bytes.length, bytes).orElseThrow();
        assertEquals(-1, unknown.uid());
        assertTrue(unknown.label().isEmpty());
    }

    private static AndroidResolver resolver(String serial, boolean shared, int providerUid) {
        var game = new App(Presence.INSTALLED, "1.2", 12, UID, shared);
        var provider = new App(Presence.INSTALLED, "2.0.5", 98, providerUid, false);
        return AndroidResolver.forDevice(new Device(serial, "Device", "device", "7.1", 25, game, provider), PKG);
    }

    @Test void snapshotNeverPromotesLabelSharedOrUnknownUid() {
        var a = resolver("emulator-5554", false, 10500);
        var b = resolver("emulator-5556", false, 10500);
        var match = a.resolve(UID, "Démo");
        assertEquals("HIGH", match.confidence());
        assertEquals("GAME", match.group());
        assertEquals(PKG, match.packageName());
        assertNotEquals(match.instance(), b.resolve(UID, "Démo").instance());
        assertEquals("OTHER", a.resolve(10500, "").group());
        assertTrue(a.excludes(10500));
        assertTrue(a.excludes(11111));
        assertFalse(a.excludes(-1));
        assertFalse(a.excludes(UID));
        for (var unverified : List.of(a.resolve(-1, PKG), a.resolve(11111, PKG),
                resolver("a", true, 10500).resolve(UID, PKG), resolver("a", false, UID).resolve(UID, PKG))) {
            assertEquals("UNKNOWN", unverified.confidence());
            assertTrue(unverified.packageName().isEmpty());
        }
    }

    @Test void resolverPublishedBeforeFirstFrame() throws Exception {
        var snapshot = resolver("emulator-5554", false, 10500);
        var bytes = frame(false, 0);
        var data = ByteBuffer.allocate(40 + bytes.length).putInt(0xa1b2c3d4).putInt(0x00020004)
                .putLong(0).putInt(65535).putInt(1).putLong(0).putInt(bytes.length).putInt(bytes.length).put(bytes);
        var provider = new AndroidPcap(new AndroidPcap.WithResolver() {
            public AndroidResolver resolver() { return snapshot; }
            public ByteArrayInputStream call() { return new ByteArrayInputStream(data.array()); }
        });
        var received = new ArrayList<Wire.Packet>();
        assertNull(provider.resolver());
        provider.capture("", "", 65535, p -> {
            assertSame(snapshot, provider.resolver());
            received.add(p);
        }, () -> !received.isEmpty());
        assertArrayEquals(bytes, received.getFirst().bytes());
        assertSame(snapshot, provider.resolver());
    }

    private static void section(ByteBuffer out) {
        out.putInt(0x0a0d0d0a).putInt(28).putInt(0x1a2b3c4d).putShort((short) 1).putShort((short) 0)
                .putLong(-1).putInt(28);
        out.putInt(1).putInt(20).putShort((short) 101).putShort((short) 0).putInt(65535).putInt(20);
    }

    private static void mapping(ByteBuffer out, int pen, String name) {
        mapping(out, pen, name, UID);
    }

    private static void mapping(ByteBuffer out, int pen, String name, int uid) {
        byte[] pkg = name.getBytes(UTF_8), app = "Démo".getBytes(UTF_8);
        int size = (26 + pkg.length + app.length + 3) & ~3;
        var order = out.order();
        out.putInt(0xbad).putInt(size).putInt(pen);
        out.order(ByteOrder.LITTLE_ENDIAN).putShort((short) 1).put((byte) 1).put((byte) 0).putInt(uid)
                .put((byte) pkg.length).put((byte) app.length).put(pkg).put(app);
        while (out.position() % 4 != 0) out.put((byte) 0);
        out.order(order).putInt(size);
    }

    @Test void pcapngCapsMappingsAndDoesNotEvictEarlierOwners(@TempDir Path temp) throws Exception {
        var out = ByteBuffer.allocate(256 * 1024);
        section(out);
        for (int i = 0; i <= 4096; i++) mapping(out, 62652, PKG, UID + i);
        epb(out, "u-" + UID);
        epb(out, "u-" + (UID + 4096));
        var file = Files.write(temp.resolve("limit.pcapng"), Arrays.copyOf(out.array(), out.position()));
        var results = new ArrayList<Wire.Packet>();
        PcapReader.read(file, results::add, () -> false, ignored -> {});
        assertEquals(2, results.size());
        assertEquals(UID, results.getFirst().identity().uid());
        assertEquals(ApplicationIdentity.UNKNOWN, results.getLast().identity());
    }

    private static void epb(ByteBuffer out, String... comments) {
        int start = out.position();
        out.putInt(6).putInt(0).putInt(0).putInt(0).putInt(1000000).putInt(IP.length).putInt(IP.length).put(IP);
        for (String text : comments) {
            out.putShort((short) 1).putShort((short) text.length()).put(text.getBytes(UTF_8));
            while (out.position() % 4 != 0) out.put((byte) 0);
        }
        out.putInt(0);
        int size = out.position() + 4 - start;
        out.putInt(start + 4, size).putInt(size);
    }

    @Test void pcapngNeedsOneCommentAndUniqueMappingWithinSection(@TempDir Path temp) throws Exception {
        var out = ByteBuffer.allocate(4096);
        String id = "u-" + UID;
        for (var order : List.of(ByteOrder.BIG_ENDIAN, ByteOrder.LITTLE_ENDIAN)) {
            section(out.order(order));
            mapping(out, 42, PKG);
            mapping(out, 62652, "invalid/package");
            epb(out, id);
            mapping(out, 62652, PKG);
            epb(out, id);
            epb(out, id, id);
            epb(out, "u-4294967296");
            epb(out, "u--1");
            mapping(out, 62652, "org.example.other");
            epb(out, id);
            section(out);
            epb(out, id);
        }
        var file = Files.write(temp.resolve("fixture.pcapng"), Arrays.copyOf(out.array(), out.position()));
        var results = new ArrayList<Wire.Packet>();
        PcapReader.read(file, results::add, () -> false, ignored -> {});
        assertEquals(14, results.size());
        for (int i = 0; i < results.size(); i++) {
            var packet = results.get(i);
            assertArrayEquals(IP, packet.bytes());
            int offset = (int) packet.dataOffset();
            assertArrayEquals(IP, Arrays.copyOfRange(out.array(), offset, offset + IP.length));
            var app = packet.identity();
            if (i % 7 != 1) assertEquals(ApplicationIdentity.UNKNOWN, app);
            else {
                assertEquals(PKG, app.packageName());
                assertEquals("Démo", app.display());
                assertEquals("PCAPNG", app.origin());
                assertEquals("MEDIUM", app.confidence());
                assertEquals("UNKNOWN", app.group());
                assertEquals("UNKNOWN", app.side());
                assertEquals(1000, app.at());
            }
        }
    }
}
