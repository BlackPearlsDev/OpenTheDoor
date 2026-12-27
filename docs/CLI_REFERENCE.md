# Command-line reference · 3.0.0-dev.9

## Servers

Use a private terminal, an existing local workspace, the project UUID and an explicit acknowledgement. Close the desktop before opening the same workspace. The demo installs the fictitious Orbite protocol with nine cases. The CLI uses the same compiler, test service, server runtime and private exporter as the desktop. CLI exports include the full suite. Use the desktop for a subset.

```text
--inspect <root> <project> server-demo --private
--inspect <root> <project> server-list --private
--inspect <root> <project> server-validate <server> <version> --private
--inspect <root> <project> server-test <server> <version> --private
--inspect <root> <project> server-export <server> <version> <JSON|ZIP|MD|JAVA> <new-file> --private
--inspect <root> <project> server-import <file.json-or-zip> --private
--inspect <root> <project> server-run <server> <version> <seconds> --private
```

Read the test JSON `status` and individual results. A successful command only confirms that reporting succeeded. Only `server-run` starts listeners, on 127.0.0.1 for 1 to 3 600 seconds. Use the desktop for HTTPS and WSS with an explicit test certificate. No passwords in command arguments. No raw recording or persistent variable restore on the CLI. Keep JSON, Markdown, archives and Java exports private. Use `codex` for a separate review package.

## Protocol Lab

Use the same workspace and project UUID as for inspection. Replace placeholders, keep the desktop closed and use a private terminal. These commands do not start a listener. The demo creates two revisions. A comparison always saves a new private report. Use 0 for no comparison.

```text
--inspect <root> <project> lab-demo --private
--inspect <root> <project> profiles --private
--inspect <root> <project> lab-add <profile> <range> DEVELOPMENT --private
--inspect <root> <project> lab-apply <profile> 2 <range> --private
--inspect <root> <project> lab-test <profile> 2 1 --private
--inspect <root> <project> lab-export <profile> 2 <new.json> --private
--inspect <root> <project> lab-import <profile.json-or-zip> --private
```

Other cohorts are VALIDATION, INCOMPATIBLE and COUNTEREXAMPLE. An import always creates a new local identity. Profile exports may contain private values. For redacted sharing use the existing codex command, now [V8](CODEX_V8.md).

## Client hints and inspection

Close the desktop before opening the same workspace. Use an existing local workspace and project UUID. These commands do not start a client or a capture. Commands with `--private` may print hosts, original bytes, notes or decoded content. Shell history may contain patterns and arguments. Only use them on a private terminal.

```text
OpenTheDoor-cli.exe --inspect plan <local-file> --private
OpenTheDoor-cli.exe --inspect <workspace> <project-id> demo
OpenTheDoor-cli.exe --inspect <workspace> <project-id> list
OpenTheDoor-cli.exe --inspect <workspace> <project-id> follow <source> <flow> --private
OpenTheDoor-cli.exe --inspect <workspace> <project-id> search <source> <flow> <P|A|B> <kind> <expression> --private
OpenTheDoor-cli.exe --inspect <workspace> <project-id> bytes <range> --private
OpenTheDoor-cli.exe --inspect <workspace> <project-id> read <range> --private
OpenTheDoor-cli.exe --inspect <workspace> <project-id> decode <range> <format> --private
OpenTheDoor-cli.exe --inspect <workspace> <project-id> inflate <range> <format> --private
OpenTheDoor-cli.exe --inspect <workspace> <project-id> framing <range> <kind> <width> <hex> --private
OpenTheDoor-cli.exe --inspect <workspace> <project-id> compare <range> <range> <POSITION|ALIGN> --private
OpenTheDoor-cli.exe --inspect <workspace> <project-id> comparisons --private
OpenTheDoor-cli.exe --inspect <workspace> <project-id> annotate <range> <kind> <description> --private
OpenTheDoor-cli.exe --inspect <workspace> <project-id> notes --private
OpenTheDoor-cli.exe --inspect <workspace> <project-id> group <name> --private
OpenTheDoor-cli.exe --inspect <workspace> <project-id> groups --private
OpenTheDoor-cli.exe --inspect <workspace> <project-id> add <group-id> <range> --private
OpenTheDoor-cli.exe --inspect <workspace> <project-id> members <group-id> <list|stats> --private
OpenTheDoor-cli.exe --inspect <workspace> <project-id> codex <new.zip>
OpenTheDoor-cli.exe --inspect <workspace> <project-id> raw <range> <new.bin> --raw
```

`plan` reports up to 500 static hints, their total and an initial method. PASSIVE indicates targeted observation, LOCAL a local test listener, ANDROID a device capture import and VERIFY insufficient evidence. No automatic DNS lookup is performed. `demo` writes an 18-frame practice capture and prints its source. `list` prints up to 1,000 sources and counts.

Use `C/<capture-id>` or `L/<listener-session-uuid>` as the source. Append `/P/<sequence>/<offset>/<length>` for a frame or event and `/A/<flow>/<offset>/<length>` or `/B/<flow>/<offset>/<length>` for the forward or reverse reconstructed stream. All range offsets start at zero. Length is at most 1 MiB. Example for the demo, append `/A/1/0/250` and use `decode` with `HTTP`. Use `/A/13/2/3` and `/A/13/7/3` with `compare`. `follow` returns both summaries and the first 100 intervals per direction. Stop recording before following.

For `search`, flow 0 with P searches all events in one source. A and B require a positive flow. Select TEXT, HEX, BASE64, BITS, REGEX or a numeric kind such as UINT16_LE. Results include private context and stop at 500 hits. For `framing` use FIXED with a positive width or DELIMITER with a hex delimiter. For U16_BE, U16_LE, U32_BE, U32_LE and VARINT pass `1 00` for unused parameters. Supported annotation kinds are RANGE, PACKET, MESSAGE, FLOW, FIELD, DIFFERENCE, FRAMING and STRUCTURE.

See the [decoder limits](DECODER_CAPABILITIES.md) and [workflow](PACKET_INSPECTOR.md). Reconstruction, expert detection, annotation and comparison save project metadata. The separate BIN export only writes a new file. Codex V8 omits raw data.

## Capture and discovery

Use `OpenTheDoor-cli.exe` in the extracted Windows application directory or `java -jar target/OpenTheDoor.jar` with `target/lib` beside the JAR. Close the desktop before opening the same workspace. Use an existing local workspace and the project UUID from its directory under `projects`. Opening an older workspace uses the [same migration and backup procedure](DISCOVERY_MIGRATION.md) as the desktop.

```text
OpenTheDoor-cli.exe --capture interfaces
OpenTheDoor-cli.exe --capture <workspace> <project-id> demo
OpenTheDoor-cli.exe --capture <workspace> <project-id> history
OpenTheDoor-cli.exe --capture <workspace> <project-id> import <path> [--copy]
OpenTheDoor-cli.exe --capture <workspace> <project-id> correlate <id>
OpenTheDoor-cli.exe --capture <workspace> <project-id> view <id> <table> [offset] --private
OpenTheDoor-cli.exe --capture <workspace> <project-id> resume <id>
OpenTheDoor-cli.exe --capture <workspace> <project-id> export <id> <format> <path> [--raw]
OpenTheDoor-cli.exe --capture <workspace> <project-id> live <device> "<targeted filter>" <seconds> --authorized
```

### Offline workflow

The optional `view` command prints up to 100 local records as JSON from packets, flows, destinations, dns, tls, processes, protocols, interfaces, correlations, names, errors or map. Offset starts at zero. It can expose names, addresses and annotations. Keep the output private. It never prints frame bodies. Use `correlate` to refresh links after scanning a client.

1. Use `demo` to store ten synthetic Ethernet frames in the selected project. No driver or network access is needed. The command prints a numeric capture ID.
2. Use `history` for the latest 500 captures, including the copy and resume flags. It omits paths, filters, addresses and packet contents.
3. Use `import` for a local PCAP or PCAPNG file you have permission to examine. The default retains metadata and a reference to the source file. Keep the original in place for later byte access. Pass `--copy` to store the packet bytes in the private project. Either mode may store sensitive metadata.
4. If `resumable=true`, use `resume <id>` after a cancellation, interruption or recoverable failure. The original source must pass a fingerprint check. A live session is never resumed automatically.
5. Use `export` with a new file in an existing local directory. JSON, CSV and Markdown use per-export address and domain aliases. Review reports before sharing. PCAP and PCAPNG require `--raw` and available packet data. Raw captures can include credentials, names and other private data. A referenced source must still match its fingerprint.

| Format argument | File suffix | Required switch |
| --- | --- | --- |
| `json`, `csv`, `markdown` | `.json`, `.csv`, `.md` | None |
| `pcap`, `pcapng` | `.pcap`, `.pcapng` | `--raw` |

### Authorized local capture

`interfaces` reads local inventory without opening a capture. It shows Npcap status, interface type, availability, loopback and virtual flags. Each available device has a local `nic-…` selector derived from the native ID. The selector can remain stable across runs. Keep it private. There is no default adapter. Missing or ambiguous selectors fail.

Use `live` only for communications you are authorized to observe. It requires a device, a quoted targeted filter, a duration of 1–86,400 seconds and explicit `--authorized`. For example, on a loopback adapter with your own local TCP test service, use the filter `"tcp and host 127.0.0.1 and port 17883"`. The filter allows numeric hosts and conjunctions with `and`. A port requires TCP or UDP. A transport alone, empty filter, hostname or disjunction is rejected. Shell history may retain command arguments.

The CLI uses a 65,535-byte snapshot limit, a 256 MiB volume limit and metadata storage. Process attribution and raw recording are disabled for CLI live capture. Ctrl+C requests a stop and drains accepted writes. Forced termination can still interrupt work. Check `history` afterwards.

### Accounting and exit status

The final line separates provider counters (`observed`, `dropped`) from application counters. `UNKNOWN` means the provider supplied no value. `delivered` counts frames delivered to the application, `accepted` those admitted and `stored` those committed. `bytes` counts captured bytes even when only metadata is kept. Inspect `rejected`, `incomplete`, `pending`, `truncated`, `pressure` and `warnings` separately. Inspect the [decoder limits](DECODERS_00_6.md) before treating protocol hints as evidence.

A complete job or the requested live duration (`state=LIMIT issue=DURATION`) exits successfully when there are no reported losses or truncations. A partial job, volume limit, failed command or reported loss returns nonzero. History remains available for committed rows.

## Managed project listeners

Close the desktop first. Run `OpenTheDoor-cli.exe --network <workspace> <project-id>` to list configuration IDs, transports and requested ports without listening. Use the project UUID from its directory under projects. Opening an older workspace follows the same verified migration procedure as the desktop. Add one or more listed IDs to start those local listeners. This CLI command accepts loopback only, records metadata only and prompts for each PKCS#12 password on an interactive console. No password argument is supported. Enter or end of input stops all and flushes accepted writes. Check the printed status and session counters. Historical properties workflows remain separate.

In the extracted Windows application directory use `OpenTheDoor-cli.exe`. The source-build equivalent is `java -jar target/OpenTheDoor.jar` with target/lib beside the JAR.

```text
OpenTheDoor-cli.exe --version
OpenTheDoor-cli.exe --help
OpenTheDoor-cli.exe --doctor [port]
OpenTheDoor-cli.exe --cli [config.properties [host [port]]]
OpenTheDoor-cli.exe config.properties [host [port]]
OpenTheDoor.exe --ui [config.properties]
OpenTheDoor.exe --desktop
```

No arguments opens JavaFX. The classic editor also accepts `--legacy-ui`. The doctor briefly binds and releases a loopback TCP port, default 8080. A missing optional tool is informational. A busy port, unreadable explicit configuration, invalid setting, scan error or bind failure returns nonzero. Stop CLI listeners with Ctrl+C. The classic editor controls its own child process. A forced stop can interrupt writes.

`--cli` without a file uses config.properties in the working directory if present, otherwise private TCP defaults. Passing a missing file explicitly is an error. Arguments override host and port in memory. Paths are relative to the process working directory. Java properties syntax applies. Use forward slashes or escaped backslashes in Windows paths. Unknown keys survive classic saves. Comments and ordering can change.

| Property | Default | Meaning |
| --- | --- | --- |
| mode | auto | auto, tcp, listen, tcp-listen receive TCP. http or http-listen serve local files. proxy or tcp-proxy forward TCP. apk or apk-scan analyze. ui or desktop open Swing for compatibility. |
| host / port | 127.0.0.1 / 8080 | Bind address and port, 1–65535. An explicit wildcard allows remote clients. |
| targetHost / targetPort | empty / 80 | Authorized test destination for proxy mode. Must be distinct from the listener. |
| mockDir | mocks | Dedicated public fixtures only. / maps to index.json. Unknown route 404. |
| defaultHttpStatus | 200 | Response for a found file, 200–599. |
| defaultHttpContentType | application/json with UTF-8 | Fallback MIME type. Recognized extensions override it. |
| savePackets / logDir | false / logs | Opt-in binary and text records plus summary.md per session. Can contain secrets. |
| maxPrintableBytes | 4096 | Preview length 0–65536. Does not limit binary records. |
| apkPath | game.apk | Local client file or supported archive. The historical property name remains valid. |
| scanOutput | reports/apk-scan-report.md | UTF-8 summary. Choose .md, .markdown or .txt, separate from input and config. |

Example scan profile

```properties
mode=apk-scan
apkPath=sample.zip
scanOutput=reports/sample.md
```

Example HTTP profile

```properties
mode=http-listen
host=127.0.0.1
port=8080
mockDir=mocks
savePackets=false
```

Example proxy profile for a synthetic local test server that you control on port 9090

```properties
mode=tcp-proxy
host=127.0.0.1
port=8080
targetHost=127.0.0.1
targetPort=9090
savePackets=false
```

JavaFX, `--network` and `--capture` use the persistent project workspace. The classic `--cli` and Swing paths retain the independent console and optional recording directory. A console line confirms output to the stream only. When the writer is saturated, check warnings and the final incomplete or rejected count. No automatic pruning is performed.

The CLI uses the offline analyzer with the default profile and a compatibility Markdown summary. It can include host names and paths. Review before sharing. The JavaFX expert panel controls desktop analysis limits and rules. There is no CLI switch for them yet. The [protocol matrix](PROTOCOL_ENGINE.md) lists the evidence available in each mode.
