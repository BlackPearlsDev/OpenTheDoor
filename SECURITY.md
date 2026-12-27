# Security and privacy

## Android attribution · 00.9.5

Reserve a dedicated authorized test profile. The requested VPN allowlist alone cannot guarantee exclusivity. An unowned packet can be retained. OpenTheDoor excludes frames with verified foreign UIDs before queuing them. Only category counts are saved about those exclusions. On Android API 28 and below the selected UID is checked on-device against connected socket tables during observation. The short-lived sample has no standalone disk history. The inferred identity remains private in the project. See [retention](docs/CAPTURE_PRIVACY.md) and [actual failures](docs/REAL_WORLD_CAPTURE_INVESTIGATION.md).

## Local identity and selected messages · 00.9.4

Treat recorded device labels, UID, PID, application versions and instance identifiers as private. Raw PCAP frames can include PCAPdroid extensions. A file claim or provider label cannot authenticate a program. Keep the device trusted and the capture scope narrow. Simple export v2 excludes rendered values by default. A second confirmation can include selected readable text in PRIVATE_MESSAGES.json. Review it for credentials and personal information before sharing. User-supplied test logs stay local and are never copied into the project.

## Simple workspace · 00.9.3

Recording consent permits local automatic analysis of the retained source. Previews and the local simple export use restricted values. The detail masker is heuristic and can miss secrets. The user can explicitly allow local sensitive viewing and copy the displayed value. Protect the clipboard, screen, private session history and original captures. The active retry scope stays in memory. An analysis result or history entry alone never authorizes a new network source. See [privacy](docs/CAPTURE_PRIVACY.md).

## Android · 00.9.2

Use a trusted, isolated device and a trusted local ADB daemon. On Windows x64, the loopback connection must belong to the process holding the local ADB service port. This does not authenticate every app inside the emulator. No API key, automatic permission grant, DNS change, TLS decryption, root request or third-party binary is bundled. Only the user's explicit installation confirmation allows streaming a local APK to an installer session. The original digest and uploaded bytes are checked. Do not approve an untrusted file. The store action asks before opening an external page on Android.

A temporary reverse mapping is removed only if it still matches both ports. The service stop request is limited to the observed service record. A disconnected device, delayed approval or another running capture may require a manual check in Android. The standard provider can have its own history and rules. Review [privacy](docs/CAPTURE_PRIVACY.md) and [setup](docs/ANDROID_LIVE_CAPTURE.md). Local SQLite holds the package and a potentially identifiable serial digest. Neither is included in filtered Codex exports. The 00.9.2 review of 34 public Maven coordinates returned no OSV records. It did not assess the installed emulator, Android apps or all native components.

## Guided observation · 00.9.1

The current project stores a private bookmark and up to 24 short test outcomes. It can reference a local file, an analysis and one saved source. Restoring a bookmark does not execute a client, read the original file, repeat an external tool approval, start a service or opt in to raw bytes. The private bookmark is excluded from investigation history and Codex V8. Keep project databases and backups private.

The [planner](docs/INVESTIGATION_PLANNER.md) never resolves a server name. A port-based scope may include traffic from other programs. Start only with permission for the displayed scope. The former Android count is now complemented by device and application checks when preparing a game. The tutorial labels its independent TCP session and transmits synthetic data only on this computer.

OpenTheDoor is for authorized local tests, preservation and interoperability. Use synthetic data wherever possible. Never automate the bypass of identity checks, TLS protections, purchase controls or anti-cheat. No feature changes the system trust store, firewall, hosts file or global network configuration.

The [Protocol Lab](docs/PROTOCOL_LAB.md) trusts neither imported profiles nor synthetic archives. Keep private JSON, ZIP, CSV, Markdown, generated BIN, backups and the shared local library private. Profile metadata and constants may themselves identify a service. Review [V8](docs/CODEX_V8.md) separately. It is the redacted sharing format. No decryption, code execution or network operation is part of the decoder. A local validation result never authorizes replay.

The dev.8 dependency review returned no matching OSV record for the 34 queried Maven coordinates, including JNA. All 22 runtime JARs matched the dev.7 build. This is a point-in-time check and does not cover all native components or newly reported issues.

The optional live source uses a local driver and a targeted filter after confirmation. A raw export or private backup can contain personal data. Display masking has no effect on existing records. Review [capture privacy](docs/CAPTURE_PRIVACY.md) and [native integration](docs/NPCAP_INTEGRATION.md). No driver ships with the portable image.

## Managed local listeners

Only start services on authorized interfaces. A private address or wildcard can expose data and test replies to other devices. The built-in client uses one running local listener generation with redirects and proxies disabled. HTTP metadata retains selected field names and counts. Keep configured mock responses, local peer metadata and certificate paths private. Never put keys in a mock folder. Test certificates are local, unique and password protected. Public DER export contains no private key. See [TLS](docs/TLS_CONFIGURATION.md). The optional diagnostic uses an already running ADB daemon on loopback for device inventory only. It never issues a device command.

## Default protections and limits

- JavaFX starts idle, uses 127.0.0.1 by default and records metadata by default. Raw bytes require explicit selection for the current run. The classic editor and CLI honor explicit settings, including wildcard interfaces and raw recording. Older configurations require review.
- Keep the mock directory dedicated to public test files. Requests cannot select an absolute path or a parent component. Real paths are checked against the trusted root. Avoid links and concurrent untrusted filesystem writers. Missing paths return 404. Request and mock file limits are 10 MiB each. Quick start HTTP uses plaintext and a 30-second read timeout. Managed servers use configurable timeouts. Review the [transport limits](docs/TRANSPORT_ADAPTERS.md).
- The scanner reads entries as streams without extracting or executing them. It checks paths, end records, size, depth and entry limits. ZIP validation covers the supported subset. It does not attest to the safety or authenticity of the client. SHA-256 identifies content.
- Static analysis reads client data locally. Stored strings, previews, field values, investigation notes and manual labels can include secrets. Protect the entire SQLite project and its backups. Build 00.4 never runs imported code. XML processing disables DTD and external entity resolution. Regex search uses the bounded [RE2/J](https://github.com/google/re2j) 1.9 engine. See the [reader budgets](docs/ANALYZER_ARCHITECTURE.md).
- Use the [inspector](docs/PACKET_INSPECTOR.md) on authorized evidence only. Rendered bytes, decoded bodies, the clipboard, notes, derived scratch files, CLI history and private BIN exports can contain secrets. A shared port may include traffic outside a game. Validate the complete filter before capture. Keep referenced captures under your control. Missing or changed inputs must never be replaced silently.
- Review reports and the Codex V8 archive use controlled labels, measurements, aliases and file hashes. Hashes can identify known files. The string CSV requires a separate explicit choice to include values. The exported archive is local. Review it before sharing.
- Legacy summaries omit URL credentials, queries and fragments. Some common token path patterns are redacted. Filenames, paths, literal values and hosts can still identify people or services. Review before sharing. The scanner writes regular Markdown or text reports. No automatic upload.
- When explicitly enabled, raw recording may contain credentials, private messages, addresses and binary secrets. HTTP request dumps omit the URI and request headers. Bodies remain byte-for-byte, including any secrets. Provide a private log directory with appropriate permissions and delete unneeded sessions.
- The writer bounds queued and in-flight work to 8,192 ordinary entries and 32 MiB of snapshots, plus 256 reserved lifecycle slots. TCP readers slow down at the high watermark. Rejections and incomplete writes are reported separately. A broken storage device may also prevent the final status update. Check interrupted sessions after restart. The compatibility file output has no quota.
- SQLite project files, backups and exports are local and unencrypted. Keep a private local workspace and restore only trusted backups. A default Codex archive excludes free text, client files, private identifiers and payloads. Review the remaining numeric data for indirect identification. Session byte exports are opt-in. The full private backup includes all recorded bytes.
- Neither archives nor projects load plugins. The desktop has no remote control plane, TLS interception or automatic proxy configuration.

## Local SDK trust boundary

Only the built-in adapter may invoke AAPT2. Use a trusted SDK and trusted APK. Discovery reads package metadata and computes a local digest. This detects a change after approval. It cannot certify the origin of a binary, its associated DLLs or its behavior. The process runs under the current Windows user with no OS sandbox. The offline analysis does not download tools, install packages or contact discovered hosts. See [process limits](docs/EXTERNAL_ANALYZERS.md).

Schema 7 creates a sensitive private SQLite snapshot under backups before changing an existing project. It includes local observations, user notes and retained traffic. Protect it like the original. It is never added to Codex V4. Validation APKs, Unity builds, SDKs and real-client databases are kept under the ignored out directory.

## Dependency review · 2026-12-26

| Component | Version and scope | License review |
| --- | --- | --- |
| Temurin | 21.0.13.1+2 Windows x64, bundled jlink runtime | OpenJDK legal directory and release metadata included |
| JavaFX | 21.0.13.1, base, graphics, controls and swing | GPLv2 with Classpath Exception and third-party notices |
| Netty | 4.1.142.Final, resolved transport and codec modules | Apache 2.0 and upstream notices |
| SQLite JDBC | 3.55.0.0, [Xerial](https://github.com/xerial/sqlite-jdbc/releases) | Apache 2.0 and bundled Zentus notice |
| Gson and Error Prone annotations | [Gson](https://github.com/google/gson/releases) 2.15.0 and annotations 2.50.0 | Apache 2.0 |
| JUnit Jupiter | 6.1.3, tests only | EPL 2.0. API Guardian, JSpecify and OpenTest4J are test dependencies under Apache 2.0. |
| Maven and wrapper | 3.10.3 and 3.4.0, build only | Apache 2.0. Wrapper distribution checksums are pinned. |

The historical Netty 4.1.68.Final JAR includes modules affected by published advisories, including [GHSA-pvjx-v7vp-62vq](https://github.com/netty/netty/security/advisories/GHSA-pvjx-v7vp-62vq). The new build excludes that JAR. The module-specific OSV query for old netty-codec-http returned 21 records. The equivalent aggregate netty-all name was insufficient for the check.

A targeted [OSV](https://osv.dev/) batch query by Maven coordinate returned no matching records for the 33 current coordinates checked, including 16 runtime and nine test components, Maven, wrapper and six declared Maven plugins. This does not certify absence of vulnerabilities. Native components, transitive plugin dependencies, the complete JDK and CI actions were outside this query. Recheck advisories and [Netty support dates](https://github.com/netty/netty/security) before each release. Plan an upgrade before 4.1 support ends on 1 July 2027. See also [Netty releases](https://netty.io/downloads.html) and the [OpenJFX October update](https://gluonhq.com/news/2026-10-20-oct-2026-critical-patch-update/).

Upstream notices are under distribution/licenses, including the [RE2/J notice](distribution/licenses/re2j-1.9.txt). Check source availability obligations and signing before public distribution. This build is unsigned and local.

## Reporting

Send a minimal synthetic example privately to the maintainer using an available private channel. Include the version and observed impact. Never attach credentials, proprietary clients, raw sessions or real customer traffic to public issues.

## Local scenarios

Treat imported JSON and synthetic inputs as private, untrusted data. The graph language has no shell, arbitrary code, SQL, file path or outbound request action. Only a user-selected fixture can contribute file bytes to a reply. Runtime selection is bound to the embedded profile revision. Start explicitly on 127.0.0.1 and stop after the experiment. No client is launched or redirected. HTTPS and WSS require a test identity and normal client trust. Never place real credentials in literals, fixtures, logs or exports. The private Java ZIP includes executable code, so review its provenance before building. Use [V8](docs/CODEX_V8.md) for filtered reviews. See [limits](docs/SCENARIO_ENGINE.md) and [local files](docs/SERVER_EXPORTER.md).

The dev.9 OSV check covered 34 Maven coordinates with no matching advisory in the response. This snapshot does not establish safety for all native or future versions.
