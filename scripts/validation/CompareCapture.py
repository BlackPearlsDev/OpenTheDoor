"""Independent check of DiscoveryBench's generated ten-frame example only.

Run with dpkt 1.9.8 and the directory produced by DiscoveryBench.java.
Alternatively, --live-lab checks only a closed synthetic DiscoveryLiveBench directory.
"""
import csv
import hashlib
import io
import ipaddress
import struct
import sys
from pathlib import Path

import dpkt


def require(condition, context):
    if not condition:
        raise ValueError(context)


def fixture(path):
    with path.open("rb") as stream:
        data = stream.read(65537)
    require(0 < len(data) <= 65536, f"{path.name} outside fixture size limit")
    return data


def frames(path, ng):
    data = fixture(path)
    stream = io.BytesIO(data)
    reader = (dpkt.pcapng.Reader if ng else dpkt.pcap.Reader)(stream)
    require(reader.datalink() == dpkt.pcap.DLT_EN10MB and reader.snaplen == 65535,
            f"{path.name} expected Ethernet, snaplen 65535")
    offset = stream.tell()
    rows = []
    for timestamp, raw in reader:
        # The public iterator drops original lengths and makes timestamps floats.
        # Decode the per-packet header too, for the exact exported little-endian fixture.
        record = data[offset:stream.tell()]
        if ng:
            hdr = dpkt.pcapng.EnhancedPacketBlockLE(record)
            require(hdr.type == dpkt.pcapng.PCAPNG_BT_EPB and hdr.iface_id == 0,
                    "Expected EPB on interface 0")
            original = hdr.pkt_len
            micros = (hdr.ts_high << 32) + hdr.ts_low
        else:
            hdr = dpkt.pcap.LEPktHdr(record)
            original = hdr.len
            micros = hdr.tv_sec * 1_000_000 + hdr.tv_usec
        require(round(timestamp * 1_000_000) == micros, "Timestamp scale")
        require(hdr.caplen == original == len(raw), "Expected complete packet")
        rows.append((micros, original, raw))
        offset = stream.tell()
    require(len(rows) == 10 and offset == len(data), f"{path.name} packet count or trailing bytes")
    print(f"{path.name} bytes={len(data)} sha256={hashlib.sha256(data).hexdigest()}")
    return rows


def compare(path, expected):
    with io.StringIO(fixture(path).decode("utf-8"), newline="") as stream:
        reader = csv.DictReader(stream, delimiter="\t", quoting=csv.QUOTE_NONE)
        require(reader.fieldnames == list(expected[0]), f"{path.name} column mismatch")
        actual = list(reader)
    require(len(actual) == len(expected), f"{path.name} unexpected row count")
    for number, (a, e) in enumerate(zip(actual, expected), start=1):
        require(None not in a, f"{path.name} extra fields at row {number}")
        for key, value in e.items():
            require(a[key] == str(value), f"{path.name} row {number} {key} mismatch")
    print(f"{path.name} rows={len(actual)} fields={len(actual) * len(expected[0])} differences=0")


def observations(rows):
    packets, dns, requests, flows, fins, http = [], [], {}, {}, {}, []
    for seq, (micros, original, raw) in enumerate(rows, start=1):
        require(micros == 1_700_000_000_000_000 + 25_000 * (seq - 1), "Fixture time")
        now = micros // 1000
        eth = dpkt.ethernet.Ethernet(raw)
        ip = eth.data
        require(eth.type == dpkt.ethernet.ETH_TYPE_IP and isinstance(ip, dpkt.ip.IP), "IPv4")
        seg = ip.data
        require(isinstance(seg, (dpkt.udp.UDP, dpkt.tcp.TCP)), "Expected UDP or TCP")
        require(dpkt.in_cksum(raw[14:14 + ip.hl * 4]) == 0, "IPv4 checksum")
        # Exclude Ethernet padding. Check captured bytes before any reserialization.
        transport = raw[14 + ip.hl * 4:14 + ip.len]
        pseudo = struct.pack("!4s4sBBH", ip.src, ip.dst, 0, ip.p, len(transport))
        require(dpkt.in_cksum(pseudo + transport) == 0, "Transport checksum")
        kind = "UDP" if isinstance(seg, dpkt.udp.UDP) else "TCP"
        src, dst = str(ipaddress.ip_address(ip.src)), str(ipaddress.ip_address(ip.dst))
        a, b = (src, seg.sport), (dst, seg.dport)
        key = (kind, min(a, b), max(a, b))
        if key not in flows:
            flows[key] = dict(flow=seq, source=src, sport=seg.sport, destination=dst, dport=seg.dport,
                              transport=kind, application="", domain="", first=now, last=now,
                              duration=0, packets=0, sent=0, received=0, state=kind, iface="0/0")
            fins[key] = set()
        flow = flows[key]
        fid = flow["flow"]
        flow["last"] = now
        flow["duration"] = now - flow["first"]
        flow["packets"] += 1
        flow["sent" if a == (flow["source"], flow["sport"]) else "received"] += len(raw)

        app = ""
        if kind == "UDP":
            msg = dpkt.dns.DNS(seg.data)
            app = "DNS"
            if not msg.qr:
                requests[key, msg.id] = seq
            request = requests[key, msg.id] if msg.qr else ""
            for rr in msg.qd + msg.an:
                require(rr.type == dpkt.dns.DNS_A and rr.cls == dpkt.dns.DNS_IN, "Expected A/IN")
                answer = isinstance(rr, dpkt.dns.DNS.RR)
                value = str(ipaddress.ip_address(rr.rdata)) if answer else ""
                ttl = rr.ttl if answer else ""
                dns.append(dict(seq=seq, time=now, domain=rr.name, type="A", value=value, ttl=ttl,
                                response=msg.qr, rcode=msg.rcode, request=request, flow=fid))
        else:
            if seg.flags & dpkt.tcp.TH_FIN:
                fins[key].add(a)
                if len(fins[key]) == 2:
                    flow["state"] = "BOTH_FIN"
            if seg.data:
                app = "HTTP"
                if seg.data.startswith(b"HTTP/"):
                    message = dpkt.http.Response(seg.data)
                    http.append((message.version, message.status))
                else:
                    message = dpkt.http.Request(seg.data)
                    flow["domain"] = message.headers["host"]
                    http.append((message.version, message.method, message.uri, flow["domain"]))
        if app:
            flow["application"] = app
        packets.append(dict(seq=seq, time=now, iface="0/0", link=1, network="IPv4", transport=kind,
                            source=src, sport=seg.sport, destination=dst, dport=seg.dport, length=len(raw),
                            original=original, application=app, state="VALID", flow=fid, vlan="", part=1, issue=""))
    require(len(flows) == 2 and len(dns) == 3 and dns[2]["value"] == "198.51.100.42"
            and dns[2]["ttl"] == 120 and dns[2]["request"] == 1, "DNS/flow oracle")
    require(http == [("1.1", "GET", "/", "api.game.example"), ("1.1", "204")], "HTTP oracle")
    return packets, dns, list(flows.values())


def live_lab(directory, total=2200):
    """Read only the closed, generated UDP benchmark project. No network access."""
    import sqlite3
    from contextlib import closing

    home = directory.resolve(strict=True)
    require(home.name.startswith("otd-live-lab-") and home.name[13:].isdigit(),
            "Use the temporary lab created by DiscoveryLiveBench")
    files = list((home / "projects").glob("*/project.sqlite"))
    require(len(files) == 1 and files[0].resolve(strict=True).is_relative_to(home), "Expected one lab project")
    require(not files[0].with_name("project.sqlite-wal").exists(), "Close benchmark first")
    with closing(sqlite3.connect(files[0].as_uri() + "?mode=ro&immutable=1", uri=True)) as db:
        db.execute("PRAGMA query_only=ON")
        db.execute("PRAGMA trusted_schema=OFF")
        db.row_factory = sqlite3.Row
        capture, = db.execute("SELECT source,format,state,stored,filter FROM captures")
        require(tuple(capture)[:4] == ("LIVE", "NPCAP", "COMPLETE", total), "Expected complete lab")
        link, = db.execute("SELECT link,resolution FROM capture_interfaces")
        require(tuple(link) == (dpkt.pcap.DLT_NULL, 6), "Expected loopback microseconds")
        flow, = db.execute("SELECT src,sport,dst,dport,transport,packets,sent,received,first,last FROM capture_flows")
        sport, dport = flow["sport"], flow["dport"]
        require(capture["filter"] == "udp and src host 127.0.0.1 and dst host 127.0.0.1"
                f" and src port {sport} and dst port {dport}", "Unexpected filter")
        require(tuple(flow)[:8] == ("127.0.0.1", sport, "127.0.0.1", dport, "UDP", total, 160 * total, 0), "UDP flow")
        count = 0
        for row in db.execute("""SELECT seq,ticks,at,size,original,network,transport,src,sport,dst,dport,body
                                 FROM capture_packets ORDER BY seq"""):
            count += 1
            require(count == row["seq"] and row["ticks"] // 1000 == row["at"], "Timestamp scale/sequence")
            if count == 1:
                require(row["at"] == flow["first"], "Flow start")
            require(row["size"] == row["original"] == len(row["body"]) == 160, "Frame length")
            loop = dpkt.loopback.Loopback(row["body"])
            ip = loop.data
            require(loop.family == 2 and isinstance(ip, dpkt.ip.IP) and isinstance(ip.data, dpkt.udp.UDP),
                    "Expected IPv4/UDP")
            wire = ("IPv4", "UDP", str(ipaddress.ip_address(ip.src)), ip.data.sport,
                    str(ipaddress.ip_address(ip.dst)), ip.data.dport)
            require(wire == tuple(row)[5:11] == ("IPv4", "UDP", "127.0.0.1", sport, "127.0.0.1", dport),
                    "Packet tuple")
            index = count - 1
            expected = struct.pack("!4sI", b"OTD6", index) + bytes((index + n) % 256 for n in range(8, 128))
            require(ip.data.data == expected, "Payload")
        require(count == total and row["at"] == flow["last"], "Flow end/count")
        print(f"PASS lab DLT_NULL IPv4/UDP frames={count} bytes={count * 160} fields_and_payload_differences=0")


def main(directory):
    require(dpkt.__version__ == "1.9.8", "Expected dpkt 1.9.8")
    print(f"Python={sys.version.split()[0]} dpkt={dpkt.__version__}")
    classic = frames(directory / "demo.pcap", False)
    ng = frames(directory / "demo.pcapng", True)
    require(classic == ng, "PCAP/PCAPNG timestamp, length or bytes differ")
    print(f"identical frames={len(ng)} bytes={sum(len(frame[2]) for frame in ng)}")
    packets, dns, flows = observations(classic)
    compare(directory / "packets.tsv", packets)
    compare(directory / "dns.tsv", dns)
    compare(directory / "flows.tsv", flows)
    print("DNS A api.game.example -> 198.51.100.42 TTL 120, HTTP/1.1 GET / -> 204")
    for f in flows:
        print(f'{f["transport"]} frames={f["packets"]} sent={f["sent"]} received={f["received"]} '
              f'duration_ms={f["duration"]} state={f["state"]}')
    print("PASS")


if __name__ == "__main__":
    if len(sys.argv) == 3 and sys.argv[1] in ("--live-lab", "--extended-lab"):
        require(dpkt.__version__ == "1.9.8", "Expected dpkt 1.9.8")
        live_lab(Path(sys.argv[2]), 24000 if sys.argv[1] == "--extended-lab" else 2200)
    elif len(sys.argv) == 2:
        main(Path(sys.argv[1]))
    else:
        sys.exit("Usage: python CompareCapture.py <DiscoveryBench directory> | --live-lab <test_dir>")
