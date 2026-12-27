"""Independent, read-only audit of a closed classic PCAP Android recording.

Only aggregate counters are emitted. No packet data, endpoints, labels, UID values or file
paths are printed. Sequence checks cover the retained TCP bytes of short conversations.
"""
import argparse
from collections import Counter, defaultdict
from contextlib import closing
from pathlib import Path
import re
import sqlite3
import struct
import zlib


def review(db, package, expected):
    records = db.execute("""
        SELECT c.id,c.delivered,c.accepted,c.rejected,c.stored,c.pressure,c.incomplete,c.truncated
        FROM captures c WHERE source='ANDROID' AND filter=? AND stored=? AND keep_bytes=1
        AND state NOT IN ('ACTIVE','STARTING','SAVING','RUNNING') AND format='PCAP'
        ORDER BY started DESC LIMIT 2""", (package, expected)).fetchall()
    if len(records) != 1:
        raise ValueError("ambiguous")
    key, *numbers = records[0]
    totals = Counter(dict(zip("received accepted rejected stored queue incomplete truncated".split(), numbers)))
    parts = defaultdict(list)
    for packet, original, flow, uid, origin in db.execute("""
        SELECT p.body,p.original,p.flow,a.uid,a.origin FROM capture_packets p
        LEFT JOIN capture_identity a USING(capture,seq)
        JOIN capture_interfaces i USING(capture,section,iface)
        WHERE p.capture=? AND i.link=1 ORDER BY p.seq""", (key,)):
        totals["checked"] += 1
        if not packet or len(packet) != original or len(packet) < 68:
            totals["unavailable"] += 1
            continue
        magic, owner, name = struct.unpack_from(">Ii20s", packet, len(packet)-32)
        crc, = struct.unpack_from("<I", packet, len(packet)-4)
        v6 = packet[14] >> 4 == 6
        if v6:
            size = 40 + int.from_bytes(packet[18:20], "big")
            header, protocol = 40, packet[20]
            address = packet[22:38]
        else:
            size = int.from_bytes(packet[16:18], "big")
            header, protocol = (packet[14] & 15)*4, packet[23]
            address = packet[26:30]
        end = 14 + size
        label, nul, pad = name.partition(b"\0")
        if (magic != 0x01072021 or owner < -1 or crc != zlib.crc32(packet[:-4])
                or any(packet[:12]) or not nul or any(pad)
                or (packet[12:14], packet[14] >> 4) not in [(b"\x08\0", 4), (b"\x86\xdd", 6)]
                or header < 20 or size < header or ((end+3) & ~3) != len(packet)-32
                or any(packet[end:-32])):
            totals["invalid"] += 1
            continue
        totals["verified"] += 1
        totals["uid_minus_one"] += owner == -1
        totals["uid_matches_db"] += owner == uid
        totals["socket_correlation"] += origin == "ANDROID_SOCKET"
        totals["nonempty_label"] += bool(label)
        tcp = 14 + header
        if protocol != 6 or tcp+20 > end or not v6 and int.from_bytes(packet[20:22], "big") & 0x3fff:
            totals["outside_tcp_check"] += 1
            continue
        start = tcp + (packet[tcp+12] >> 4)*4
        if start < tcp+20 or start > end:
            totals["tcp_invalid"] += 1
            continue
        seq = int.from_bytes(packet[tcp+4:tcp+8], "big")
        flags = packet[tcp+13]
        length = end-start
        totals["tcp_empty"] += length == 0
        totals["tcp_payload"] += length
        parts[flow, address].append((seq, length, flags))

    for runs in parts.values():
        # Signed distance around the first sequence, for streams spanning under 2 GiB.
        base = runs[0][0]
        cursor = None
        for seq, size, flags in sorted(((s-base+2**31) % 2**32-2**31, n, f) for s, n, f in runs):
            right = seq + size + bool(flags & 1) + bool(flags & 2)
            if cursor is not None:
                totals["tcp_hole_bytes"] += max(0, seq-cursor)
                totals["tcp_overlap_segments"] += bool(size and seq < cursor)
            cursor = right if cursor is None else max(cursor, right)
    print(" ".join(f"{key}={totals[key]}" for key in sorted(totals)))
    if totals["verified"] != expected or totals["checked"] != expected:
        raise ValueError("review required")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--closed-android", type=Path, required=True)
    parser.add_argument("package")
    parser.add_argument("expected", type=int)
    args = parser.parse_args()
    file = args.closed_android.absolute()
    if (file.name != "project.sqlite" or not file.is_file()
            or any(p.is_symlink() or p.is_junction() for p in (file, *file.parents))
            or any(Path(str(file)+suffix).exists() for suffix in ("-wal", "-journal"))
            or not re.fullmatch(r"[a-zA-Z0-9_.]+", args.package) or not 1 <= args.expected <= 100000):
        raise SystemExit("Use a closed local project and a single known recording.")
    try:
        with closing(sqlite3.connect(file.as_uri()+"?mode=ro&immutable=1", uri=True)) as conn:
            conn.execute("PRAGMA query_only=ON")
            conn.execute("PRAGMA trusted_schema=OFF")
            review(conn, args.package, args.expected)
    except (ValueError, sqlite3.Error, TypeError, OSError):
        raise SystemExit("Review incomplete. Check the recording, source and supported format.") from None
