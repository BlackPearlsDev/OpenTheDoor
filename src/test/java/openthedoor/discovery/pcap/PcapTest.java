package openthedoor.discovery.pcap;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import openthedoor.discovery.Wire;
import openthedoor.discovery.Wire.*;
import static java.nio.ByteOrder.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

/** The test vectors do not use the exporter. Every expected length and timestamp is independently specified. */
class PcapTest {
    @TempDir Path temp;
    private static final byte[] DATA = {0, 1, (byte)0xab, (byte)0xff, 0x7f};
    private static final byte[] SECRET = "secret-canary-7715".getBytes(UTF_8);
    private static final class Seen implements Sink {
        String format;
        List<Link> links = new ArrayList<>();
        List<Packet> packets = new ArrayList<>();
        List<Stats> counters = new ArrayList<>();
        List<Name> names = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        public void format(String f) {format = f;}
        public void link(Link l) {links.add(l);}
        public void packet(Packet p) {packets.add(p);}
        public void stats(Stats s) {counters.add(s);}
        public void name(Name n) {names.add(n);}
        public void warning(String s) {warnings.add(s);}
    }

    private static byte[] join(byte[]... parts) {
        var b = new ByteArrayOutputStream();
        for (byte[] part : parts) b.writeBytes(part);
        return b.toByteArray();
    }
    private static ByteBuffer buf(ByteOrder order) {return ByteBuffer.allocate(2048).order(order);}
    private static byte[] done(ByteBuffer b) {return Arrays.copyOf(b.array(), b.position());}
    private static byte[] classic(ByteOrder order, boolean nano) {
        var b = buf(order);
        b.putInt(nano ? 0xa1b23c4d : 0xa1b2c3d4).putShort((short)2).putShort((short)4);
        b.putInt(123).putInt(456).putInt(65535).putInt(1);
        b.putInt(-1).putInt(nano ? 999999999 : 999999).putInt(DATA.length).putInt(7).put(DATA);
        b.putInt(1700000000).putInt(42).putInt(0).putInt(0);
        return done(b);
    }
    private static byte[] block(int type, ByteBuffer body) {
        int n = body.position() + 12;
        assertEquals(0, n % 4);
        return done(buf(body.order()).putInt(type).putInt(n).put(done(body)).putInt(n));
    }
    private static byte[] shb(ByteOrder o, long length) {
        return block(0x0a0d0d0a, buf(o).putInt(0x1a2b3c4d).putShort((short)1).putShort((short)0).putLong(length));
    }
    private static void option(ByteBuffer b, int code, byte[] value) {
        b.putShort((short)code).putShort((short)value.length).put(value);
        while ((b.position() & 3) != 0) b.put((byte)0);
    }
    private static byte[] idb(ByteOrder o, int type, int snap, int res, long offset) {
        var b = buf(o).putShort((short)type).putShort((short)0).putInt(snap);
        option(b, 2, "lab".getBytes(UTF_8));
        option(b, 3, "synthetic".getBytes(UTF_8));
        option(b, 9, new byte[]{(byte)res});
        option(b, 14, done(buf(o).putLong(offset)));
        option(b, 11, SECRET);
        return block(1, b.putInt(0));
    }
    private static byte[] epb(ByteOrder o, int device) {
        var b = buf(o).putInt(device).putInt(0x81234567).putInt(0x76543210);
        b.putInt(DATA.length).putInt(10).put(DATA).put(new byte[3]);
        option(b, 1, SECRET);
        return block(6, b.putInt(0));
    }
    private static byte[] isb(ByteOrder o, int device) {
        var b = buf(o).putInt(device).putInt(50).putInt(1);
        option(b, 4, done(buf(o).putLong(0x0123456789abcdefL)));
        option(b, 5, done(buf(o).putLong(7)));
        return block(5, b); // older writers may omit opt_endofopt when no bytes remain
    }
    private static byte[] nrb(ByteOrder o) {
        var b = buf(o);
        option(b, 1, join(new byte[]{1,2,3,4},"lab.example\0x.example\0".getBytes(UTF_8)));
        option(b, 2, join(new byte[16],"loop.example\0".getBytes(UTF_8)));
        option(b, 0x111, new byte[]{9});
        b.putInt(0);
        option(b, 1, SECRET);
        return block(4, b.putInt(0));
    }
    private static byte[] corpus() {
        var o = LITTLE_ENDIAN;
        byte[] first = join(idb(o, 0, 4, 6, 0), idb(o, 101, 1000, 138, -7),
                block(3, buf(o).putInt(10).putInt(0x12345678)), epb(o,1), isb(o,1), nrb(o),
                block(10, buf(o).putInt(1).putInt(SECRET.length).put(SECRET).putShort((short)0)),
                block(0x40000001, buf(o).putInt(-1)));
        return join(shb(o,first.length), first, shb(BIG_ENDIAN,-1), idb(BIG_ENDIAN, 1, 0, 9, 123),
                epb(BIG_ENDIAN,0), isb(BIG_ENDIAN,0));
    }
    private Path file(byte[] bytes) throws IOException {
        return Files.write(temp.resolve("unknown.bin"), bytes);
    }
    private Seen read(byte[] bytes) throws IOException {
        var seen = new Seen();
        var last = new AtomicLong(-1);
        PcapReader.read(file(bytes), seen, ()->false, value->{
            assertTrue(value >= last.getAndSet(value));
            assertTrue(value <= bytes.length);
        });
        assertEquals(bytes.length, last.get());
        return seen;
    }
    @Test void classicBothOrdersAndScales() throws Exception {
        for (var order : List.of(BIG_ENDIAN, LITTLE_ENDIAN)) for (boolean nano : List.of(false,true)) {
            var bytes = classic(order,nano);
            var seen = read(bytes);
            assertEquals("PCAP",seen.format);
            assertEquals(1,seen.links.size());
            var l = seen.links.getFirst();
            assertEquals(nano ? 9 : 6,l.resolution());
            assertEquals(2,seen.packets.size());
            var p = seen.packets.getFirst();
            assertArrayEquals(DATA,p.bytes());
            assertEquals(40,p.dataOffset());
            assertEquals(7,p.original());
            assertEquals(nano ? 4_294_967_295_999_999_999L : 4_294_967_295_999_999L,p.ticks());
            assertEquals(4_294_967_295_999L,Wire.millis(l,p.ticks()));
            var out = new ByteArrayOutputStream();
            try (var writer = new PcapWriter(out,false)) {
                writer.link(l);
                for (Packet packet : seen.packets) writer.packet(packet);
            }
            var replay = read(out.toByteArray());
            compare(seen,replay);
        }
    }

    private void compare(Seen a, Seen b) {
        assertEquals(a.format,b.format);
        assertEquals(a.links,b.links);
        assertEquals(a.counters,b.counters);
        assertEquals(a.names,b.names);
        assertEquals(a.packets.size(),b.packets.size());
        for (int i=0; i<a.packets.size(); i++) {
            var p=a.packets.get(i); var q=b.packets.get(i);
            assertEquals(p.link(),q.link());
            assertEquals(p.ticks(),q.ticks());
            assertEquals(p.original(),q.original());
            assertArrayEquals(p.bytes(),q.bytes());
        }
    }

    @Test void sectionsInterfacesTimesCountersAndPrivateOptions() throws Exception {
        var bytes = corpus();
        var seen = read(bytes);
        assertEquals("PCAPNG",seen.format);
        assertEquals(3,seen.links.size());
        assertEquals(new Link(0,1,101,1000,138,-7,"lab","synthetic"),seen.links.get(1));
        assertEquals(new Link(1,0,1,0,9,123,"lab","synthetic"),seen.links.get(2));
        assertEquals(3,seen.packets.size());
        assertNull(seen.packets.getFirst().ticks());
        assertEquals(4,seen.packets.getFirst().bytes().length);
        assertEquals(10,seen.packets.getFirst().original());
        for (int i=1;i<=2;i++) {
            var p = seen.packets.get(i);
            assertEquals(0x8123456776543210L,p.ticks());
            assertEquals(seen.links.get(i),p.link());
            assertArrayEquals(DATA,Arrays.copyOfRange(bytes,(int)p.dataOffset(),(int)p.dataOffset()+DATA.length));
            assertEquals(new Stats(p.link(),(50L<<32)+1,0x0123456789abcdefL,7L),seen.counters.get(i-1));
        }
        assertEquals(-5500, Wire.millis(seen.links.get(1),1536L));
        assertEquals(new Name(0,"1.2.3.4","x.example"),seen.names.get(1));
        assertEquals(3,seen.names.size());
        assertTrue(seen.warnings.containsAll(List.of("PCAP_SECRETS_SKIPPED","PCAP_UNKNOWN_BLOCK","PCAP_NAME_SKIPPED")));
        var out=new ByteArrayOutputStream();
        try (var writer=new PcapWriter(out,true)) {
            for (var l:seen.links) writer.link(l);
            for (var n:seen.names) writer.name(n);
            writer.packet(seen.packets.getFirst());
            writer.packet(seen.packets.get(1));
            writer.stats(seen.counters.getFirst());
            writer.packet(seen.packets.get(2));
            writer.stats(seen.counters.getLast());
        }
        assertFalse(out.toString(UTF_8).contains(new String(SECRET,UTF_8)));
        var replay = read(out.toByteArray());
        compare(seen,replay);
        assertTrue(replay.warnings.isEmpty());
    }

    @Test void truncationIsDistinctFromShortButCompleteFrames() throws Exception {
        var record = classic(LITTLE_ENDIAN,false);
        for (int n=0;n<record.length;n++) {
            if(n==24 || n==45)continue; // legal record boundaries
            var bytes = Arrays.copyOf(record,n);
            var seen = new Seen();
            assertThrows(EOFException.class,()->PcapReader.read(file(bytes),seen,()->false,x->{}));
            assertEquals(n>=45?1:0,seen.packets.size());
        }
        byte[] ng = join(shb(BIG_ENDIAN,-1),idb(BIG_ENDIAN,1,0,9,0),epb(BIG_ENDIAN,0));
        for (int n=1;n<epb(BIG_ENDIAN,0).length;n++) {
            var bytes = Arrays.copyOf(ng,ng.length-n);
            var seen = new Seen();
            assertThrows(EOFException.class,()->PcapReader.read(file(bytes),seen,()->false,x->{}));
            assertTrue(seen.packets.isEmpty());
        }
        ng[ng.length-1] ^= 1;
        var seen = new Seen();
        assertThrows(IOException.class,()->PcapReader.read(file(ng),seen,()->false,x->{}));
        assertTrue(seen.packets.isEmpty(),"trailer must be checked before publishing the packet");
    }

    @Test void incorrectStructureAndLimitsAreRejected() throws Exception {
        var o = LITTLE_ENDIAN;
        var section = shb(o,-1);
        var link = idb(o,1,128,6,0);
        var tiny = new byte[24];
        var badId = join(section,link,epb(o,1));
        var badCount = join(shb(o,4),link);
        var badAlignment = join(section,done(buf(o).putInt(1234).putInt(13).putInt(0).put((byte)0)));
        var badRecord = join(section,block(4,buf(o).putInt(1).putInt(0)));
        var invalidEnd = join(section,block(4,buf(o).putInt(0).putInt(0).putInt(0)));
        var duplicate = buf(o).putInt(1).putInt(9000);
        for(int i=0;i<2;i++) option(duplicate,9,new byte[]{6});
        var oversized=join(section,idb(o,1,0,6,0),block(3,buf(o).putInt(2<<20)));
        for(var test:List.of(tiny,badId,badCount,badAlignment,badRecord,invalidEnd,oversized,
                join(section,block(1,duplicate)),join(section,link,section,epb(o,0)),
                join(section,link,block(3,buf(o).putInt(0).putInt(0))),
                join(section,block(1,buf(o).putInt(1).putInt(120).putInt(-1))),
                join(section,block(5,buf(o).putInt(0).putLong(0)))))
            assertThrows(IOException.class,()->read(test));
        for(int offset : List.of(4,16,20,28,32,36)) {
            var bytes=classic(o,false);
            ByteBuffer.wrap(bytes).order(o).putInt(offset, offset==16 || offset==36 ? 0 : -1);
            assertThrows(IOException.class,()->read(bytes));
        }
        var many = new ByteArrayOutputStream();
        many.writeBytes(section);
        for(int i=0;i<=Wire.MAX_INTERFACES;i++) many.writeBytes(link);
        var failure=assertThrows(IOException.class,()->read(many.toByteArray()));
        assertEquals("PCAP_INTERFACE_LIMIT",failure.getMessage());
    }

    @Test void cancellationCheckedBetweenPacketsAndInsideUnknownBlocks() throws Exception {
        var flags=new AtomicBoolean();
        var count=new AtomicInteger();
        var path=file(classic(LITTLE_ENDIAN,false));
        assertThrows(CancellationException.class,()->PcapReader.read(path,p->{
            count.incrementAndGet();
            flags.set(true);
        },flags::get,n->{}));
        assertEquals(1,count.get());
        byte[] large = new byte[2<<20];
        ByteBuffer.wrap(large).order(BIG_ENDIAN).putInt(100).putInt(large.length).putInt(large.length-4,large.length);
        flags.set(false);
        file(join(shb(BIG_ENDIAN,-1),large));
        assertThrows(CancellationException.class,()->PcapReader.read(path,p->fail(),flags::get,
                progress->{if(progress>=65536)flags.set(true);}));
    }

    @Test void exporterFailsClosedOnUnrepresentableRecords() throws Exception {
        var seen=read(corpus());
        var link=seen.links.getFirst();
        try(var writer=new PcapWriter(OutputStream.nullOutputStream(),false)){
            writer.link(link);
            assertThrows(IOException.class,()->writer.packet(seen.packets.getFirst()));
            assertThrows(IOException.class,()->writer.link(seen.links.get(2)));
            assertThrows(IOException.class,()->writer.packet(new Packet(link,-1L,4,-1,new byte[0])));
        }
        try(var writer=new PcapWriter(OutputStream.nullOutputStream(),true)){
            writer.link(link);
            assertThrows(IOException.class,()->writer.packet(new Packet(link,null,5,-1,new byte[1])));
            writer.packet(seen.packets.get(2));
            assertThrows(IOException.class,()->writer.packet(seen.packets.getFirst()));
        }
    }
}
