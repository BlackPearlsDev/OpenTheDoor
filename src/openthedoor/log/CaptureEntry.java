package openthedoor.log;

import openthedoor.detect.PacketTypeDetector;

/** A data read/HTTP exchange component or a lifecycle transition. Producers transfer ownership of snapshots. */
record CaptureEntry(long seq, long connection, long at, TrafficDirection direction, Object source,
                    Object destination, byte[] snapshot, int size, String label) {
    static CaptureEntry lifecycle(long id, boolean open,Object info) {
        return new CaptureEntry(0, id, System.currentTimeMillis(), null, info, null, null, 0, open ? "OPEN" : "CLOSE");
    }

    boolean data() { return direction != null; }
    boolean opening() { return !data() && "OPEN".equals(label); }
    int weight() { return snapshot == null ? 0 : snapshot.length; }
    String kind() { return label != null ? label : "TCP read, hypothesis " + PacketTypeDetector.detectName(snapshot); }
}
