# Architecture

## Current module boundaries

One Maven application, Java 21. Packages separate responsibilities. Production sources under `src/openthedoor` retain the historical layout, tests live under `src/test/java`. Only the application packages and listed resources go into the JAR.

| Layer | Entry points and dependencies |
| --- | --- |
| Composition | Main dispatches to desktop, ui or cli. Only the launcher needs to know all three. |
| Interfaces | desktop.WorkspaceApp and its views use core, config, diagnostic and typed results. cli.Commands shares those services. ui.DesktopUi is the optional Swing editor. |
| Core | Workbench orchestrates offline analysis, report output and explicit listener startup. SampleArchive generates the local demonstration. |
| Configuration | ServerConfig validates Java properties. PropertyFiles writes through a temporary sibling. Desktop preferences are separate from listener configuration. |
| Client and archive | ApkScanner reads a digest stream. ArchiveReader meters every nested entry, checks names and end records. ScanLimits bounds work. |
| Endpoint and report | UrlExtractor removes common secrets. ScanResult stores first sources. EndpointCandidate ranks static evidence. ScanReport renders Markdown. |
| Network | ListenerHandle owns the bound channel, workers and logger. net.tcp, net.http and net.proxy install specialized pipelines. MockFiles resolves local test files. |
| Protocol and storage | detect supplies read-level hypotheses. log.SessionLogger serializes optional compatibility files on one bounded writer. util.HexDump formats a bounded preview. |
| Diagnostics | LocalChecks inspects runtime and optional tool files, then binds and releases a loopback port only upon request. |
| Delivery | Maven wrapper, JUnit, scripts and GitHub Actions build without the legacy JAR. |

No JavaFX dependency is needed by the core services. The scanner never resolves domains. CLI runs blocking work directly. JavaFX runs scans off its application thread. Closing interrupts scanning and schedules listener shutdown after any pending bind. HTTP file work uses separate ordered channel executors. Logger overload increments a visible counter. No database or project state is implied.

## Target boundaries

Introduce interfaces when there are consumers and testable contracts. Keep dependencies pointed from front ends to application services to narrow storage and transport interfaces.

- Project Manager will own paths, versioned JSON, notes and file references. Storage Engine and Session Manager will index bounded binary records using SQLite, independent of protocol decoding.
- Environment Detector and Diagnostic Engine will return evidence and suggested actions. Capture Engine will import PCAP/PCAPNG and optionally use Npcap after consent. Separate passive observations from active listeners.
- Protocol Engine will turn directional streams into candidate frames. Packet Inspector and Protocol Lab will consume immutable records with provenance and confidence. Server Builder will run explicit scenarios against synthetic clients.
- Security and report components will enforce output boundaries and exclusions. A reviewed Plugin API, automation CLI and local AI adapter will expose scoped operations. Neither plugins nor AI are required to run the application.

See [decisions](DECISIONS.md) and [protocol matrix](docs/PROTOCOL_ENGINE.md).
