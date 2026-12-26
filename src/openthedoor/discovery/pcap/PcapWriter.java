package openthedoor.discovery.pcap;

import java.io.*;
import io.netty.util.NetUtil;
import java.nio.charset.StandardCharsets;
import java.util.*;
import openthedoor.discovery.Wire;
import openthedoor.discovery.Wire.*;

/**
 * Streaming, little-endian export. Callers must stage output and publish only on success.
 * Link declarations can precede all packets. Event sections must arrive in capture order.
 */
public final class PcapWriter implements Wire.Sink, AutoCloseable {
    private final OutputStream out;
    private final boolean ng;
    private final TreeMap<Integer, List<Link>> pending = new TreeMap<>();
    private int count, section = -1, written;
    private Link classic;
    private boolean closed;

    public PcapWriter(OutputStream stream, boolean pcapng) {
        out = new BufferedOutputStream(Objects.requireNonNull(stream), 65536);
        ng = pcapng;
    }

    private void u16(int n) throws IOException {
        out.write(n);
        out.write(n >>> 8);
    }

    private void u32(int n) throws IOException {
        u16(n);
        u16(n >>> 16);
    }

    private void i64(long n) throws IOException {
        u32((int) n);
        u32((int) (n >>> 32));
    }

    private void ticks(long n) throws IOException {
        u32((int) (n >>> 32));
        u32((int) n);
    }

    private static int padded(int n) { return (n + 3) & ~3; }

    private void data(byte[] bytes) throws IOException {
        out.write(bytes);
        for (int i = bytes.length; i < padded(bytes.length); i++) out.write(0);
    }

    private void block(int type, int length) throws IOException {
        u32(type);
        u32(length);
    }

    private void number(int code, long value) throws IOException {
        u16(code);
        u16(8);
        i64(value);
    }

    private static byte[] utf8(String value) throws IOException {
        if (value == null || value.isEmpty()) return new byte[0];
        if (value.length() > 4096 || value.indexOf('\0') >= 0) throw new IOException("PCAP_TEXT_LIMIT");
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private void text(int code, byte[] bytes) throws IOException {
        if (bytes.length == 0) return;
        u16(code);
        u16(bytes.length);
        data(bytes);
    }

    private static int cost(byte[] bytes) {
        return bytes.length == 0 ? 0 : 4 + padded(bytes.length);
    }

    private void idb(Link link) throws IOException {
        byte[] name = utf8(link.name()), description = utf8(link.description());
        int length = 32 + cost(name) + cost(description) + (link.offset() == 0 ? 0 : 12);
        block(1, length);
        u16(link.type());
        u16(0);
        u32(link.snaplen());
        text(2, name);
        text(3, description);
        u16(9);
        u16(1);
        u32(link.resolution());
        if (link.offset() != 0) number(14, link.offset());
        u32(0);
        u32(length);
    }

    private void begin(int id) throws IOException {
        section = id;
        written = 0;
        block(0x0a0d0d0a, 28);
        u32(0x1a2b3c4d);
        u16(1);
        u16(0);
        i64(-1);
        u32(28);
    }

    private void emitLinks() throws IOException {
        var links = pending.get(section);
        if (links != null) {
            while (written < links.size()) idb(links.get(written++));
        }
    }

    private void select(int id) throws IOException {
        if (closed || id < 0 || id < section) throw new IOException("PCAP_SECTION_ORDER");
        while (!pending.isEmpty() && pending.firstKey() < id) {
            if (section != pending.firstKey()) begin(pending.firstKey());
            emitLinks();
            pending.pollFirstEntry();
        }
        if (id != section) begin(id);
        emitLinks();
    }

    @Override public void link(Link l) throws IOException {
        if (closed || l.section() < 0 || l.index() < 0 || l.type() < 0 || l.type() > 65535 ||
                l.snaplen() < 0 || l.resolution() < 0 || l.resolution() > 255)
            throw new IOException("PCAP_INTERFACE");
        if (!ng) {
            if (classic != null) {
                if (!classic.equals(l)) throw new IOException("PCAP_SINGLE_INTERFACE");
                return;
            }
            if (l.resolution() != 6 && l.resolution() != 9) throw new IOException("PCAP_RESOLUTION");
            classic = l;
            u32(l.resolution() == 6 ? 0xa1b2c3d4 : 0xa1b23c4d);
            u16(2);
            u16(4);
            i64(0);
            u32(l.snaplen() == 0 ? Wire.MAX_PACKET : l.snaplen());
            u32(l.type());
            return;
        }
        if (l.section() < section) throw new IOException("PCAP_SECTION_ORDER");
        var links = pending.computeIfAbsent(l.section(), k -> new ArrayList<>());
        if (l.index() < links.size() && l.equals(links.get(l.index()))) return;
        if (l.index() != links.size()) throw new IOException("PCAP_INTERFACE_ORDER");
        if (++count > Wire.MAX_INTERFACES) throw new IOException("PCAP_INTERFACE_LIMIT");
        links.add(l);
    }

    @Override public void packet(Packet packet) throws IOException {
        var l = packet.link();
        int captured = packet.bytes().length, original = packet.original();
        if (captured > Wire.MAX_PACKET || captured > original || (l.snaplen() > 0 && captured > l.snaplen()))
            throw new IOException("PCAP_PACKET_LENGTH");
        link(l);
        Long timestamp = packet.ticks();
        if (!ng) {
            if (timestamp == null) throw new IOException("PCAP_TIME_MISSING");
            long base = l.resolution() == 6 ? 1_000_000 : 1_000_000_000;
            long seconds;
            try { seconds = Math.addExact(l.offset(), Long.divideUnsigned(timestamp, base)); }
            catch (ArithmeticException e) { throw new IOException("PCAP_TIME_RANGE"); }
            if (seconds < 0 || seconds > 0xffffffffL) throw new IOException("PCAP_TIME_RANGE");
            u32((int)seconds);
            u32((int)Long.remainderUnsigned(timestamp, base));
            u32(captured);
            u32(original);
            out.write(packet.bytes());
            return;
        }
        select(l.section());
        int length = (timestamp == null ? 16 : 32) + padded(captured);
        if (timestamp == null) {
            int required = l.snaplen() == 0 ? original : Math.min(original, l.snaplen());
            if (l.index() != 0 || captured != required) throw new IOException("PCAP_SIMPLE_PACKET");
            block(3, length);
        } else {
            block(6, length);
            u32(l.index());
            ticks(timestamp);
            u32(captured);
        }
        u32(original);
        data(packet.bytes());
        u32(length);
    }

    @Override public void stats(Stats stats) throws IOException {
        if (!ng || stats.ticks() == null) throw new IOException("PCAP_STATS");
        link(stats.link());
        select(stats.link().section());
        int length = 28 + (stats.received() == null ? 0 : 12) + (stats.dropped() == null ? 0 : 12);
        block(5, length);
        u32(stats.link().index());
        ticks(stats.ticks());
        if (stats.received() != null) number(4, stats.received());
        if (stats.dropped() != null) number(5, stats.dropped());
        u32(0);
        u32(length);
    }

    @Override public void name(Name name) throws IOException {
        if (!ng) throw new IOException("PCAP_NAME");
        byte[] domain = utf8(name.domain());
        if (domain.length == 0 || domain.length > 255 || !name.address().matches("[0-9a-fA-F:]{2,45}|[0-9.]{7,15}"))
            throw new IOException("PCAP_NAME");
        byte[] address = NetUtil.createByteArrayFromIpAddressString(name.address());
        if (address == null) throw new IOException("PCAP_NAME");
        select(name.section());
        int size = address.length + domain.length + 1;
        int length = 20 + padded(size);
        block(4, length);
        u16(address.length == 4 ? 1 : 2);
        u16(size);
        out.write(address);
        out.write(domain);
        for (int i = size - 1; i < padded(size); i++) out.write(0);
        u32(0);
        u32(length);
    }

    @Override public void close() throws IOException {
        if (closed) return;
        try (out) {
            if (ng) {
                if (!pending.isEmpty()) select(pending.lastKey());
                if (section == -1) begin(0);
            } else if (classic == null) throw new IOException("PCAP_INTERFACE");
        } finally { closed = true; }
    }
}
