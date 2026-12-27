# OpenTheDoor

**3.0.0-dev.9.5 · Phase 00.9.5 · Windows x64**

A local workbench for authorized game preservation and interoperability experiments. Created by Black Pearl. [MIT license](LICENSE).

[Guide français](docs/USER_GUIDE_FR.md) · [English guide](docs/USER_GUIDE_EN.md) · [CLI](docs/CLI_REFERENCE.md) · [Scanner audit](docs/AUDIT_00_3.md) · [Delivery report](docs/DELIVERY_00_9_5.md) · [Storage](docs/STORAGE_ARCHITECTURE.md) · [Static benchmarks](docs/ANALYSIS_BENCHMARKS.md) · [Capture benchmarks](docs/CAPTURE_BENCHMARKS_00_6.md)

[Application and remote server](docs/APPLICATION_IDENTITY.md) · [Automatic decoding](docs/SUPPORTED_DECODERS.md) · [Guide rapide](docs/QUICK_START_FR.md)

## Run the portable build

Extract the complete ZIP and double-click **OpenTheDoor.exe**. Java is included. Select **Français** to switch languages. Drop a game file and select **Analyze and observe**. Check the scope and recording choice when prompted, then start the game yourself. Select a row to read the [available content](docs/SIMPLE_WORKSPACE.md) below the list. [Android observation](docs/ANDROID_LIVE_CAPTURE.md) uses optional PCAPdroid with Android consent. [Two field recordings](docs/REAL_WORLD_CAPTURE_INVESTIGATION.md) show unknown Android UIDs. The [two-app check](docs/ANDROID_CAPTURE_VALIDATION.md) remains open. Use Diagnostics to compare receipt, storage and visible results. No imported game is executed.

[Premiers pas](docs/QUICK_START_FR.md) · [Quick start](docs/QUICK_START_EN.md) · [Visual comparison](docs/UX_BEFORE_AFTER.md) · [User journeys](docs/USABILITY_TESTS.md)

**Try a demo** uses a generated archive, a local TCP message and the inspector. Use **Expert mode** at the top right for the advanced instructions below.

This development package is built locally under `out/`. No release has been published by this work. In a source checkout, use JDK 21 and `build.bat`, then `OpenTheDoor.bat`. A regular build produces `target/OpenTheDoor.jar` alongside `target/lib/`. The batch launcher prefers the isolated `target/windows-release` build when present. The JAR and library at the repository root are historical artifacts and should not be used for 3.x.

## Inspect your first packets

Choose **Analyze and observe**. Check the proposed service and port before starting a targeted observation. Use the guided Android setup or open a previous authorized recording. Use a local test listener only if the client is configured to contact this computer. The program never launches the supplied client or redirects it. Keep raw recording off unless you need it and are allowed to retain the bytes.

For a reproducible offline trial, open **Packet inspector → Offline demo**, reveal bytes and follow flow 1. Compare its two requests, check the GZIP reply in flow 13 and inspect the gap in flow 17. See the [walkthrough in French](docs/PACKET_INSPECTOR_USER_GUIDE.md), [inspection model](docs/PACKET_INSPECTOR.md), [stream integrity](docs/STREAM_INTEGRITY.md), [decoder matrix](docs/DECODER_CAPABILITIES.md) and [measurements](docs/RECONSTRUCTION_BENCHMARKS.md).

## Build a test server

Choose **Servers** and open the Orbite demo. Save it, simulate READY, then run all nine tests. Start the server explicitly in the live tab to test your own client on 127.0.0.1. Stop it afterwards. A Protocol Lab profile can also seed a new draft with no replies. Only actions you configure define the behavior. See the [walkthrough](docs/SERVER_BUILDER_USER_GUIDE_FR.md), [graph](docs/VISUAL_SERVER_BUILDER.md), [format](docs/SCENARIO_DEFINITION_FORMAT.md), [standalone project](docs/SERVER_EXPORTER.md), [benchmarks](docs/SERVER_BENCHMARKS.md) and [migration](docs/SERVER_MIGRATION.md).

## Network Discovery

Analyze [the sample settings](docs/examples/discovery-client.json), then open **Network Discovery** and run the offline example. Inspect DNS, the two observed flows, matched static evidence and the map. No driver is required for this exercise or PCAP and PCAPNG imports. Explicit Windows adapter observation requires a working local Npcap installation and an authorized numeric target. Review [privacy](docs/CAPTURE_PRIVACY.md), [formats](docs/PCAP_COMPATIBILITY.md), [limits](docs/CAPTURE_ENGINE.md) and [evidence rules](docs/CORRELATION_ENGINE.md).

## Available now

- Check [measured accuracy](docs/ANALYZER_ACCURACY.md), [Android resources](docs/ANDROID_RESOURCES.md), [Unity layouts](docs/IL2CPP_COMPATIBILITY.md), structural coverage and evidence provenance. Optional [AAPT2 checks](docs/EXTERNAL_ANALYZERS.md) require approval for one scan.

- Keep separate projects, notes, hypotheses, listener settings, quotas, analysis history and session data under `~/.openthedoor/workspace` by default. Change the folder in **Projects → Storage and transfers**. Reopen, archive, duplicate settings, verify files by SHA-256, restore private backups or export pseudonymized summaries for review.
- Search, sort and page through saved sessions and endpoint evidence. Compare session totals and review incomplete captures. Raw recording requires a separate choice for each desktop listener run.

- Analyze local files, nested archives, Android splits, DEX, Java class files, ELF, PE, managed assemblies and selected Unity metadata layouts. Check the [format matrix](docs/SUPPORTED_FORMATS.md) and [engine evidence](docs/ENGINE_DETECTION.md) for precise support.
- Browse hashes, sizes and bounded previews. Inspect Unicode strings, address candidates and protocol hints with source offsets. Pin evidence, revisit decisions and [compare two runs](docs/VERSION_COMPARATOR.md).
- Open [Protocol Lab](docs/PROTOCOL_LAB.md) on selected bytes, design a profile, generate a synthetic fixture and [validate it](docs/PROTOCOL_VALIDATION.md) on independent samples. Try the [offline demo](docs/PROTOCOL_LAB_USER_GUIDE_FR.md) without a driver.
- Export privacy-filtered Markdown, HTML, JSON or CSV, or a local 75-file Codex review ZIP. Read [the evidence model](docs/EVIDENCE_MODEL.md) before sharing.
- Run multiple [local test servers](docs/LISTENER_MANAGER.md) for TCP, UDP, HTTP/1.1, HTTPS, WS and WSS. Use the built-in test client, monitor peers, inspect saved bytes, check [local connectivity](docs/CONNECTION_DOCTOR.md) and link observations to investigations. [Transport coverage](docs/SUPPORTED_PROTOCOLS.md) · [TLS identities](docs/TLS_CONFIGURATION.md) · [Measurements](docs/NETWORK_BENCHMARKS.md).
- Export [privacy-filtered V8 summaries](docs/CODEX_V8.md). The [quick start walkthrough](TUTORIAL.md) covers the original TCP and HTTP tools.
- Check Java, optional tool files and local port availability. Configure the dark or light theme.
- Use the classic English editor or CLI for existing properties, aliases, a TCP test proxy and explicitly authorized recording. Read the [protocol matrix](docs/PROTOCOL_ENGINE.md) before interpreting guesses.

## Important limits

Listener sessions and passive captures have separate counters. Driver losses may be unknown. TLS terminates only on explicitly configured local servers. No TLS interception, IP fragment reassembly, full engine parsing, plugin loader or AI service is included. HTTP on port 443 is still plaintext. An address inside a file does not establish a connection. A TCP read can span message boundaries.

New settings use loopback and no raw recording. Explicit historical profiles keep their values. Review them before starting. Missing HTTP routes now return 404. Treat the mock folder as public to accepted clients. The local database, previews, legacy Markdown, opt-in string values and raw recordings can contain sensitive data. Keep a private backup before migrating older projects to schema 8. In-place upgrades require an automatic verified copy under backups.

## Development

[Mission](MISSION.md) · [Architecture](ARCHITECTURE.md) · [Roadmap](ROADMAP.md) · [Decisions](DECISIONS.md) · [Security](SECURITY.md) · [Contributing](CONTRIBUTING.md) · [Tests](docs/TEST_STRATEGY.md)

The wrapper downloads pinned build dependencies on first use. Run `./scripts/package-windows.ps1 -TestDesktop` from PowerShell with a Windows x64 JDK 21 to produce the portable image, ZIP and SHA-256 sidecar. Verify the archive with `./scripts/test-portable.ps1`. Build output and private files stay out of Git.
