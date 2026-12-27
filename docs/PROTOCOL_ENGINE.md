# Protocol evidence · Phase 00.9.3

## Automatic local reading

[AutoDecode](../src/openthedoor/inspection/auto/AutoDecode.java) receives one contiguous window in one direction from [AutoMessages](../src/openthedoor/storage/AutoMessages.java). A TCP read can split one document or contain many. A readable TCP block without a proven boundary is still a fragment. Each derived part refers to an offset and a length in the supplied bytes. For HTTP chunks, WebSocket messages and compressed bodies the span covers the input envelope. Inner text and hex indexes describe derived content. The original source remains available in the inspector.

| Evidence | Display and false-positive limits |
| --- | --- |
| Text | Strict ASCII or UTF-8. UTF-16 uses a byte order mark, an explicit order, or a tentative interpretation of at least four consistent alternating printable ASCII and zero bytes. Such a pattern can also be binary data. |
| JSON and XML | The [inspector](DECODER_CAPABILITIES.md) checks complete objects, arrays and XML documents. The reader can separate adjacent JSON containers. For a NUL-delimited series, every item must validate as XML or JSON and consume its entire range, including the final delimiter. Limit of 32 documents for this series. Malformed structures can fall back to text or binary. |
| HTTP and WebSocket | HTTP/1.x boundaries come from the existing HTTP reader, including chunked transfer. WebSocket server frames require a validated 101 upgrade or explicit frame context. Client frames following a GET also need the peer upgrade. Only the header structure is checked. A control frame inside a fragmented data message remains in its source span. Missing continuations and unsupported extensions leave a fragment. |
| DNS | The [DNS reader](../src/openthedoor/discovery/decode/DomainNames.java) checks each candidate, including individual length-prefixed messages in a TCP direction. An endpoint using port 53 alone proves no DNS content. |
| Compression | GZIP and ZLIB need complete validated input. Raw DEFLATE requires explicit context, such as a matching HTTP Content-Encoding. The compression inspector checks clean termination and rejects surplus data. A signature alone can occur by chance. |
| Protected data | A known encrypted transport remains opaque. A plausible TLS record can occur by chance, especially in a short selection. A three-byte prefix alone is insufficient. No decryption is attempted. |

Per invocation, the source and cumulative expanded bytes are each limited to 1 MiB. There are at most two expansion layers and an overall ratio limit of 128 to 1 per body. The output holds up to 512 parts. Long JSON sequences keep the most recent 510 complete candidates, with space for an omitted prefix and a partial suffix. The inspector's own message, field and depth limits still apply. The private detail view bounds text at 16,384 UTF-16 code units before the omission marker and a hex view at 2,048 input bytes.

[AutoView](../src/openthedoor/inspection/auto/AutoView.java) limits previews to fixed labels, selected common field names and placeholders. Local details mask likely secrets by default. Heuristic redaction can conceal harmless text or miss unfamiliar private fields. The separate display preference only affects local details. Keep private details out of logs and shared exports.

**Verification** · [AutoDecodeTest](../src/test/java/openthedoor/inspection/auto/AutoDecodeTest.java) uses generated inputs. Coverage includes strict duplicate-key rejection, ambiguous HTTP lengths, an incomplete JSON tail, invalid NUL framing, malformed DNS, a TLS prefix, invalid compression checksums, UTF-16, fragmented WebSocket text with an interleaved ping, sensitive detail opt-in, source immutability and a sequence of over 9,000 JSON objects. The tests establish structure recognition on the supplied data. Game-specific meaning remains a separate hypothesis.

## Protocol Lab

The [framing engine](FRAMING_ENGINE.md) proposes boundaries before the [profile decoder](DECODER_ENGINE.md) interprets field values. One TCP read may straddle two frames, omit their boundaries or contain just part of a length prefix. The offline Orbite demo splits a 17-byte sequence into three fragments of 1, 5 and 11 bytes. Two complete messages should be available after contiguous assembly. The incomplete vector 00 08 01 11 cannot yield an eight-byte body. Missing or conflicting bytes must remain visible.

A one-byte unconstrained signed integer and an unsigned integer both accept 07. The automatic result must expose both candidates. Even a unique success can be a false positive, especially with a catch-all byte field. Use [held-out examples](PROTOCOL_VALIDATION.md), explicit direction, discriminating constants and counterexamples before recording any conclusion. The [codec checks](../src/test/java/openthedoor/lab/LabCodecTest.java) exercise complete and partial ties, unsupported competitors, truncated bodies and unknown message variants. A [synthetic encoding](ENCODER_ENGINE.md) tests representation only.

## Passive and offline

The [frame decoders](DECODERS_00_6.md) inspect one captured frame at a time. The [flow tracker](CORRELATION_ENGINE.md) maintains directional observations across frames, without stream reconstruction. The [inspector](PACKET_INSPECTOR.md) can then reconstruct eligible stored TCP flows and submit a bounded selection to the [structured decoders](DECODER_CAPABILITIES.md).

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

Header hints follow [GZIP](https://www.rfc-editor.org/rfc/rfc1952.html), [ZLIB](https://www.rfc-editor.org/rfc/rfc1950.html), [LZ4 frame](https://github.com/lz4/lz4/blob/dev/doc/lz4_Frame_format.md) and [Zstandard](https://www.rfc-editor.org/rfc/rfc8878.html) signatures. A wrapper can suggest DEFLATE. Header checks do not validate a complete stream or decompress a payload. Short prefixes and coincidental magic bytes can be ambiguous. See [Protocol Lab](PROTOCOL_LAB.md) for controlled transformations of selected message bodies.

`SignalsAccuracyTest` checks service signatures, source deduplication, malformed inputs, binary fragments, field boundaries, false negatives and ambiguous roles. `SignalsTest` uses generated fixtures for one-byte reads, mixed encodings, fragmented and malformed data, duplicate samples, ambiguous references, role rules, interrupted scans and a virtual 256 MiB zero-filled input followed by a UTF-16LE address.

## Listener evidence · Phase 00.5

The listener supplies the transport. `ProtocolDetector.detect(byte[])` examines only the bytes of a single event. An HTTPS listener can deliver a JSON body. A raw TCP read can contain half of that body, several messages or a TLS handshake. The detector never reassembles streams, infers the listener type, initiates a connection or changes the input. `PacketTypeDetector` forwards legacy calls to the same detector.

The immutable `Result` contains a `ProtocolGuess` name, a confidence rank, a reason code and a list of alternative format names. None of these fields contains input text. Each V2 event records the primary format, confidence, reason and alternatives. A preview alone cannot establish that the event ended with valid JSON, XML or a complete compressed stream.

| Candidate | Checks on this event | Limits on interpretation |
| --- | --- | --- |
| HTTP | Known request method and target or status line, HTTP/1.0 or 1.1, CRLF terminator, at most 128 syntactically valid fields | The body, request routing and semantics of individual fields are outside this check. |
| WebSocket | HTTP/1.1 GET or 101, Upgrade and Connection tokens, Base64 key or acceptance value of the expected decoded size | HTTP remains an alternative. A missing request version or host reduces confidence. No request/response pairing or frame analysis. |
| TLS handshake | One complete ClientHello or ServerHello inside the first record, matching lengths of handshake and variable fields, bounded extension walk | A candidate never establishes negotiation, trust or certificate acceptance. Split hellos are missed. |
| MQTT | CONNECT fixed header, canonical remaining length, protocol name and level, flag consistency, bounded properties and payload lengths | No interpretation of credentials, property contents or application messages. |
| AMF | Version 0 or 3, zero headers, one message, explicit matching length, selected primitive markers and sizes | Complex objects and streams without an explicit length remain opaque. |
| GZIP / ZLIB | One complete stream, at most 32 KiB of expansion plus one overflow probe. GZIP checks CRC and size. ZLIB uses the inflater checksum. | GZIP requires zero flags. ZLIB expects a 0x78 header without a dictionary. No nested analysis or persistence of the expanded bytes. |
| JSON | Strict Gson token reader, one complete object or array | Bare values such as `true` remain text. Duplicate names are kept in the formatted view. |
| XML / XMLSocket | Single namespace-aware XML document, depth 32, at most 128 attributes per element, XML name limit 256. A trailing NUL suggests XMLSocket. | No DTD, external resources, XInclude or schema loading. A NUL can also indicate ordinary terminated text. |
| Text | Strict UTF-8, optional BOM and one optional trailing NUL. Only tab, CR and LF are accepted as control characters. | Readable bytes can occur by chance. Short samples have lower confidence. |
| Length prefix | Positive 16- or 32-bit big-endian length matching the rest of the read | Weak hint only. Binary remains an alternative. |

`HIGH` reflects strong local evidence such as a parsed document or checked stream. `MEDIUM` covers partial validation such as a coherent envelope. `LOW` marks ambiguity. `UNKNOWN` means insufficient support for a format. Ranks are heuristic and carry no probability of a successful exchange. `EMPTY` and `BINARY` are fallback labels. A one-byte event is always insufficient. An event over 16 KiB returns `LIMIT` immediately. Even a well-formed document may therefore remain unknown. Malformed structures can fall back to text.

### Decoder contract and verification

The internal `ProtocolDetector.Probe` interface accepts one bounded input. A probe returns stable codes without retaining the payload, or returns `null` to let the next probe run. The built-in order is binary envelopes, HTTP headers, then structured or plain text. No external plugins are loaded.

`ProtocolDetector.pretty(byte[])` accepts a complete input of up to 64 KiB on a worker. It returns an empty string on unsupported or invalid input. JSON and XML share the depth limit of 32 and an output budget of 262,144 UTF-16 code units. Indentation, XML declarations and escaping may differ from the source. Use the original bytes for evidence. Formatted text can contain sensitive material and is unsuitable for event metadata.

The offline `PacketTypeDetectorTest` and `ProtocolDetectorTest` suites cover synthetic JVM TLS data, short reads, HTTP upgrades, JSON string validation, blocked XML declarations for entities, MQTT flags, AMF sizes, checksum failures, expansion limits and immutable source bytes. See the [test strategy](TEST_STRATEGY.md). [Reusable profiles](PROTOCOL_DEFINITION_FORMAT.md) run independently of this listener-level detector.

### Scenario evidence and false positives

The [scenario interpreter](SCENARIO_ENGINE.md) exposes the detector label as `${format}` on the unframed body. A plausible label on a TCP read can arise by chance or describe only a fragment. A configured profile still requires one complete envelope and one successful, unambiguous inbound definition before dispatch. In the synthetic Orbite model, `00 01` alone supplies a length without a body. The simulator reports `INCOMPLETE` while a live stream can buffer the prefix until the next read. `ScenarioEngineTest` also supplies two equally valid definitions for the same synthetic frame and checks that no reply is produced. These checks establish behavior on controlled examples only.
