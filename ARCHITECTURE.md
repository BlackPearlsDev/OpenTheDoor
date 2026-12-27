# Architecture

## Android evidence and TCP projection · 00.9.5

AndroidLive verifies an authorized local device before attaching an optional, short-lived AndroidSockets sampler for the selected UID on API 28 and below. ApplicationEvidence checks each trailer ahead of queue admission. CaptureDiagnostics stores aggregate measurements in schema 12, alongside independent per-frame evidence. SimplePipeline reads session counters off the UI thread and separates them from immutable page statistics. Reopening historical results requires no connected device.

AutoWindow loads bounded adjacent TCP context in the same read snapshot. AutoOrigins maps TCP offsets back to the first observed source bytes. AutoMessages anchors each row at the last required source event, while the link points to its first byte. Corroborated framing in both directions remains a hypothesis. See the [reconstruction limits](docs/AUTOMATIC_PACKET_ANALYSIS.md).

## Identity and interpretation · 00.9.4

AndroidLive publishes a targeted device snapshot to AndroidPcap. CaptureJob rejects known foreign UIDs before queuing. CaptureBatch adds [identity evidence](docs/APPLICATION_IDENTITY.md) atomically with the packet in schema 11. PCAPNG mappings are section-local. Live Windows attribution is opt-in. AutoWindow reads stored observations by sequence cursor, AutoMessages resolves peers and projects each contiguous range, and SimplePages separates the visible page from live updates. SimpleExport v2 uses aliases and a separate confirmation for selected rendered values. ClientLog reads a bounded local test log only on request.

## Single workspace · 00.9.3

SimpleWorkspace composes the guided analyzer, planner and existing GuideMonitor lifecycle. Only an explicit start or an approved retry with an identical scope opens a source. SimpleMessages binds a recent read-only projection to the table and selection. A separate single worker coalesces source reads and ignores stale generations. AutoWindow reads the current SQLite source. AutoMessages reuses flow IDs and TcpAssembler. AutoDecode uses existing protocol, frame and compression readers. AutoProfiles restricts automatic use to associated, validated revisions. See [limits](docs/AUTOMATIC_PACKET_ANALYSIS.md).

SimpleHistory keeps private source associations in the existing GUIDE namespace, separately from the tutorial bookmark. SimpleExport writes a bounded local projection with controlled labels. Neither authorizes traffic or contributes private data to Codex V8. No migration or new runtime dependency.

## Android observation · 00.9.2

[AndroidPlan](src/openthedoor/android/AndroidPlan.java) resolves the structured identity. AndroidPreparation requests a bounded AndroidDevices inventory over an existing local ADB daemon. The signed Nox launch and explicit APK transfer are separate user actions. AndroidLive revalidates the device, game, provider and availability of the service before setting up the temporary reverse connection and issuing a single-app request. A successful challenge and a provider connection are distinct events.

[AndroidPcap](src/openthedoor/discovery/AndroidPcap.java) passes a stream into the classic PCAP reader. The same CaptureJob, CaptureBatch, flow tracker, decoder, correlation and inspection services handle native and Android data. The live slot, 4,096 packet or 8 MiB queue and project quota apply. The private capture name stores the SHA-256 of the selected serial, and the filter stores the requested package. No schema change. Only the dedicated Android desktop action opens a local receiver. A closed source remains inspectable according to its retention policy. See [compatibility](docs/EMULATOR_COMPATIBILITY.md).

## Guided investigation · 00.9.1

Workspace routes explicit sidebar choices to GuidedPane and EasyPages or to the full tools. GuideUi defines the common components. A link to an individual proof or event addresses the existing detailed tool. No parallel scanner, parser, database or CLI was added. GuideMonitor controls only the session or capture it started. The workspace executor serializes reads and bookmark writes, and the dashboard requests a bounded projection at most once per second while active. Released sessions are identified by their own IDs even when a listener is reused.

[GuidedInvestigation](docs/GUIDED_INVESTIGATION.md) keeps a private bookmark in schema 10. [InvestigationPlanner](docs/INVESTIGATION_PLANNER.md) separates static candidates, prior evidence, availability and the choice of action. The service layer has no JavaFX dependency. A synthetic Nova listener uses a system-assigned loopback port and labels the actual session at creation.

## Protocol Lab · 00.8

[Protocol records](src/openthedoor/lab/Protocol.java) are shared by the desktop and CLI. LabService reads checked inspector selections, LabFraming emits only complete frames, LabPipeline retains a private trace, and LabCodec reads a bounded body. LabWorkbench pins the revision, corpus ids, hash proofs and computed outcomes. LabStore writes one report at a time with the existing project transaction mechanism. Profile import creates a fresh identity. The receiver never waits for a decode. See [integration boundaries](docs/PROTOCOL_LAB.md) and [V7](docs/CODEX_V7.md).

## Inspection · 00.7

ObservationPlan derives an ordered set of possible targets from a saved analysis without DNS or execution. ObservePanel requires a user choice before calling a capture or local listener. The [inspection services](docs/PACKET_INSPECTOR.md) read existing SQLite sources and verified file references. Stream assembly uses independent directional indexes and private scratch files. A logical offset can include a hole. All decoding is bounded and local. InspectionBook verifies source coordinates and byte proofs when reopening annotations. The UI, CLI and tests call the same Java services. Schema 8 stores evidence links and summaries. Codex V6 withholds private material.

## Discovery · 00.6

[CaptureService](src/openthedoor/discovery/CaptureService.java) manages file and live jobs independently of the Netty listeners. Wire carries raw ticks, typed links and captured bytes. CaptureBatch persists structured metadata, optional snapshots and bounded flow state using the fair project write lock. [Details](docs/CAPTURE_ENGINE.md) · [Evidence](docs/CORRELATION_ENGINE.md) · [Migration](docs/DISCOVERY_MIGRATION.md).

## Current module boundaries

One Maven application, Java 21. Packages separate responsibilities. Production sources under `src/openthedoor` retain the historical layout, tests live under `src/test/java`. Only the application packages and listed resources go into the JAR.

| Layer | Entry points and dependencies |
| --- | --- |
| Composition | Main dispatches to desktop, ui or cli. Only the launcher needs to know all three. |
| Interfaces | desktop.WorkspaceApp and its views use core, config, diagnostic and typed results. cli.Commands shares those services. ui.DesktopUi is the optional Swing editor. |
| Core | Workbench orchestrates offline analysis, report output and explicit listener startup. SampleArchive generates the local demonstration. |
| Network | NetworkService owns project listener slots. NettyTransport sends typed events to ConnectionManager. SessionLogger owns durable admission. NetworkEventBus provides a separate display window. LocalTestClient and NetworkDiagnostics use the same local registry. See the [network audit](docs/NETWORK_ENGINE.md). |
| Configuration | ServerConfig validates Java properties. PropertyFiles writes through a temporary sibling. Desktop preferences are separate from listener configuration. |
| Client and archive | UniversalAnalyzer orchestrates ArchiveReader, the formats package and the streaming signals package. ApkScanner remains the legacy load-check target. See the [analysis architecture](docs/ANALYZER_ARCHITECTURE.md). |
| Endpoint and report | Signals normalizes candidates and computes role hints. ScanResult and ScanReport retain a legacy projection. ReviewReport emits privacy-filtered reports. |
| Investigation | Research and ResearchData store bounded inventories and compare runs. Inquiries records linked observations, manual judgements and revisions. See [the evidence model](docs/EVIDENCE_MODEL.md). |
| Network | ListenerHandle owns the bound channel, workers and logger. net.tcp, net.http and net.proxy install specialized pipelines. MockFiles resolves local test files. |
| Transport evidence | detect supplies read-level hypotheses. CaptureFlow manages connection IDs, pause and resume. SessionLogger batches and acknowledges events after writing. CompatibilitySession serves legacy outputs and SqliteSession stores project captures. |
| Workspace | ProjectStore manages the lock, migration, settings and evidence history. Sessions performs bounded list and event queries. ShareArchive writes selected metadata or explicitly requested raw data. See [storage architecture](docs/STORAGE_ARCHITECTURE.md). |
| Diagnostics | LocalChecks inspects runtime and optional tool files, then binds and releases a loopback port only upon request. |
| Delivery | Maven wrapper, JUnit, scripts and GitHub Actions build without the legacy JAR. |

No JavaFX dependency is needed by the core services. The scanner never resolves domains. CLI runs blocking work directly. JavaFX runs scans off its application thread. Closing interrupts scanning and schedules listener shutdown after any pending bind. HTTP file work uses separate ordered channel executors. The desktop has a single workspace executor, a listener worker and one capture writer per run. It waits for the writer before releasing the workspace lock. Reads can use a separate SQLite snapshot. No external account is needed. Private imported strings and captures can contain credentials.

A transport event is a read, request or response body observation. A lifecycle transition opens or closes a connection separately. The technical log contains activity and errors. Application messages require evidence of framing. TCP pressure starts at 75% of the event or byte budget and clears below or at 50% of both. The network event loop never waits for space. The direct synthetic producer can wait. See [capture evidence](docs/CAPTURE_BENCHMARKS.md).

## Phase 00.5 data flow

The desktop and CLI explicitly start local services. NetworkData stores typed metadata beside the original capture rows in schema 6. NetworkShare adds eight redacted files to Codex V4. The monitor polls snapshots, while payload reads use bounded database slices. Evidence links retain their source and require human review. See [migration](docs/NETWORK_MIGRATION.md).

## Phase 00.4 data flow

UniversalAnalyzer attributes each fact to its producing module before persistence. The bounded format readers resolve Android references against compatible manifests and split tables before engine grouping. Signals 4 separates fragments from candidate addresses and retains the supporting context. Coverage groups inventory rows into five disjoint outcomes. The task progress indicator counts work performed independently of those outcomes.

Research keys its immutable cache on the input digest, policy, reader descriptors and approved tool identity. ExternalAnalyzers runs the [optional local AAPT2 adapter](docs/EXTERNAL_ANALYZERS.md) only after a one-scan opt-in. The database uses schema 5 with an integrity-checked backup before upgrading in place. The GUI shares [Codex V3](docs/EVIDENCE_MODEL.md) data through enumerated labels and document-local references. No new Maven libraries are required.

## Target boundaries

Introduce interfaces when there are consumers and testable contracts. Keep dependencies pointed from front ends to application services to narrow storage and transport interfaces.

- Keep project and session storage independent of future protocol decoding. Add external body segments only if measured benefits justify cross-file recovery.
- Environment Detector and Diagnostic Engine will return evidence and suggested actions. Capture Engine now imports offline files and supports explicit Npcap acquisition.
- Protocol Engine will turn directional streams into candidate frames. Packet Inspector and Protocol Lab will consume immutable records with provenance and confidence. Server Builder will run explicit scenarios against synthetic clients.
- Security and report components will enforce output boundaries and exclusions. A reviewed Plugin API, automation CLI and local AI adapter will expose scoped operations. Neither plugins nor AI are required to run the application.

See [decisions](DECISIONS.md) and [protocol matrix](docs/PROTOCOL_ENGINE.md).

## Visual Server Builder · 00.9

`Scenario.Server` is the only persistent input to the editor, forms, CLI and exported runtime. `ServerJson` enforces a closed record schema. `ScenarioCompiler` checks dependencies, priority and acyclic paths. Each `ScenarioEngine` owns its state. A `Session` creates one step cursor per event. The same cursor drives automatic execution, single stepping and `ScenarioTests`. No user-supplied code runs.

`LiveServer` plugs into NetworkService using ListenerApplication. Each admitted peer has a bounded mailbox. TCP uses the LabFraming cursor. UDP keeps datagram boundaries, WS consumes aggregated messages and HTTP dispatches requests. The existing network recorder still owns the original observations. `ServerRuntime` combines the immutable revision with a live instance and saves the measured summary and opt-in variables together on close. `ServerStore` owns revision and test history. `ServerFiles` and `ServerExport` implement private local exchange. `ServerShare` builds a separate filtered V8 summary. See [server format](docs/SCENARIO_DEFINITION_FORMAT.md), [transports](docs/SCENARIO_TRANSPORTS.md) and [data model](docs/SERVER_MIGRATION.md).
