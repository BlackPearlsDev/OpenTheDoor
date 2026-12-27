import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.zip.GZIPOutputStream;
import openthedoor.lab.LabFraming;
import openthedoor.lab.LabPipeline;

import static java.nio.charset.StandardCharsets.UTF_8;
import static openthedoor.lab.Protocol.*;

/** Deterministic local checks. CSV rows emitted only after all assertions for that workload. */
public final class LabBench {
    static final Runtime runtime = Runtime.getRuntime();
    static final AtomicLong peak = new AtomicLong();
    static void sample() { peak.accumulateAndGet(runtime.totalMemory() - runtime.freeMemory(), Math::max); }
    static void require(boolean valid) { if (!valid) throw new AssertionError(); }
    static Step step(String kind) { return new Step(kind,0,-1,""); }

    static void run(String name, int count, long bytes, Runnable work) {
        peak.set(0);
        sample();
        long start = System.nanoTime();
        work.run();
        double seconds = (System.nanoTime() - start) * 1e-9;
        sample();
        System.out.printf(Locale.ROOT,"%s,%d,%d,%.3f,%.2f,%.2f,%d,0,0,PASS%n",
                name,count,bytes,seconds*1000,count/seconds,bytes/1048576.0/seconds,peak.get());
    }

    static void stream() throws Exception {
        var rule = new Framing("LENGTH",0,0,2,"BE",0,false,1,1048576,"");
        int count = 1_000_000;
        byte[] all = new byte[128 * 8000];
        new Random(40008).nextBytes(all);
        for (int p = 0; p < all.length; p += 128) {
            all[p] = 0;
            all[p + 1] = 126;
        }
        byte[][] blocks = {Arrays.copyOf(all,129), Arrays.copyOfRange(all,129,70181),
                Arrays.copyOfRange(all,70181,all.length)};
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        byte[] expected = sha.digest(all);
        run("stream_fragmented",count,128L*count,() -> {
            int[] n = new int[1];
            var stream = new LabFraming.Cursor(rule, part -> {
                require(part.offset() == 128*n[0] && part.length() == 128
                        && part.bodyOffset() == part.offset() + 2 && part.bodyLength() == 126
                        && part.status().equals("SUCCESS"));
                n[0]++;
            }, () -> false);
            int position = 0;
            for (int i = 0; i < count/8000; i++) {
                for (byte[] bytes : blocks) {
                    stream.accept(position,bytes,false);
                    position += bytes.length;
                }
            }
            require(stream.finish().equals("SUCCESS") && stream.consumed() == position && n[0] == count);
            for (byte[] bytes : blocks) sha.update(bytes);
            require(Arrays.equals(expected, sha.digest()));
        });
        var calls = new AtomicInteger();
        long start = System.nanoTime();
        try {
            LabFraming.split(rule,all,() -> calls.incrementAndGet() == 8);
            throw new AssertionError();
        } catch (CancellationException expectedCancel) {
            require(calls.get() == 8);
            System.err.printf(Locale.ROOT,"cancel_check=%d elapsed_ms=%.3f PASS%n",
                    calls.get(),(System.nanoTime()-start)*1e-6);
        }
    }

    static void pipeline() throws Exception {
        byte[] json = "{\"level\":17,\"name\":\"Véga\",\"numbers\":[1,2,3],\"ready\":true}".getBytes(UTF_8);
        var encoded = new ByteArrayOutputStream();
        try (var stream = new GZIPOutputStream(encoded)) { stream.write(json); }
        var zipped = encoded.toByteArray();
        byte[] base64 = Base64.getEncoder().encode(zipped);
        byte[] envelope = new byte[base64.length + 2];
        System.arraycopy(base64,0,envelope,2,base64.length);
        for (var steps : List.of(List.of(step("GZIP")),
                List.of(new Step("RANGE",2,-1,""),step("BASE64"),step("GZIP"),step("UTF8"),step("JSON")))) {
            boolean single = steps.size() == 1;
            byte[] source = single ? zipped : envelope;
            byte[] original = source.clone();
            Runnable work = () -> {
                var out = LabPipeline.run(steps,source,() -> false);
                require(out.status().equals("SUCCESS") && out.stages().size() == steps.size()
                        && Arrays.equals(json,out.bytes()) && Arrays.equals(original,source));
            };
            for (int i = 0; i < 2000; i++) work.run();
            int count = single ? 100000 : 10000;
            run(single ? "gzip" : "range_base64_gzip_utf8_json",count,(long)count*source.length,() -> {
                for (int i = 0; i < count; i++) work.run();
            });
        }
    }

    public static void main(String[] args) throws Exception {
        try (var stats = Executors.newSingleThreadScheduledExecutor()) {
            stats.scheduleAtFixedRate(LabBench::sample,0,2,TimeUnit.MILLISECONDS);
            try {
                System.out.println("case,count,input_bytes,elapsed_ms,items_per_s,MiB_per_s,sampled_peak_heap,errors,unexplained,check");
                stream();
                pipeline();
            } finally { stats.shutdownNow(); }
        }
    }
}
