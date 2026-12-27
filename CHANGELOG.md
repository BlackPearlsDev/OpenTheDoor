# Changelog

## 3.0.0-dev.9.5 · 2026-12-27 · Phase 00.9.5

- Investigated [two real Android recordings](docs/REAL_WORLD_CAPTURE_INVESTIGATION.md). Added private receipt, attribution, rejection and persistence counters in schema 12 with explanations in Diagnostics.
- Added matching APK labels and limited, medium-confidence socket evidence for a verified Android UID on older devices. The game filter never assigns ownership by itself.
- Separated TCP reconstruction from page boundaries and unrelated rejections. Distinguished display limits from missing bytes. Existing length probes can suggest boundaries when both directions independently agree.
- Show a zero-byte TCP diagnostic for an opening SYN followed by a matching reset, including repeated attempts, without treating it as an application message.
- Added an independent trailer audit and [owner-assisted device procedure](scripts/android-lab/REAL95.md). Real two-app attribution remains unverified. [Delivery](docs/DELIVERY_00_9_5.md).

## 3.0.0-dev.9.4 · 2026-12-27 · Phase 00.9.4

- Added local [identity evidence](docs/APPLICATION_IDENTITY.md) to schema 11, PCAPdroid extensions, optional Windows process labels, remote peers and device-relative directions.
- Kept the single workspace. Added page history, display freeze, search, ownership and format filters, syntax highlighting, optional raw view and voluntary test log comparison.
- Added bounded binary readers, LZ4, structural HTTP/2 and QUIC checks and conservative length framing. See [coverage](docs/SUPPORTED_DECODERS.md).
- Added per-application aliases and reconstruction metrics to simple export v2. Only explicit confirmation adds selected rendered values. Codex V8 remains unchanged.
- See [validation and remaining Android checks](docs/DELIVERY_00_9_4.md). Plugin work stays paused.

## 3.0.0-dev.9.3 · 2026-12-27 · Phase 00.9.3

- Replaced the default seven-step workflow with one message list, content panel and plain console. Kept the guided tour, sidebar and expert tools.
- Added read-only, bounded automatic analysis of saved events and streams, validated profile matching, private session history and a filtered local Codex export.
- Added explicit Android release-page fallback, repeat-scope checks and Windows and Nox lab journeys. Per-app validation remains open for this build.

## 3.0.0-dev.9.2 · 2026-12-27 · Phase 00.9.2

- Android preparation checks the actual device, game version and capture component. It offers confirmed single-APK installation and the official provider page. PCAP and PCAPNG imports are secondary.
- Added a local PCAPdroid TCP receiver through a temporary ADB reverse mapping, a connection test, live progress, diagnostics, packet inspection and per-project retention choices. Windows endpoint observation remains separate from application filtering.
- Added generated lab APKs, a standalone local lab window and repeatable [validation checks](docs/ANDROID_CAPTURE_VALIDATION.md). Nox transport passed. The owner still needs to approve and validate a real game capture. Phase 00.10 remains paused.

## 3.0.0-dev.9.1 · 2026-12-27 · Phase 00.9.1

- Simple mode opens with a game file drop area. A seven-step guide resumes per project and uses the existing scanner, listeners, discovery and inspector.
- The planner explains the evidence, local or passive scope, limitations, Android import and manual alternatives. Starting, recording message bytes and revealing bytes are separate decisions.
- All thirteen sections have French and English beginner views. The optional Nova walkthrough uses an actual loopback message and leads to the lab and a server draft.
- Added visual comparisons and repeatable [journey tests](docs/USABILITY_TESTS.md). Database schema 10 and Codex V8 are unchanged. Plugin work is on hold.

## 3.0.0-dev.9 · 2026-12-27 · Phase 00.9

- Added the bilingual Servers workspace, guided creation, graph editor, immutable versions, typed variables and session states.
- Added deterministic simulation, stepping, assertions, local monitoring, nine templates including Orbite and explicit loopback execution on six transports.
- Added filtered Codex V8 sharing with 75 entries and schema 10 migration with verified backup. Private exchange supports JSON, ZIP, Markdown and a Java 21 laboratory project.
- Preserved Protocol Lab profiles as pinned snapshots. Existing observations never become executable replies automatically.

## 3.0.0-dev.8 · 2026-12-27 · Phase 00.8

- Added visual protocol design, framing suggestions, bounded declarative codecs, synthetic generation, the Orbite offline demo and bilingual test tools.
- Added revision comparisons, holdout and counterexample handling, private sample links, sequence views, profile associations and CLI access.
- Added verified schema 9 migration, private profile interchange and 63-entry Codex V7 sharing. Existing projects and original observations stay separate from derived results.
- See [release evidence](docs/DELIVERY_00_8.md) and [decoder limits](docs/SUPPORTED_DECODERS.md).

## 3.0.0-dev.7 · 2026-12-27 · Phase 00.7

- Added guided EXE and APK observation, packet inspection, directional TCP reconstruction and an offline practice capture.
- Added bounded binary search, comparison, structured decoding, compression and framing tools. Annotations, groups and saved comparisons link to original sources.
- Added schema 8 with verified migration, Codex V6, private range export, bilingual layout preferences and scanner cancellation fixes.
- See [measurements, controls and limitations](docs/DELIVERY_00_7.md).

## 3.0.0-dev.6 · 2026-12-26 · Phase 00.6

- Added Network Discovery, streaming PCAP and PCAPNG, optional targeted Npcap capture, CLI and Android diagnostics.
- Added DNS, visible TLS metadata, flow grouping, process hints, a map, static evidence links and Codex V5.
- Added verified schema 7 migration, cancellation and resumption, separate loss counters and progress while saving.
- See [measurements and limitations](docs/DELIVERY_00_6.md).

## 3.0.0-dev.5 · 2026-12-26 · Phase 00.5

- Added the network monitor, managed local listeners, test client and doctor for TCP, UDP, HTTP/1.1, HTTPS, WS and WSS. TLS uses per-environment PKCS#12 identities.
- Added live and saved event views, peer metrics, bounded protocol detection, an echo demonstration, HTTP mock rules, explicit investigation links and filtered Codex V4 exports.
- Added schema 6 with verified pre-migration backups. Kept historical listeners, proxy, CLI and session formats. See [validation](docs/DELIVERY_00_5.md).

## 3.0.0-dev.4 · 2026-12-26 · Phase 00.4

- Added bounded Android table and alias resolution, Mono signatures and attributes, selected IL2CPP 24 and 112 layouts, typed endpoint signatures and reviewable binary fragments.
- Added an optional local AAPT2 cross-check, structural coverage, guided summary, evidence navigation and privacy-filtered Codex V3 reports.
- Schema 5 records the source module and version. The app verifies a private pre-upgrade backup before migrating an existing project. Older versions require their own prior backup.
- Added a reproducible [validation corpus](docs/CLIENT_VALIDATION_CORPUS.md), [accuracy study](docs/ANALYZER_ACCURACY.md) and [paired SQLite measurements](docs/SQLITE_PERFORMANCE_INVESTIGATION.md).

## 3.0.0-dev.3 · 2026-12-26 · Phase 00.3

- Added an offline artifact tree, per-file digests, bounded previews and structural readers for selected Android, Java, native, managed and Unity layouts.
- Added Unicode streaming evidence, address and protocol hypotheses, expert settings, a project-local analysis cache and a comparator.
- Added persisted pins, evidence and session links, revision history, search, privacy-filtered multi-format reports and Codex review archive V2.
- Migrated project databases to schema 4. Earlier reports remain readable. Preserve a private backup before upgrading. Older builds cannot read schema 4.
- Added synthetic analyzer workloads, regression checks and bilingual desktop workflows. See the [delivery evidence](docs/DELIVERY_00_3.md).

## 3.0.0-dev.2 · 2026-12-26 · Phase 00.2

- Added local projects, per-folder resume, referenced client files, hash verification, report history, notes, migration, backups and recovery.
- Added SQLite-backed session and endpoint browsers, annotations, comparison, paged event queries, explicit raw export and a local summary ZIP for Codex.
- Replaced one-task-per-event logging with a bounded writer, grouped transactions, TCP read pressure, verified counters and a draining shutdown. Desktop raw recording resets on stop.
- Updated the dashboard, bilingual guidance, live status and portable tests. Retained CLI and classic logging. See the [benchmark report](docs/CAPTURE_BENCHMARKS.md).

## 3.0.0-dev.1 · 2026-12-26 · Phase 00.1

- Added a bilingual JavaFX desktop, local diagnostics, theme preferences, synthetic example, searchable evidence table and live listener counters.
- Added shared services, JDK 21 Maven wrapper build, JUnit, Windows CI and an executable portable image with its own runtime.
- Expanded ZIP-family scanning to nested archives, UTF-16 ASCII-compatible strings, WS/WSS, bare domains, first source and SHA-256. Added explicit budgets, safe output and cancellation.
- Replaced game-specific ranking rules, single-byte protocol guesses, synchronous raw logging and HTTP binary text conversion. Removed seven superseded Java classes omitted by the historical builds.
- Kept the classic English editor under `--ui` and the established CLI modes. The active development JAR now lives under target with its sibling lib folder.
- Changed defaults to loopback and no raw recording. Unknown routes return 404. Unsafe report targets and invalid settings fail early. Classic raw recording can still include sensitive payloads.

See [audit](docs/AUDIT_00_1.md) for before-and-after evidence and [delivery](docs/DELIVERY_00_1.md) for outstanding work.
