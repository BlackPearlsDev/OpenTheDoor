# Plugin API status

Phase 00.4 adds a fixed, opt-in adapter for the [local Android SDK](EXTERNAL_ANALYZERS.md). It requires a trusted installation, displays the executable digest before approval and passes a bounded, reconstructed APK to a separate process. There is no generic command runner.

The application exposes internal contracts in [Modules.java](../src/openthedoor/scan/Modules.java). There is no public plugin API or dynamic loader. No third-party code is loaded from projects or archives.

The internal descriptors carry identity, version, formats, capabilities, limitations and dependencies. ArtifactAnalyzer, MetadataExtractor, StringExtractor, EngineDetector, EndpointClassifier, EvidenceProvider and ReportExporter cover the stages of an offline analysis. UniversalAnalyzer accepts explicitly registered components and rejects duplicate IDs. One reader owns the forward-only stream. The storage layer implements project evidence and report output. See [analysis architecture](ANALYZER_ARCHITECTURE.md).

## Proposed contract for 3.4

The first versioned manifest should declare an identifier, API major and minor, extension type, supported inputs, vendor, checksum and requested capabilities. The host should reject an unsupported major version and require explicit approval for each installation or change.

Proposed extension points include file and engine evidence, signatures, classification, decoding, diagnostics and export. Start with immutable bounded input and a cancellation signal. Results need a source, reason, confidence and explicit unknown state. The host should enforce time, memory, output and permission limits.

Default permissions should exclude network, filesystem writes, process execution and secrets. Treat in-process Java code as fully trusted. Review isolation before accepting external code. No signature or checksum alone grants permission.

Before making an API public, test version negotiation, denial of missing permissions, cancellation, failure isolation and compatibility with an offline installation. This page is a design note until those tests exist.
