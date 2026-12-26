# OpenTheDoor

**3.0.0-dev.4 · Phase 00.4 · Windows x64**

A local workbench for authorized game preservation and interoperability experiments. Created by Black Pearl. [MIT license](LICENSE).

[Guide français](docs/USER_GUIDE_FR.md) · [English guide](docs/USER_GUIDE_EN.md) · [CLI](docs/CLI_REFERENCE.md) · [Scanner audit](docs/AUDIT_00_3.md) · [Delivery report](docs/DELIVERY_00_4.md) · [Storage](docs/STORAGE_ARCHITECTURE.md) · [Static benchmarks](docs/ANALYSIS_BENCHMARKS.md) · [Capture benchmarks](docs/CAPTURE_BENCHMARKS.md)

## Run the portable build

Extract the complete ZIP and double-click **OpenTheDoor.exe**. Java is included. Select **Try a sample** to analyze a generated archive offline. **Français** switches the desktop language. ADB and Npcap are optional. No service, account or network capture is needed.

This development package is built locally under `out/`. No release has been published by this work. In a source checkout, use JDK 21 and `build.bat`, then `OpenTheDoor.bat`. A regular build produces `target/OpenTheDoor.jar` alongside `target/lib/`. The batch launcher prefers the isolated `target/windows-release` build when present. The JAR and library at the repository root are historical artifacts and should not be used for 3.x.

## Available now

- Check [measured accuracy](docs/ANALYZER_ACCURACY.md), [Android resources](docs/ANDROID_RESOURCES.md), [Unity layouts](docs/IL2CPP_COMPATIBILITY.md), structural coverage and evidence provenance. Optional [AAPT2 checks](docs/EXTERNAL_ANALYZERS.md) require approval for one scan.

- Keep separate projects, notes, hypotheses, listener settings, quotas, analysis history and session data under `~/.openthedoor/workspace` by default. Change the folder in **Projects → Storage and transfers**. Reopen, archive, duplicate settings, verify files by SHA-256, restore private backups or export anonymous summaries for review.
- Search, sort and page through saved sessions and endpoint evidence. Compare session totals and review incomplete captures. Raw recording requires a separate choice for each desktop listener run.

- Analyze local files, nested archives, Android splits, DEX, Java class files, ELF, PE, managed assemblies and selected Unity metadata layouts. Check the [format matrix](docs/SUPPORTED_FORMATS.md) and [engine evidence](docs/ENGINE_DETECTION.md) for precise support.
- Browse hashes, sizes and bounded previews. Inspect Unicode strings, address candidates and protocol hints with source offsets. Pin evidence, revisit decisions and [compare two runs](docs/VERSION_COMPARATOR.md).
- Export privacy-filtered Markdown, HTML, JSON or CSV, or a local 21-file Codex review ZIP. Read [the evidence model](docs/EVIDENCE_MODEL.md) before sharing.
- Start and stop one local TCP or plain HTTP listener in JavaFX. View real event and volume totals. Use dedicated local mock files and a test browser. See the [walkthrough](TUTORIAL.md).
- Check Java, optional tool files and local port availability. Configure the dark or light theme.
- Use the classic English editor or CLI for existing properties, aliases, a TCP test proxy and explicitly authorized recording. Read the [protocol matrix](docs/PROTOCOL_ENGINE.md) before interpreting guesses.

## Important limits

Only traffic sent to a listener is observed. No passive monitor, PCAP import, TLS termination, stream reconstruction, full engine parsing, plugin loader or AI service is included. HTTP on port 443 is still plaintext. An address inside a file does not establish a connection. A TCP read can span message boundaries.

New settings use loopback and no raw recording. Explicit historical profiles keep their values. Review them before starting. Missing HTTP routes now return 404. Treat the mock folder as public to accepted clients. The local database, previews, legacy Markdown, opt-in string values and raw recordings can contain sensitive data. Keep a private backup before migrating older projects to schema 5. In-place upgrades require an automatic verified copy under backups.

## Development

[Mission](MISSION.md) · [Architecture](ARCHITECTURE.md) · [Roadmap](ROADMAP.md) · [Decisions](DECISIONS.md) · [Security](SECURITY.md) · [Contributing](CONTRIBUTING.md) · [Tests](docs/TEST_STRATEGY.md)

The wrapper downloads pinned build dependencies on first use. Run `./scripts/package-windows.ps1 -TestDesktop` from PowerShell with a Windows x64 JDK 21 to produce the portable image, ZIP and SHA-256 sidecar. Verify the archive with `./scripts/test-portable.ps1`. Build output and private files stay out of Git.
