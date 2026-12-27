# OpenTheDoor roadmap

See the [00.9.5 report](docs/DELIVERY_00_9_5.md) for delivered scope. Later stages are proposals subject to validation.

| Stage | Work and completion evidence |
| --- | --- |
| 00.1 · 3.0.0-dev.1 | Foundation, audit, CLI compatibility, guided desktop, bounded ZIP scanner, local diagnostics, first portable build |
| 00.2 · 3.0.0-dev.2 | Project Manager, per-project SQLite WAL and migrations, referenced originals, session and endpoint explorers, project dashboard, local Codex archives, bounded capture and measured storage integrity |
| 00.3 · 3.0.0-dev.3 | Offline structural readers, expert limits, engine and protocol hypotheses, persistent investigations, version comparator, privacy-filtered reports and Codex V2 |
| 00.4 · 3.0.0-dev.4 | Measured detection quality, compiled Android resources, selected Mono and IL2CPP layouts, one optional SDK adapter, evidence provenance, coverage and Codex V3 |
| 00.5 · 3.0.0-dev.5 | Managed local listeners and clients on six transports, JSSE identities, monitoring, evidence links, diagnostics, V4 export and schema 6 |
| 00.6 · 3.0.0-dev.6 | Optional Npcap, streaming PCAP and PCAPNG, flow and DNS evidence, graph, links to investigations, Codex V5 and schema 7. Physical adapters and Android captures need further validation. |
| 00.7 · 3.0.0-dev.7 | Guided client observation, packet inspector, TCP reconstruction, binary tools, saved evidence and Codex V6. Continue physical interface and Android validation. |
| 00.8 · 3.0.0-dev.8 | [Protocol Lab](docs/PROTOCOL_LAB.md), JSON profiles, visual design, corpus validation, synthetic generation, pinned revisions, offline demo, Codex V7 and schema 9. |
| 00.9 · 3.0.0-dev.9 | [Visual Server Builder](docs/VISUAL_SERVER_BUILDER.md), local scenarios, tests, standalone Java export, Codex V8 and schema 10. |
| 00.9.1 · 3.0.0-dev.9.1 | [Guided investigation](docs/USER_JOURNEY.md), default simple mode, recommendations and measured journeys. Owner rejected the Android file-only flow. |
| 00.9.2 · 3.0.0-dev.9.2 | [Android preparation and live reception](docs/ANDROID_LIVE_CAPTURE.md). Real Nox transport checks completed. [Per-app VPN capture, a second app as control and two runs](docs/ANDROID_CAPTURE_VALIDATION.md) require human approval. |
| 00.9.3 · 3.0.0-dev.9.3 | [Single workspace](docs/SIMPLE_WORKSPACE.md) and [automatic message analysis](docs/AUTOMATIC_PACKET_ANALYSIS.md). The owner confirmed real reception on 00.9.2 and rejected its workflow. Owner accepted the single workspace and requested clearer attribution. |
| 00.9.4 · 3.0.0-dev.9.4 | [Application identity](docs/APPLICATION_IDENTITY.md), schema 11, remote peer evidence, paged history, [automatic decoders](docs/SUPPORTED_DECODERS.md) and simple export v2. Two real Android lab apps with the installed provider remain to be verified. |
| 00.9.5 · 3.0.0-dev.9.5 | Owner rated 00.9.4 at 2/5. [Two field sessions](docs/REAL_WORLD_CAPTURE_INVESTIGATION.md) had 260 valid extensions with UID −1. Schema 12 diagnostics, targeted Android socket corroboration, bounded TCP context, opening resets and partial framing. **NO GO** pending [two actual Android apps](docs/ANDROID_CAPTURE_VALIDATION.md) and a controlled Avatar server comparison. |
| 00.10 · paused pending owner review | Plugin Ecosystem & Extensibility Framework. Start with versioned interfaces, explicit permissions, isolation, revocation and tests for a bundled example. |
| 3.0 | Finish client analysis, provenance, explicit limit controls, generic endpoint explorer, engine evidence, project dashboard, full French parity and migration from the classic editor |
| 3.1 | Consolidate authorized passive discovery and capture import after 00.6. Extend network diagnostics and cross-client interoperability. |
| 3.2 | Packet inspector and protocol lab, TCP stream reconstruction, framing, comparisons, decoder profiles, indexed sessions, quotas and rotation |
| 3.3 | Visual test server builder, forms and graph, state and scenario export, reproducible client tests |
| 3.4 | Versioned plugin contracts, approval and permission model, official specialized extensions |
| 3.5 | Advanced CLI, extended Export for Codex, permissioned local MCP server, offline automation |
| 4.0 | Consolidation after cross-module acceptance, performance, security and migration testing |

## Quality backlog

Retain held-out builds and version pairs, additional Unity variants and native IL2CPP, Flash and AIR clients, complex Android resources, recall and false-negative monitoring, a second Windows computer after reboot, and SQLite timing variance under controlled disk load. Recheck multi-writer contention, long-running traffic, large messages and independent device interoperability.

Track actual support in the [format matrix](docs/SUPPORTED_FORMATS.md). Engine-specific rules belong in separate components. Transport support must record detection, decoding, listening, client and server status separately. No planning entry implies runtime support.

Continue physical Ethernet and Wi-Fi, Android hardware, Nox, Android Emulator, a second Windows computer, more Unity layouts, Flash and AIR. Extend the bounded document readers, schema-guided Protobuf and LZ4 coverage. Evaluate verified Zstandard and Brotli decompression. Measure SQLite variability and shutdown under pressure. Keep Windows signing, independent per-state timers, complex nested response editing and certificate handling for exported projects on the backlog.
