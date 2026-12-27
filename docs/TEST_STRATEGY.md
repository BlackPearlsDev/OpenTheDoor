# Verification strategy

## Simple workspace · 00.9.3

Use [the acceptance matrix](DELIVERY_00_9_3.md) and [the new scenarios](USABILITY_TESTS.md). Run `scripts/validation/Test-Simple.ps1` with `-Mode windows` and `-Mode english` against the portable application. The loopback client is generated for the test. The dropped PE is never executed. Android simulation uses the generated lab APK. Device and Nox transport checks require the explicit local lab modes. Keep independent pass criteria for device discovery, transport, synthetic packets and live per-app filtering. Do not infer consent from a stored project or a successful device test. The previous scenarios now use the optional tutorial.

## Guided acceptance · 00.9.1

Run [A–H and the Nova example](USABILITY_TESTS.md) against the fresh release classes with JDK 21. Use [the visual audit](UX_BEFORE_AFTER.md) for before and after comparisons. Check the first communication, diagnostic, return to the same event, keyboard and project switch. A functional failure or an unclear primary action blocks the release.

## Phase 00.9

Compare all 428 named dev.8 tests, including private CLI filtering. Verify both themes, bilingual forms, graph editing and explicit start/stop in `WorkspaceTest`. Exercise [test vectors](SCENARIO_TESTING.md), profile pinning, deterministic stepping, rollback, six loopback transports, two simultaneous clients, saturation, [migration](SERVER_MIGRATION.md), private round trips and [V8](CODEX_V8.md). Compile the exported project separately and use an independent process and two clients. See the [benchmark commands](SERVER_BENCHMARKS.md). Use fresh synthetic directories and isolated preferences.

## Phase 00.8

Compare the 363 named dev.7 tests. Exercise [Lab validation](PROTOCOL_VALIDATION.md), closed JSON, round trips, gaps, ambiguous structures, cancellation, versioned outcomes, private interchange, real local clients, V7 filtering and [schema 9](LAB_MIGRATION.md). Run [profile and historical benchmarks](PROTOCOL_BENCHMARKS.md) and the desktop suite with an isolated home. Do not rely on synthetic corpus validation for field semantics.

## Phase 00.7

Compare named tests with the 308 historical tests. Exercise both directions, conflicting overlap, wrapping, gaps, byte provenance, cancellation, limits, privacy, schema 8 and reopening. Include all desktop workflows. Use the [reconstruction benches](RECONSTRUCTION_BENCHMARKS.md), [restart campaign](SCANNER_RESTART_00_7.md) and [delivery gates](DELIVERY_00_7.md). Native acceptance is opt-in and restricted to owned loopback ports.

## Phase 00.6

Run the full JDK 21 suite with the desktop enabled. Compare named tests against the previous JAR build. Exercise sustained and interrupted writes, quota, concurrent imports and explicit provider rejection. See [fixtures](CAPTURE_VALIDATION_CORPUS.md), [migration](DISCOVERY_MIGRATION.md) and [benchmarks](CAPTURE_BENCHMARKS_00_6.md). The optional native integration uses dedicated loopback sockets only.

## Phase 00.5

Run the [listener benchmarks](NETWORK_BENCHMARKS.md), the [two-version migration](NETWORK_MIGRATION.md), the [TLS checks](TLS_CONFIGURATION.md) and the existing desktop tests on isolated profiles. Compare all 227 baseline case names. Verify both pairs of language bundles and archive redactions. Use synthetic data on loopback and an empty workspace. The local demo records the approved synthetic example. Retain the separate storage fault controls.

## Phase 00.4

Use the [corpus guide](CLIENT_VALIDATION_CORPUS.md), [accuracy protocol](ANALYZER_ACCURACY.md) and [storage measurements](SQLITE_PERFORMANCE_INVESTIGATION.md). Use a new local directory for each run. Optional public downloads and SDK builds are separate operations. CI needs no SDK or external executable. Compare historical test identifiers and both message key sets. Check legacy schema restoration, missing SDK, oversized output, timeout, cancellation, private exports, UI coverage, small-window scrolling and the packaged CLI before delivery.

Use synthetic files, loopback and temporary directories. Never launch the local user's service profile. Keep real clients, certificates and captures out of fixtures. A skipped gate is **NOT TESTED**. Record **FAIL** on failure and describe repairs and reruns separately. A measured **PASS** should name what was asserted.

## Repeatable checks

1. With JDK 21, run `./mvnw.cmd clean verify`. The JavaFX test is opt-in. On an interactive Windows desktop run `./mvnw.cmd "-Dotd.ui=true" clean verify` for the whole suite.
2. Run `./scripts/package-windows.ps1 -TestDesktop`. The script repeats compilation and tests, stages a clean image, generates the ZIP and sidecar, extracts to a path containing spaces and verifies CLI version with no external Java on PATH. Supply `-Jdk path` to select a JDK. The previous application image is preserved on repeat runs.
3. Run `./scripts/test-portable.ps1`. It checks the checksum, looks for unexpected packaged files, observes both real window titles, checks responsiveness, shutdown and launch-time listeners, then verifies a synthetic export and invalid configuration exit status. It supplies an isolated profile with existing preferences. A second clean extraction must open the original SQLite UUID and retain language, theme and unrelated keys.
4. Run `java -Xmx48m -cp target/OpenTheDoor.jar scripts/LoadCheck.java`. It creates a compressed entry with 128 MiB of padding and a final URL, then drives 100,000 metadata events into the logger. Every submitted event must be accounted for as processed or incomplete. The original PASS condition verifies accounting only. From 00.2 require 100,000 console lines and zero incomplete events. For durable evidence run `./scripts/benchmark.ps1` after packaging with JAVA_HOME set to JDK 21. The suite uses temporary projects, a forced SQLite allocation limit and a new process for reopening. Compare the rows and digests against [the report](CAPTURE_BENCHMARKS.md).
5. Inspect `target/surefire-reports` (or `target/windows-release/surefire-reports` for packaging) and the generated `target/ui-checks` screenshots before cleaning. Run `git diff --check` and confirm personal files are unchanged.
6. During an online security review, run `./scripts/audit-dependencies.ps1`. It submits allowlisted public Maven package names and versions to OSV and writes `target/osv-review.csv`. Review the scope and limitations in [SECURITY.md](../SECURITY.md).
7. Compare identical inputs using [AnalyzerReference.java](../scripts/AnalyzerReference.java) and measure the release with [AnalysisBench.java](../scripts/AnalysisBench.java). Follow [the measurement protocol](ANALYSIS_BENCHMARKS.md). Record the JVM cap, observed peak heap, file composition and cache state.
8. Check the packaged test reports against the prior 82 test names and inspect both locales. A displayed unknown or partial result must remain distinguishable from a successful structural analysis.

## Coverage by suite

| Suite | Evidence |
| --- | --- |
| FormatsTest and SplitAnalysisTest | Structural headers and tables, CPU, variants, symbol limits, malformed metadata, split relationships and negative engine cases |
| Signals tests | Unicode boundaries, deduplication, hints, address syntax, policy and classification |
| ResearchTest | Migration from schema 3, cache isolation, hashes, cancellation, warning limits, session links, decisions, comparator, exports and private canaries |
| LaunchTest | Safe defaults, aliases, range and control validation, invalid file refusal, read-only overrides, path collisions, example and report |
| PreferencesTest, WorkspaceTest | Corrupt-file preservation, language keys, saved theme, interactive sample, saved report, search and annotation, port check, actual TCP and HTTP counts and stop, session comparison, project dialogs and workspace switch |
| LocalChecksTest | Missing optional tools, busy port, release and repeat probe |
| ApkScannerTest | Large entries, chunk boundaries, nested magic, UTF-16, malformed and truncated data, CRC, path checks, budgets, cancellation, redaction, digest and export |
| PacketTypeDetectorTest, HexDumpTest | False positives, compression signatures, TLS ClientHello, WebSocket upgrade, MQTT CONNECT and preview compatibility |
| ListenersTest | Fragmented and combined TCP writes, startup, busy port and rebind, proxy echo, binary HTTP, paths, status codes and HEAD |
| SessionLoggerTest | Private default, distinct sessions, writer drain, explicit overload reporting |
| CaptureTest | TCP pressure and recovery, quota and storage errors, connection transitions, opt-in BLOBs, metadata mode, checksums and close |
| ProjectStoreTest | Isolation, schema migration and rollback, project lifecycle, history, file relocation, import validation, backups and accounting |
| RecoveryTest | A child process terminates during a transaction. A second process checks the surviving committed body and interrupted status. |
| ShareArchiveTest | Seven-file allowlist, privacy canaries, explicit raw selection, verified backup contents, page boundaries and session ownership |

Use a separate test environment for mutual TLS and enterprise certificates, passive captures, live emulator integration and multi-hour soak tests. Do not mark service support based on a detector test. CI runs the noninteractive build and CLI check. The desktop release gate remains local.
