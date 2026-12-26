# Protocol evidence · Phase 00.4

## Static analysis

The `signals` component reads each input once and never resolves a hostname, opens a socket, executes imported code or modifies the input. Raw evidence refers to byte offsets within the named file or decompressed archive entry. The root is `@`. An offset of `-1` denotes an unavailable position. Structured values may be stored in a string pool, so the recorded byte span identifies the source field or reference. Protocol text markers use the span of their containing text or structured field.

The scanner reads 32 KiB at a time with eight bytes of lookahead. It keeps an 8,192-character window with 2,112 characters of overlap. Address recognition carries up to 64 additional code units from the previous window so a field or identifier immediately before a cut remains visible. A literal can cross multiple reads. Individual values are limited to 2,048 UTF-16 code units. ASCII, validated UTF-8, UTF-16LE and UTF-16BE are supported. A BOM establishes wide character order. Without a BOM the scanner looks for alternating zero bytes and printable characters. Non-Latin prefixes and unaligned data next to zero padding can remain ambiguous. Invalid sequences end a run. A NUL terminator is recorded separately from its byte length.

Only the first sample of a repeated raw string per source, value and encoding is retained. Endpoint observations keep distinct source offsets, with one role per normalized address. Reaching the string cap leaves endpoint and protocol detection active within the global evidence budgets. Cancellation is checked between reads. Sensitive-looking runs may be omitted. URL credentials, query strings, fragments and matrix parameters are dropped from endpoint values. Some token paths are masked. Filenames, previews and arbitrary free text can still contain private information.

## Address evidence and roles

[Java URI](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/net/URI.html) validates explicit HTTP(S), WS(S), TCP, UDP, MQTT(S), gRPC(S), AMQP(S), RTMP(S), FTP(S) and SFTP addresses. Bare candidates include IPv4, IPv6, localhost, bracketed IPv6 with a port and domains with a curated set of suffixes. An explicit port has one to five decimal digits and a value in the range 1–65535. IPv4 octets must be decimal and have no leading zeroes, including in an IPv6 tail. A port does not determine the transport. Relative API candidates use route markers such as `/api/`, `/graphql/` or `/v2/`. The scanner tests identifier boundaries around URI schemes and refuses partial matches inside Unicode names, malformed IPv6 brackets and common local paths. File and version fields, including structured assembly versions, provide negative evidence. A filename such as `ABC.app` can still resemble a domain. Unfamiliar suffixes, Unicode hostnames and arbitrary application routes can be missed.

An `ENDPOINT` fact marked `CONFIRMED` identifies an observed address literal. Its automatic role is always `LIKELY`, `POSSIBLE` or `UNKNOWN`. The classifier considers host labels and route components, known suffixes, configuration paths, field names, relevant library or namespace evidence in the same source, and independent source paths. Repetition in one file does not establish independent corroboration. A shared file with a library cannot prove that the library called that address.

### Fragments and uncertain addresses

The dev.3 [noise benchmark](ANALYSIS_BENCHMARKS.md) produced 139 distinct accidental candidates. Invalid UTF-8 bytes and control bytes split a random stream into small printable runs. Some runs have exactly the syntax of a two-label name with a country suffix or a compressed IPv6 literal. Repeated occurrences of the same value count once in the endpoint total.

The dev.4 scanner preserves a doubtful raw match as a `FRAGMENT` fact with status `UNKNOWN`, original offset, length, encoding and source. These observations remain in Evidence within the normal quotas. They have no automatic endpoint role.

| Context | Evidence and limitations |
| --- | --- |
| `BINARY_BOUNDARY` | At least six malformed bytes or disallowed controls in the preceding 48 bytes of a narrow stream. The rule concerns two-label domains, bare compressed IPv6 with only a double colon as separator, and relative routes. A field hint, enclosing quotes, NUL terminator, explicit port or full URI including its derived host preserves the candidate. A genuine unquoted `x.ua` surrounded by damaged bytes can therefore be missing from Endpoints while present in Evidence. |
| `CODE_SYMBOL` | An address-shaped token occurs in a code declaration, a familiar namespace or a function call. An explicit host field can disambiguate a namespace-like name such as `android.com`. |

A separate ranking rule still applies to short bare domains and IP literals in unsupported binaries. A literal of up to seven characters without other evidence may receive `SHORT_LITERAL`, low confidence and unknown status. It remains in both Evidence and Endpoints. The summary can hide these entries. On the original 32 MiB seed 311, the two residual accidental values `b.sg` and `c::` immediately preceded NUL bytes. Both counted as false positives despite their low rank. The inserted URL and its host survived. Neither the six-byte threshold nor this result predicts accuracy on arbitrary files.

### How to interpret an inferred role

The catalogue checks a hostname against an exact DNS label boundary. The first matching family wins. A documentation host such as `docs.unity3d.com` is checked before a service family. Special cases also precede broader third-party domains. Examples include [Unity service authentication](https://docs.unity.com/en-us/services-web-apis/client-auth) for `UNITY`, [Google Play Integrity](https://developer.android.com/google/play/integrity/standard) for `ANDROID_SDK`, [Firebase Crashlytics](https://firebase.google.com/docs/reference/crashlytics/rest) for `CRASH` and [Windows connectivity checks](https://learn.microsoft.com/en-us/troubleshoot/windows-client/networking/internet-explorer-edge-open-connect-corporate-public-network) for `SYSTEM`. These labels indicate a possible service family. They do not prove SDK installation or a working connection.

| Reasons | Interpretation |
| --- | --- |
| `SIGNATURE`, `LOCAL`, `OVERRIDE` | A catalogue suffix, a local address pattern or a workspace rule matched. |
| `HOST`, `ROUTE`, `FIELD` | An exact host or path component or a recognized field suggests a role. A lone `backend` label is weak. A login route takes priority over that label. A `server_url` field can support a backend hypothesis. |
| `STRUCTURE`, `CONFIG_FILE`, `LIBRARY` | Metadata, a configuration file extension or a related library in the same source adds context. A generic string pool key contributes no field hint. Android string resources can supply the field name. |
| `MULTIPLE_SOURCES`, `PORT` | Independent source paths strengthen a role. A port is reported without adding a role or rank. |
| `LITERAL`, `WEAK_CONTEXT` | A bare value or an ambiguous label such as `game`, `play` or `proxy` lacks sufficient role evidence. |

The scanner merges raw and structured observations with the same source path, offset and normalized address before ranking. A separately stored field reference may have a different span and remain a distinct observation.

The separate `EndpointRules` catalogue can be supplemented by up to 50 workspace rules, one per line. Each line contains a 2–80 character ASCII literal, an equals sign and a category code, for example `example.test=API`. Allowed punctuation in the literal is `.`, `/`, `_` and `-`. The first case-insensitive substring match in the normalized address takes priority. Rules contain no executable expressions. Confidence labels are heuristic ranks. A single role cue is usually low, two cues medium and three or more high. Private or loopback ranges and explicit workspace rules receive strong priority. Unknown roles remain low. No rank estimates the probability of a successful exchange.

## Protocol and technology hints

`ProtocolHints` uses a fixed case-insensitive vocabulary of keywords, library names and class names. It recognizes TCP, UDP, HTTP, TLS, WebSocket, MQTT, AMF, gRPC, JSON, XML, Protocol Buffers, MessagePack, BSON, CBOR, GZIP, ZLIB, DEFLATE, LZ4 and Zstandard. An ambiguous socket namespace can produce both TCP and UDP hypotheses. A keyword alone is `POSSIBLE`. Library or URI markers may be `LIKELY`. Neither establishes actual network use. JSON and XML delimiter patterns are provisional.

Header hints follow [GZIP](https://www.rfc-editor.org/rfc/rfc1952.html), [ZLIB](https://www.rfc-editor.org/rfc/rfc1950.html), [LZ4 frame](https://github.com/lz4/lz4/blob/dev/doc/lz4_Frame_format.md) and [Zstandard](https://www.rfc-editor.org/rfc/rfc8878.html) signatures. A wrapper can suggest DEFLATE. Header checks do not validate a complete stream or decompress a payload. Short prefixes and coincidental magic bytes can be ambiguous. Protocol Lab remains future work.

`SignalsAccuracyTest` checks service signatures, source deduplication, malformed inputs, binary fragments, field boundaries, false negatives and ambiguous roles. `SignalsTest` uses generated fixtures for one-byte reads, mixed encodings, fragmented and malformed data, duplicate samples, ambiguous references, role rules, interrupted scans and a virtual 256 MiB zero-filled input followed by a UTF-16LE address.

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
