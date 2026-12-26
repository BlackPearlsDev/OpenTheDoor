# Protocol evidence · Phase 00.3

## Static analysis

The `signals` component reads each input once and never resolves a hostname, opens a socket, executes imported code or modifies the input. Raw evidence refers to byte offsets within the named file or decompressed archive entry. The root is `@`. An offset of `-1` denotes an unavailable position. Structured values may be stored in a string pool, so the recorded byte span identifies the source field or reference. Protocol text markers use the span of their containing text or structured field.

The scanner reads 32 KiB at a time with eight bytes of lookahead. It keeps an 8,192-character window with 2,112 characters of overlap. A literal can cross multiple reads. Individual values are limited to 2,048 UTF-16 code units. ASCII, validated UTF-8, UTF-16LE and UTF-16BE are supported. A BOM establishes wide character order. Without a BOM the scanner looks for alternating zero bytes and printable characters. Non-Latin prefixes and unaligned data next to zero padding can remain ambiguous. Invalid sequences end a run. A NUL terminator is recorded separately from its byte length.

Only the first sample of a repeated raw string per source, value and encoding is retained. Endpoint observations keep distinct source offsets, with one role per normalized address. Reaching the string cap leaves endpoint and protocol detection active within the global evidence budgets. Cancellation is checked between reads. Sensitive-looking runs may be omitted. URL credentials, query strings, fragments and matrix parameters are dropped from endpoint values. Some token paths are masked. Filenames, previews and arbitrary free text can still contain private information.

## Address evidence and roles

[Java URI](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/net/URI.html) validates explicit HTTP(S), WS(S), TCP, UDP, MQTT(S), gRPC(S), AMQP(S), RTMP(S), FTP(S) and SFTP addresses. Bare candidates include IPv4, IPv6, localhost, bracketed IPv6 with a port and domains with a curated set of suffixes. Ports must be explicitly attached and in the range 1–65535. A port does not determine the transport. Relative API candidates use route markers such as `/api/`, `/graphql/` or `/v2/`. Package prefixes, filenames and version fields are filtered. A filename such as `ABC.app` can still resemble a domain. Unfamiliar suffixes, Unicode hostnames and arbitrary application routes can be missed.

An `ENDPOINT` fact marked `CONFIRMED` identifies an observed address literal. Its automatic role is always `LIKELY`, `POSSIBLE` or `UNKNOWN`. The classifier considers host labels and route components, known suffixes, configuration paths, field names, relevant library or namespace evidence in the same source, and independent source paths. Repetition in one file does not establish independent corroboration. A shared file with a library cannot prove that the library called that address.

After classification, the analyzer isolates ambiguous bare literals up to seven characters long found only without context in opaque binaries. A bare local shorthand or a domain with no other cue receives LOW and UNKNOWN under `SHORT_LITERAL`. The summary exposes the hidden count with a checkbox. Evidence and Endpoints keep those records. The deterministic [noise benchmark](ANALYSIS_BENCHMARKS.md) illustrates this tradeoff.

The separate `EndpointRules` catalogue can be supplemented by up to 50 workspace rules, one per line. Each line contains a 2–80 character ASCII literal, an equals sign and a category code, for example `example.test=API`. Allowed punctuation in the literal is `.`, `/`, `_` and `-`. The first case-insensitive substring match in the normalized address takes priority. Rules contain no executable expressions. Confidence labels are heuristic ranks. A single role cue is usually low, two cues medium and three or more high. Private or loopback ranges and explicit workspace rules receive strong priority. Unknown roles remain low. No rank estimates the probability of a successful exchange.

## Protocol and technology hints

`ProtocolHints` uses a fixed case-insensitive vocabulary of keywords, library names and class names. It recognizes TCP, UDP, HTTP, TLS, WebSocket, MQTT, AMF, gRPC, JSON, XML, Protocol Buffers, MessagePack, BSON, CBOR, GZIP, ZLIB, DEFLATE, LZ4 and Zstandard. An ambiguous socket namespace can produce both TCP and UDP hypotheses. A keyword alone is `POSSIBLE`. Library or URI markers may be `LIKELY`. Neither establishes actual network use. JSON and XML delimiter patterns are provisional.

Header hints follow [GZIP](https://www.rfc-editor.org/rfc/rfc1952.html), [ZLIB](https://www.rfc-editor.org/rfc/rfc1950.html), [LZ4 frame](https://github.com/lz4/lz4/blob/dev/doc/lz4_Frame_format.md) and [Zstandard](https://www.rfc-editor.org/rfc/rfc8878.html) signatures. A wrapper can suggest DEFLATE. Header checks do not validate a complete stream or decompress a payload. Short prefixes and coincidental magic bytes can be ambiguous. Protocol Lab remains future work.

`SignalsTest` uses generated fixtures for one-byte reads, mixed encodings, fragmented and malformed data, duplicate samples, ambiguous references, role rules, interrupted scans and a virtual 256 MiB zero-filled input followed by a UTF-16LE address.

## Listener evidence · Phase 00.1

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
