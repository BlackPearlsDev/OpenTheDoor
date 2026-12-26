package openthedoor.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HexDumpTest {
    @Test
    void preservesOffsetsPaddingAndTruncationForBinaryPreviews() {
        byte[] data = {0, 0x7e, (byte) 0x8c, (byte) 0xff, 65};
        String expected = "0000  00 7E 8C FF " + "   ".repeat(12) + " | .~.." + " ".repeat(12)
                + "\n... truncated 1 bytes\n";
        assertEquals(expected, HexDump.pretty(data, 4));
    }
}
