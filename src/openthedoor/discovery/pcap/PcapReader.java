package openthedoor.discovery.pcap;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.function.*;
import java.util.regex.Pattern;
import openthedoor.discovery.Wire;
import openthedoor.discovery.Wire.*;

/**
 * Streaming PCAP 2.4 and pcapng 1.0 import. Only complete records and verified block
 * boundaries reach the sink. File offsets point at the first captured octet.
 */
public final class PcapReader {
    private static final int SHB = 0x0a0d0d0a;
    private static final int BOM = 0x1a2b3c4d;
    private static final int MICRO = 0xa1b2c3d4, NANO = 0xa1b23c4d;
    private static final int MAX_TLVS = 65536, MAX_NAMES_PER_BLOCK = 4096;
    private static final Pattern NAME = Pattern.compile("[-_a-zA-Z0-9.]+");
    private final CaptureInput in;
    private final long length;
    private final Wire.Sink sink;
    private final int liveSnaplen;
    private final List<Link> local = new ArrayList<>();
    private final PcapdroidMappings mappings = new PcapdroidMappings();
    private final Set<String> warnings = new HashSet<>();
    private long sectionEnd = -1;
    private int section = -1, interfaces, expectedSize;

    private PcapReader(CaptureInput input, Wire.Sink sink, int liveSnaplen) {
        this.in = input;
        this.length = input.limit;
        this.sink = sink;
        this.liveSnaplen = liveSnaplen;
    }

    /** Cancellation is cooperative. A physically short record raises EOFException. */
    public static void read(Path path, Wire.Sink sink, BooleanSupplier cancelled, LongConsumer progress)
            throws IOException {
        var attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attrs.isRegularFile()) throw new IOException("PCAP_SOURCE");
        try (var stream = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            var input = new CaptureInput(stream, attrs.size(), cancelled, progress);
            var reader = new PcapReader(input, sink, 0);
            input.checkCancelled();
            int magic = input.i32();
            if (magic == SHB) reader.ng();
            else reader.classic(magic);
            if (!input.finished()) throw new IOException("PCAP_CHANGED");
            input.checkCancelled();
            progress.accept(input.pos);
        }
    }

    /**
     * Read one open-ended classic PCAP stream. The caller owns and closes the stream.
     * EOF is a disconnect, never evidence that a live provider finished cleanly.
     */
    public static void live(InputStream stream, int snaplen, Wire.Sink sink, BooleanSupplier cancelled)
            throws IOException {
        if (snaplen <= 0 || snaplen > Wire.MAX_PACKET) throw new IllegalArgumentException("LIMIT");
        var input = new CaptureInput(stream, Long.MAX_VALUE, cancelled, ignored -> {});
        try{
            new PcapReader(input, sink, snaplen).classic(input.i32());
        }catch(EOFException end){
            if(input.fetched>0 && input.fetched<24)throw new EOFException("PCAP_PARTIAL_RECORD");
            throw end;
        }
    }

    private void warn(String code) throws IOException {
        if (warnings.add(code)) sink.warning(code);
    }

    private static int positiveOrZero(int n) throws IOException {
        if (n < 0) throw new IOException("PCAP_LENGTH_LIMIT");
        return n;
    }

    private void classic(int magic) throws IOException {
        in.little = magic == Integer.reverseBytes(MICRO) || magic == Integer.reverseBytes(NANO);
        if (in.little) magic = Integer.reverseBytes(magic);
        if (magic != MICRO && magic != NANO) throw new IOException("PCAP_SIGNATURE");
        if (in.u16() != 2 || in.u16() != 4) throw new IOException("PCAP_VERSION");
        in.skip(8); // Reserved1, Reserved2
        int snap = positiveOrZero(in.i32());
        if (snap == 0) throw new IOException("PCAP_SNAPSHOT");
        int type = in.i32();
        if (liveSnaplen > 0 && ((type != 101 && type != 1) || snap > Wire.MAX_PACKET))
            throw new IOException("PCAP_LINK");
        if ((type & 0x0bff0000) != 0) throw new IOException("PCAP_LINK_RESERVED");
        if ((type & 0xf4000000) != 0) warn("PCAP_FCS");
        var link = new Link(0, 0, type & 65535, snap, magic == MICRO ? 6 : 9, 0, "", "");
        sink.format("PCAP");
        sink.link(link);
        long scale = magic == MICRO ? 1_000_000L : 1_000_000_000L;
        while (in.pos < length) {
            in.checkCancelled();
            long start=in.pos;
            try{
                long seconds = in.u32(), fraction = in.u32();
                if (fraction >= scale) throw new IOException("PCAP_TIMESTAMP");
                int captured = positiveOrZero(in.i32()), original = positiveOrZero(in.i32());
                if (liveSnaplen > 0 && (captured == 0 || captured > liveSnaplen))
                    throw new IOException("PCAP_PACKET_LIMIT");
                var packet = payload(link, seconds * scale + fraction, captured, original);
                sink.packet(packet);
            }catch(EOFException end){
                if(liveSnaplen>0 && in.fetched>start)throw new EOFException("PCAP_PARTIAL_RECORD");
                throw end;
            }
        }
    }

    private Packet payload(Link link, Long stamp, int captured, int original) throws IOException {
        if (captured > Wire.MAX_PACKET) throw new IOException("PCAP_PACKET_LIMIT");
        if (captured > original || (link.snaplen() != 0 && captured > link.snaplen()))
            throw new IOException("PCAP_PACKET_LENGTH");
        return new Packet(link, stamp, original, liveSnaplen > 0 ? -1 : in.pos, in.bytes(captured));
    }

    private void ng() throws IOException {
        sink.format("PCAPNG");
        int type = SHB;
        for (;;) {
            in.checkCancelled();
            long start = in.pos - 4;
            int word = in.i32();
            if (type == SHB) {
                if (sectionEnd != -1 && start != sectionEnd) throw new IOException("PCAP_SECTION_SIZE");
                // The first two words were read with the previous section's byte order.
                int marker = in.i32();
                if (marker == Integer.reverseBytes(BOM)) {
                    in.little = !in.little;
                    word = Integer.reverseBytes(word);
                } else if (marker != BOM) throw new IOException("PCAP_BYTE_ORDER");
            }
            long size = Integer.toUnsignedLong(word);
            int min = switch (type) {
                case SHB -> 28;
                case 1 -> 20;
                case 3, 4 -> 16;
                case 5 -> 24;
                case 6 -> 32;
                default -> 12;
            };
            if (size < min || (size & 3) != 0) throw new IOException("PCAP_BLOCK_SIZE");
            if (size > length - start) throw new EOFException("PCAP_TRUNCATED");
            long end = start + size;
            if (type != SHB && sectionEnd != -1 && end > sectionEnd) throw new IOException("PCAP_SECTION_SIZE");
            in.limit = end - 4;
            expectedSize = word;
            switch (type) {
                case SHB -> header(end);
                case 1 -> idb();
                case 6 -> packet(false);
                case 3 -> packet(true);
                case 5 -> stats();
                case 4 -> names();
                case 0x00000bad -> custom();
                default -> {
                    // Unknown and sensitive block bodies are never decoded, copied or handed to the sink.
                    in.skip(in.limit - in.pos);
                    trailer();
                    warn(switch (type) {
                        case 2 -> "PCAP_OBSOLETE_PACKET";
                        case 10 -> "PCAP_SECRETS_SKIPPED";
                        default -> "PCAP_UNKNOWN_BLOCK";
                    });
                }
            }
            if (in.pos == length) break;
            type = in.i32();
        }
        if (sectionEnd != -1 && in.pos != sectionEnd) throw new EOFException("PCAP_TRUNCATED");
    }

    private void trailer() throws IOException {
        if (in.pos != in.limit) throw new IOException("PCAP_BLOCK_SIZE");
        in.limit = length;
        if (in.i32() != expectedSize) throw new IOException("PCAP_BLOCK_TRAILER");
    }

    private void header(long end) throws IOException {
        int major = in.u16(), minor = in.u16();
        if (major != 1 || (minor != 0 && minor != 2)) throw new IOException("PCAP_VERSION");
        long count = in.i64();
        if (count < -1 || count >= 0 && (count & 3) != 0) throw new IOException("PCAP_SECTION_SIZE");
        if (count > length - end) throw new EOFException("PCAP_TRUNCATED");
        sectionEnd = count == -1 ? -1 : end + count;
        if (++section >= 65536) throw new IOException("PCAP_SECTION_LIMIT");
        local.clear();
        mappings.clear();
        options(0);
        trailer();
    }

    private Link reference(int index) throws IOException {
        if (index < 0 || index >= local.size()) throw new IOException("PCAP_INTERFACE");
        return local.get(index);
    }

    private void idb() throws IOException {
        if (++interfaces > Wire.MAX_INTERFACES) throw new IOException("PCAP_INTERFACE_LIMIT");
        int type = in.u16();
        in.skip(2);
        int snap = positiveOrZero(in.i32());
        var opts = options(1);
        trailer();
        var link = new Link(section, local.size(), type, snap, opts.resolution, opts.offset, opts.name, opts.description);
        local.add(link);
        sink.link(link);
    }

    private void packet(boolean simple) throws IOException {
        Link link = reference(simple ? 0 : in.i32());
        Long ticks = simple ? null : in.ticks();
        int captured = simple ? 0 : positiveOrZero(in.i32());
        int original = positiveOrZero(in.i32());
        if (simple) captured = link.snaplen() == 0 ? original : Math.min(original, link.snaplen());
        var packet = payload(link, ticks, captured, original);
        padding(captured);
        int uid = !simple && in.pos != in.limit ? options(6).uid : -1;
        trailer();
        sink.packet(mappings.attach(packet, uid));
    }

    private void custom() throws IOException {
        byte[] body = null;
        if (in.limit - in.pos >= 4 && in.i32() == 62652) {
            long size = in.limit - in.pos;
            if (size >= 12 && size <= 136) body = in.bytes((int) size);
        }
        in.skip(in.limit - in.pos);
        trailer();
        if (body == null || !mappings.accept(body)) warn("PCAP_UNKNOWN_BLOCK");
    }

    private void stats() throws IOException {
        Link link = reference(in.i32());
        long ticks = in.ticks();
        var opts = options(5);
        trailer();
        sink.stats(new Stats(link, ticks, opts.received, opts.dropped));
    }

    private static final class Options {
        int uid = -1;
        int resolution = 6;
        long offset;
        String name = "", description = "";
        Long received, dropped;
    }

    private Options options(int type) throws IOException {
        var o = new Options();
        int count = 0, seen = 0;
        while (in.pos < in.limit) {
            if (++count > MAX_TLVS) throw new IOException("PCAP_OPTION_LIMIT");
            int code = in.u16(), size = in.u16();
            if (code == 0) {
                if (size != 0 || in.pos != in.limit) throw new IOException("PCAP_OPTION_END");
                break;
            }
            if (type == 6 && code == 1) {
                if ((seen & 2) == 0 && size >= 3 && size <= 12) {
                    o.uid = PcapdroidMappings.uid(in.bytes(size));
                } else {
                    o.uid = -1;
                    in.skip(size);
                }
                seen |= 2;
            } else if (type == 1 && (code == 2 || code == 3 || code == 9 || code == 14)
                    || type == 5 && (code == 4 || code == 5)) {
                if ((seen & (1 << code)) != 0) throw new IOException("PCAP_DUPLICATE_OPTION");
                seen |= 1 << code;
                if (code == 2 || code == 3) {
                    if (size <= 4096) {
                        String value = new String(in.bytes(size), StandardCharsets.UTF_8)
                                .replaceAll("[\\p{Cntrl}\\p{Cf}]", "");
                        if (code == 2) o.name = value;
                        else o.description = value;
                    } else {
                        in.skip(size);
                        warn("PCAP_TEXT_LIMIT");
                    }
                } else {
                    if (size != (code == 9 ? 1 : 8)) throw new IOException("PCAP_OPTION_SIZE");
                    switch (code) {
                        case 4 -> o.received = in.i64();
                        case 5 -> o.dropped = in.i64();
                        case 9 -> o.resolution = in.u8();
                        case 14 -> o.offset = in.i64();
                    }
                }
            } else in.skip(size);
            padding(size);
        }
        return o;
    }

    private void names() throws IOException {
        var names = new ArrayList<Name>();
        int count = 0, strings = 0;
        for (;;) {
            if (++count > MAX_TLVS) throw new IOException("PCAP_NAME_LIMIT");
            int type = in.u16(), size = in.u16();
            if (type == 0) {
                if (size != 0) throw new IOException("PCAP_NAME_END");
                break;
            }
            if (type == 1 || type == 2) {
                int addr = type == 1 ? 4 : 16;
                if (size < addr + 2) throw new IOException("PCAP_NAME_SIZE");
                byte[] raw = in.bytes(addr);
                String address = (type == 1 ? InetAddress.getByAddress(raw)
                        : Inet6Address.getByAddress(null, raw, -1)).getHostAddress();
                byte[] values = in.bytes(size - addr);
                if (values[values.length - 1] != 0) throw new IOException("PCAP_NAME_END");
                int first = 0;
                for (int i = 0; i < values.length; i++) {
                    if (values[i] != 0) continue;
                    if (i == first) throw new IOException("PCAP_NAME_SIZE");
                    if (++strings > MAX_NAMES_PER_BLOCK) throw new IOException("PCAP_NAME_LIMIT");
                    if (i - first <= 255) {
                        String domain = new String(values, first, i - first, StandardCharsets.UTF_8);
                        if (!NAME.matcher(domain).matches()) warn("PCAP_NAME_SKIPPED");
                        else names.add(new Name(section, address, domain));
                    } else warn("PCAP_NAME_SKIPPED");
                    first = i + 1;
                }
            } else {
                in.skip(size);
                warn("PCAP_NAME_SKIPPED");
            }
            padding(size);
        }
        options(4);
        trailer();
        for (var n : names) sink.name(n);
    }

    private void padding(int size) throws IOException {
        for (int i = (-size) & 3; i > 0; i--) {
            if (in.u8() != 0) warn("PCAP_NONZERO_PADDING");
        }
    }
}
