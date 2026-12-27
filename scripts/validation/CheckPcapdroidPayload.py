"""Offline probe of PCAPdroid v2.0.5 payload callbacks vs classic PCAP records.

Input: local app/src/main/jni/core. No APK, device, capture or network required.
"""
import hashlib
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile


def checked(name, digest):
    data = (Path(sys.argv[1]) / name).read_bytes().replace(b'\r\n', b'\n')
    if hashlib.sha256(data).hexdigest() != digest:
        raise SystemExit(f"Unexpected {name} (requires PCAPdroid v2.0.5)")
    return data.decode('utf-8')


def function(source, prefix):
    start = source.index(prefix)
    return source[start:source.index('\n}', start) + 2] + '\n'


# Only fields used by the six extracted functions. Stub the Android, network,
# PCAPNG, CRC and UI services. Compare before the TCP transport.
shim = r'''
#include <cassert>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>

#ifndef _WIN32
#include <arpa/inet.h>
#include <sys/time.h>
#else
struct timeval { unsigned tv_sec, tv_usec; };
#define htons _byteswap_ushort
#define htonl _byteswap_ulong
#endif
using u_int = unsigned;
using u_char = unsigned char;
#define min(a,b) ((a)<(b)?(a):(b))
#define dump_packet_pcapng(...) false
#define stop_pcap_dump(...) abort()
#define log_w(...) abort()
#define pcap_check_export(...)
#define pd_notify_connection_update(...)
#define get_appname_by_uid(...)
#define crc32(...) 0

enum { ETH_P_IP=0x800, ETH_P_IPV6=0x86dd, PCAPNG_DUMP=1,
       CONN_UPDATE_STATS=1, CONN_UPDATE_PAYLOAD=2 };
struct ethhdr { char addr[12]; uint16_t h_proto; };
struct pcapdroid_t;
struct pcap_dumper_t { int snaplen, format; bool dump_extensions; pcapdroid_t *pd; };
struct pd_conn_t {
    int uid, sent_pkts, rcvd_pkts, sent_bytes, rcvd_bytes, payload_length, update_type;
    bool has_payload[2], has_decrypted_data, payload_truncated, proxied, payload_chunks;
    struct { unsigned ifidx; } pcap;
};
struct zdtun_pkt_t { int len, l7_len; char *buf, *l7; struct { int ipver; } tuple; };
struct plain_data_item_t { bool is_tx; uint64_t ms; uint32_t stream_id; char *data; int data_length; };
struct pkt_context_t {
    zdtun_pkt_t *pkt;
    pd_conn_t *data;
    struct { unsigned n_items; plain_data_item_t *items; } *plain_data;
    bool is_tx;
    int64_t file_offset;
    uint64_t ms;
    timeval tv;
};
struct pcapdroid_t {
    int payload_mode, payload_bytes_since_heap_check;
    bool vpn_capture;
    struct { bool enabled; } tls_decryption;
    struct { int max_pkts_per_flow; pcap_dumper_t *dumper; } pcap_dump;
    struct { int sent_pkts, sent_bytes, rcvd_pkts, rcvd_bytes, ipv6_sent_bytes, ipv6_rcvd_bytes;
             bool new_stats; } capture_stats;
    struct {
        bool (*dump_payload_chunk)(pcapdroid_t*,pd_conn_t*,bool,uint64_t,uint32_t,const char*,int,int64_t);
        void (*check_available_heap)(pcapdroid_t*);
        void (*clear_payload_chunks)(pcapdroid_t*,const pkt_context_t*);
    } cb;
};

struct Result {
    alignas(8) int8_t bytes[8192];
    size_t size;
    int chunks, internal, exported;
};
static Result *out;
static int8_t *alloc_dump_buffer(pcap_dumper_t*, size_t count) {
    assert(count <= sizeof(out->bytes) - out->size);
    out->size += count;
    return out->bytes + out->size - count;
}
static bool chunk(pcapdroid_t*,pd_conn_t*,bool,uint64_t,uint32_t,const char*,int size,int64_t) {
    out->chunks++;
    out->internal += size;
    return true;
}
'''

probe = r'''
static Result run(int mode) {
    Result result{};
    out = &result;
    pcapdroid_t pd{};
    pd.vpn_capture = true;
    pd.payload_mode = mode;
    pd.cb.dump_payload_chunk = chunk;
    pcap_dumper_t dump{VPN_BUFFER_SIZE, 0, true, &pd};
    pd.pcap_dump.dumper = &dump;
    pd_conn_t conn{};
    conn.uid = -1;
    zdtun_pkt_t pkt{};
    pkt.tuple.ipver = 4;
    pkt_context_t ctx{};
    ctx.data = &conn;
    ctx.pkt = &pkt;
    ctx.file_offset = -1;
    char ip[1064]{};
    ip[0] = 0x45;
    pkt.buf = ip;
    pkt.l7 = ip + 40;
    for (int i = 0; i < 4; ++i) {
        ctx.is_tx = i % 2 == 0;
        pkt.l7_len = i < 2 ? 1024 : 257;
        pkt.len = 40 + pkt.l7_len;
        for (int j = 0; j < pkt.l7_len; ++j) pkt.l7[j] = (char)(i+j);
        const size_t start = out->size;
        process_payload(&pd, &ctx);
        pd_account_stats(&pd, &ctx);
        pcap_rec_t rec{};
        memcpy(&rec, out->bytes + start, sizeof rec);
        assert(out->size == start + sizeof rec + rec.incl_len);
        assert(rec.incl_len == rec.orig_len && rec.incl_len >= pkt.len + 14 + 32);
        assert(!memcmp(out->bytes + start + sizeof rec + 14, ip, pkt.len));
        out->exported += pkt.l7_len;
    }
    printf("mode=%d chunks=%d internal=%d exported_payload=%d records_bytes=%zu\n",
           mode, out->chunks, out->internal, out->exported, out->size);
    return result;
}
int main() {
    static_assert(sizeof(ethhdr)==14 && sizeof(pcapdroid_trailer_t)==32, "layout");
    auto a = run(PAYLOAD_MODE_MINIMAL);
    auto b = run(PAYLOAD_MODE_FULL);
    assert(a.chunks == 2 && a.internal == 1024);
    assert(b.chunks == 4 && b.internal == 2562);
    assert(a.exported == 2562 && b.exported == 2562);
    assert(a.size == b.size && !memcmp(a.bytes,b.bytes,a.size));
    puts("PASS: identical classic PCAP records (CRC and name stubbed)");
}
'''


if __name__ == '__main__':
    if len(sys.argv) != 2:
        raise SystemExit('Pass PCAPdroid v2.0.5 app/src/main/jni/core directory')
    core = checked('pcapdroid.c', 'dfbe40a42282dbe32067193489b50a80cdca1d3994a601fe392c272323f98707')
    dump = checked('pcap_dump.c', '0fc792a3cb8724e76042df1b39a8943178e170dc8a63f93c17210016e27a4a05')
    const = checked('pcapdroid.h', '90bce5a8cea8493b416d8036727ba607144ab4bfe9809a357f21a6728e8114f3')
    layout = checked('pcap_dump.h', '3b4adfa001cda38c852c5fbdfaff5218e9889c2b14355a3ba615e655e3560def')
    source = shim
    for start, end in [(38, 42), (65, 69)]:
        source += '\n'.join(const.splitlines()[start-1:end]) + '\n'
    for start, end in [(27, 27), (72, 77), (173, 178)]:
        source += '\n'.join(layout.splitlines()[start-1:end]).replace('__attribute__((packed))', '') + '\n'
    for prefix in ['static bool dump_packet_pcap(', 'bool pcap_dump_packet(']:
        source += function(dump, prefix)
    for prefix in ['static bool dump_payload(', 'static void process_payload(',
                   'void pd_dump_packet(', 'void pd_account_stats(']:
        source += function(core, prefix)
    with tempfile.TemporaryDirectory() as work:
        (Path(work) / 'probe.cpp').write_text(source + probe, encoding='utf-8')
        compiler = (['cl', '/nologo', '/EHsc', '/std:c++17', '/utf-8', 'probe.cpp'] if shutil.which('cl')
                    else ['c++', '-std=c++17', '-o', 'probe.exe', 'probe.cpp'])
        subprocess.run(compiler, cwd=work, check=True)
        subprocess.run([str(Path(work) / 'probe.exe')], cwd=work, check=True)
