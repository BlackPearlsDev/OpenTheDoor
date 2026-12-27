import java.io.ByteArrayOutputStream;
import java.util.*;
import java.util.zip.GZIPOutputStream;
import openthedoor.inspection.auto.AutoDecode;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Deterministic reference inputs for the 00.9.3 and 00.9.4 public AutoDecode API.
 * No disk, sockets, real application, platform metadata or package ownership.
 */
public final class DecoderCorpus {
    private record Case(String label, String transport, byte[] input, String expected) {
        List<AutoDecode.Part> read() {
            return AutoDecode.decode(input,transport,transport.equals("UDP"),false);
        }
    }
    private static byte[] text(String s) { return s.getBytes(UTF_8); }
    private static byte[] hex(String s) { return HexFormat.of().parseHex(s.replace(" ","")); }
    private static byte[] join(byte[]... parts) {
        var b = new ByteArrayOutputStream();
        for (byte[] part : parts) b.writeBytes(part);
        return b.toByteArray();
    }
    private static Case tcp(String label, String expected, byte[] input) {
        return new Case(label,"TCP",input,expected);
    }
    private static Case udp(String label, String expected, byte[] input) {
        return new Case(label,"UDP",input,expected);
    }
    private static List<Case> fixtures() throws Exception {
        var samples = new ArrayList<Case>();
        var score = text("{\"score\":42}");
        var zip = new ByteArrayOutputStream();
        try (var gzip = new GZIPOutputStream(zip)) { gzip.write(score); }
        samples.add(tcp("JSON","JSON",score));
        samples.add(tcp("XML","XML",text("<score>42</score>")));
        samples.add(tcp("HTTP","HTTP",text("GET /ping HTTP/1.1\r\nHost: test.invalid\r\n\r\n")));
        samples.add(tcp("GZIP","GZIP → JSON",zip.toByteArray()));
        samples.add(udp("plain","ASCII",text("PING")));
        samples.add(tcp("TLS","TLS",join(hex("160301002d 01000029 0303"),new byte[32],hex("00 0002 1301 01 00"))));
        samples.add(tcp("MessagePack","MSGPACK",hex("81 a573636f7265 2a")));
        samples.add(udp("CBOR","CBOR",hex("a1 6573636f7265 182a")));
        samples.add(tcp("BSON","BSON",hex("10000000 10 73636f726500 2a000000 00")));
        samples.add(tcp("AMF0","AMF0",hex("03 0005 73636f7265 00 4045000000000000 000009")));
        samples.add(udp("AMF3","AMF3",hex("0a 0b 01 0b 73636f7265 04 2a 01")));
        samples.add(udp("Protobuf","PROTOBUF",hex("082a12044e6f76611801")));
        samples.add(tcp("LZ4","LZ4 → ASCII",join(hex("04224d18604082 0a000000 1841010050"),text("12345"),new byte[4])));
        samples.add(tcp("U16BE","JSON+JSON",join(hex("000c"),score,hex("000c"),score)));
        samples.add(tcp("U32LE","JSON+JSON",join(hex("0c000000"),score,hex("0c000000"),score)));
        samples.add(tcp("varint","JSON+JSON",join(hex("0c"),score,hex("0c"),score)));
        samples.add(tcp("HTTP/2","HTTP/2",join(text("PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n"),hex("000006040000000000 000500004000"))));
        // Public header only, deliberately opaque synthetic bytes rather than a cryptographic exchange.
        for (String version : List.of("e000000001","f06b3343cf"))
            samples.add(udp("QUIC-"+version,"QUIC",join(hex(version+"08010203040506070804a1a2a3a414"),new byte[20])));
        samples.add(tcp("Zstandard","ZSTD",hex("28b52ffd 2004 210000 41424344")));
        // The Brotli case tests just the declaration. No assertion about its body.
        samples.add(tcp("Brotli-declaration","HTTP → BROTLI",join(text(
                "HTTP/1.1 200 OK\r\nContent-Encoding: br\r\nContent-Length: 1\r\n\r\n"),hex("3b"))));
        return List.copyOf(samples);
    }
    public static void main(String[] args) throws Exception {
        if (args.length!=1 || !Set.of("--baseline","--verify").contains(args[0]))
            throw new IllegalArgumentException("--baseline or --verify");
        var samples = fixtures();
        int expected=0, unknown=0, opaque=0, rows=0, invalid=0;
        var notes = new TreeMap<String,Integer>();
        for (Case sample : samples) {
            var original = sample.input.clone();
            var parts = sample.read();
            String actual = String.join("+",parts.stream().map(AutoDecode.Part::format).toList());
            if (sample.expected.equals(actual)) expected++;
            if (actual.equals("UNKNOWN")) unknown++;
            if (parts.stream().anyMatch(x->x.category().equals("ENCRYPTED"))) opaque++;
            var note = parts.getFirst().note();
            notes.merge(note,1,Integer::sum);
            rows+=parts.size();
            int pos=0;
            for (var p : parts) {
                if (p.offset()!=pos || p.size()<=0) throw new AssertionError(sample.label);
                pos+=p.size();
            }
            if (pos!=sample.input.length || !Arrays.equals(original,sample.input)) throw new AssertionError("source changed");
            System.out.printf("%s | %s | %s | %s%n",sample.label,sample.expected.equals(actual)?"MATCH":"MISS",actual,note);
        }
        var random = new Random(9400);
        var noise = new ArrayList<Case>();
        for (int i=0; i<512; i++) {
            byte[] data = new byte[32+random.nextInt(224)];
            random.nextBytes(data);
            noise.add(new Case("noise",i%2==0?"UDP":"TCP",data,"UNKNOWN"));
        }
        long[] times = new long[9];
        for (int round=-1; round<times.length; round++) {
            long start = System.nanoTime();
            for (var sample : noise) {
                var result = sample.read();
                if (round==-1 && (result.size()!=1 || !result.getFirst().format().equals("UNKNOWN"))) invalid++;
            }
            if (round>=0) times[round] = System.nanoTime()-start;
        }
        Arrays.sort(times);
        System.out.printf(Locale.ROOT,
                "inputs=%d expectedFormats=%d unknownInputs=%d opaqueInputs=%d rows=%d noiseLabels=%d/512 noiseMedianMs=%.1f%n",
                samples.size(),expected,unknown,opaque,rows,invalid,times[4]/1_000_000.0);
        System.out.println("first-note per input "+notes);
        if (args[0].equals("--verify") && (expected!=samples.size() || invalid!=0 || opaque!=3 || rows!=24))
            throw new AssertionError("unexpected decoding");
    }
}
