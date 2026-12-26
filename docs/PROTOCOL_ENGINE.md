# Protocol evidence · Phase 00.1

A static string, a plausible encoding, a read observed by a listener and a verified application exchange are different facts. PacketTypeDetector returns a single hypothesis per read. A frame may span reads and one read may contain multiple frames. No automatic reassembly, decoder confidence score or stream decryption is present.

| Input | Evidence used | Decoding | Listener / test server | Built-in client |
| --- | --- | --- | --- | --- |
| TCP | Raw bytes, direction, volume | Bounded HEX and ASCII preview with explicit capture | Receive and optional proxy | None |
| HTTP/1.x | Request or status line | Netty HTTP codec and aggregator | Plain HTTP/1.1 file responses | None |
| TLS | Complete record length and plausible handshake type | None | None | None |
| WebSocket | HTTP line with Upgrade, Connection and key or accept header | No frames | None | None |
| MQTT | Candidate CONNECT, remaining length, protocol name, version and flag check | None | None | None |
| AMF | Restricted versioned envelope, zero headers, one sized message | None | None | None |
| GZIP / ZLIB | Plausible header and minimum length | No inflation of network payloads | None | None |
| JSON, XML, XMLSocket, text | Delimiters, null termination, printable ratio | No grammar validation | TCP reception only | None |
| Length prefixes | 16 or 32 bit big-endian size matches this read | No stream framing | TCP reception only | None |
| Other | Empty, binary or text fallback | Unknown structure | TCP reception only | None |

Heuristics are experimental. A plausible TLS record says nothing about certificate acceptance or handshake success. Some valid fragmented data will remain unknown. HTTP bodies are counted separately from headers. HTTP binary logs contain reconstructed metadata followed by the body. Request headers and URI are deliberately excluded.

Protocol Lab, UDP, HTTPS, WSS, HTTP/2, gRPC and reusable decoder profiles are future work. See the [test strategy](TEST_STRATEGY.md).
