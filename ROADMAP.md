# OpenTheDoor roadmap

See the [00.3 report](docs/DELIVERY_00_3.md) for delivered scope. Later stages are proposals subject to validation.

| Stage | Work and completion evidence |
| --- | --- |
| 00.1 · 3.0.0-dev.1 | Foundation, audit, CLI compatibility, guided desktop, bounded ZIP scanner, local diagnostics, first portable build |
| 00.2 · 3.0.0-dev.2 | Project Manager, per-project SQLite WAL and migrations, referenced originals, session and endpoint explorers, project dashboard, local Codex archives, bounded capture and measured storage integrity |
| 00.3 · 3.0.0-dev.3 | Offline structural readers, expert limits, engine and protocol hypotheses, persistent investigations, version comparator, privacy-filtered reports and Codex V2 |
| 00.4 · recommended | Validate against authorized build pairs and higher entropy fixtures, improve coverage of Android resource tables and variant Unity layouts, profile long-lived projects and test across a real Windows reboot. |
| 3.0 | Finish client analysis, provenance, explicit limit controls, generic endpoint explorer, engine evidence, project dashboard, full French parity and migration from the classic editor |
| 3.1 | Explicit authorized passive discovery, optional Npcap, PCAP/PCAPNG import, multiple listeners, UDP, HTTPS and WSS with legitimate test certificates, advanced diagnostics |
| 3.2 | Packet inspector and protocol lab, TCP stream reconstruction, framing, comparisons, decoder profiles, indexed sessions, quotas and rotation |
| 3.3 | Visual test server builder, forms and graph, state and scenario export, reproducible client tests |
| 3.4 | Versioned plugin contracts, approval and permission model, official specialized extensions |
| 3.5 | Advanced CLI, extended Export for Codex, permissioned local MCP server, offline automation |
| 4.0 | Consolidation after cross-module acceptance, performance, security and migration testing |

Track actual support in the [format matrix](docs/SUPPORTED_FORMATS.md). Engine-specific rules belong in separate components. Transport support must record detection, decoding, listening, client and server status separately. No planning entry implies runtime support.
