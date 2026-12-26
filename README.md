# OpenTheDoor

**3.0.0-dev.2 · Phase 00.2 · Windows x64**

A local workbench for authorized game preservation and interoperability experiments. Created by Black Pearl. [MIT license](LICENSE).

[Guide français](docs/USER_GUIDE_FR.md) · [English guide](docs/USER_GUIDE_EN.md) · [CLI](docs/CLI_REFERENCE.md) · [Audit](docs/AUDIT_00_1.md) · [Delivery report](docs/DELIVERY_00_2.md) · [Storage](docs/STORAGE_ARCHITECTURE.md) · [Measurements](docs/CAPTURE_BENCHMARKS.md)

## Run the portable build

Extract the complete ZIP and double-click **OpenTheDoor.exe**. Java is included. Select **Try a sample** to analyze a generated archive offline. **Français** switches the desktop language. ADB and Npcap are optional. No service, account or network capture is needed.

This development package is built locally under `out/`. No release has been published by this work. In a source checkout, use JDK 21 and `build.bat`, then `OpenTheDoor.bat`. A regular build produces `target/OpenTheDoor.jar` alongside `target/lib/`. The batch launcher prefers the isolated `target/windows-release` build when present. The JAR and library at the repository root are historical artifacts and should not be used for 3.x.

## Available now

- Keep separate projects, notes, hypotheses, listener settings, quotas, analysis history and session data under `~/.openthedoor/workspace` by default. Change the folder in **Projects → Storage and transfers**. Reopen, archive, duplicate settings, verify files by SHA-256, restore private backups or export anonymous summaries for review.
- Search, sort and page through saved sessions and endpoint evidence. Compare session totals and review incomplete captures. Raw recording requires a separate choice for each desktop listener run.

- Inspect classic ZIP-based APK, XAPK, APKS, APKM, AAB, ZIP and JAR files. Streaming analysis includes nested archives, SHA-256, HTTP(S), WS(S), bare domain candidates and a searchable first-source table. Export a bounded Markdown summary.
- Start and stop one local TCP or plain HTTP listener in JavaFX. View real event and volume totals. Use dedicated local mock files and a test browser. See the [walkthrough](TUTORIAL.md).
- Check Java, optional tool files and local port availability. Configure the dark or light theme.
- Use the classic English editor or CLI for existing properties, aliases, a TCP test proxy and explicitly authorized recording. Read the [protocol matrix](docs/PROTOCOL_ENGINE.md) before interpreting guesses.

## Important limits

Only traffic sent to a listener is observed. No passive monitor, PCAP import, TLS termination, stream reconstruction, full engine parsing, plugin loader or AI service is included. HTTP on port 443 is still plaintext. An address inside a file does not establish a connection. A TCP read can span message boundaries.

New settings use loopback and no raw recording. Explicit historical profiles keep their values. Review them before starting. Missing HTTP routes now return 404. Treat the mock folder as public to accepted clients. Raw data and names in exported reports may be sensitive.

## Development

[Mission](MISSION.md) · [Architecture](ARCHITECTURE.md) · [Roadmap](ROADMAP.md) · [Decisions](DECISIONS.md) · [Security](SECURITY.md) · [Contributing](CONTRIBUTING.md) · [Tests](docs/TEST_STRATEGY.md)

The wrapper downloads pinned build dependencies on first use. Run `./scripts/package-windows.ps1 -TestDesktop` from PowerShell with a Windows x64 JDK 21 to produce the portable image, ZIP and SHA-256 sidecar. Verify the archive with `./scripts/test-portable.ps1`. Build output and private files stay out of Git.
