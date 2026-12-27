import static openthedoor.lab.Protocol.*;

import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import openthedoor.lab.LabCodec;
import openthedoor.lab.ProfileJson;

/** Offline. Warmed sequential body decoder with independent literal test vectors. */
public final class CodecBench {
    private static final Runtime VM = Runtime.getRuntime();
    private static final HexFormat HEX = HexFormat.of();

    public static void main(String[] args) {
        Locale.setDefault(Locale.ROOT);
        Field point = new Field("point", "STRUCT", -1, -1, "BE", "", "", 2,
                "", "", "", "", "", 0, Map.of(), "", List.of(Field.of("x", "INT16"), Field.of("y", "UINT8")));
        run("simple", List.of(Field.of("kind", "UINT8"), Field.of("id", "UINT16")), "090123",
                new String[]{"kind", "id"}, new String[]{"9", "291"}, new int[]{0, 1}, new int[]{1, 2});
        run("nested", List.of(point, Field.of("label", "UTF8")), "fffe010001ffc3a9",
                new String[]{"point[0].x", "point[0].y", "point[1].x", "point[1].y", "label"},
                new String[]{"-2", "1", "1", "255", "é"}, new int[]{0, 2, 3, 5, 6}, new int[]{2, 1, 2, 1, 2});
    }

    private static void run(String name, List<Field> fields, String literal, String[] paths, String[] values,
                            int[] offsets, int[] lengths) {
        Profile profile = new Profile(FORMAT, UUID.randomUUID().toString(), name, "", "bench", 1, "ANY",
                Framing.single(), List.of(new Message(name, "", "BOTH", fields)), List.of());
        byte[] body = HEX.parseHex(literal);
        String json = ProfileJson.write(profile);
        long start = System.nanoTime();
        for (int i = 0; i < 1000; i++) {
            if (!ProfileJson.parse(json).equals(profile)) throw new AssertionError("JSON");
        }
        System.out.printf("%s parse+validate+equality count=1000 ms=%.3f%n", name, (System.nanoTime() - start) / 1e6);
        for (int n : new int[]{-10000, 1000, 10000, 100000, 1000000}) {
            long peak = 0, unexplained = 0, errors = 0;
            start = System.nanoTime();
            for (int i = 0; i < Math.abs(n); i++) {
                Decoded d = LabCodec.decode(profile, "", "A", body, () -> false);
                unexplained += d.remaining();
                if (!d.status().equals("SUCCESS") || !d.message().equals(name) || d.fields().size() != values.length
                        || d.consumed() != body.length || !d.issues().isEmpty()) errors++;
                for (int j = 0; j < d.fields().size(); j++) {
                    Value v = d.fields().get(j);
                    if (v.offset() != offsets[j] || v.length() != lengths[j] || !v.path().equals(paths[j])
                            || !v.value().equals(values[j]) || !v.issue().isEmpty()) errors++;
                }
                if ((i & 255) == 0) peak = Math.max(peak, VM.totalMemory() - VM.freeMemory());
            }
            double seconds = (System.nanoTime() - start) / 1e9;
            if (n > 0) System.out.printf("%s n=%d ms=%.3f perSecond=%.1f sampledHeap=%d errors=%d remaining=%d%n",
                    name, n, seconds * 1000, n / seconds, peak, errors, unexplained);
            if (errors != 0 || unexplained != 0 || !HEX.formatHex(body).equals(literal)) throw new AssertionError(name);
        }
    }
}
