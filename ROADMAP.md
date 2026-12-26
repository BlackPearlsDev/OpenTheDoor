# OpenTheDoor roadmap

Only the phase marked delivered in the [report](docs/DELIVERY_00_1.md) is available. The following product milestones are planned, subject to validation.

| Stage | Work and completion evidence |
| --- | --- |
| 00.1 · 3.0.0-dev.1 | Foundation, audit, CLI compatibility, guided desktop, bounded ZIP scanner, local diagnostics, first portable build |
| 00.2 · proposed | Project workspace. Create and reopen two isolated projects with versioned metadata, relative references, hashes and notes. Detect a missing or changed client. Test interrupted writes, safe import and default export excluding client data and secrets. |
| 3.0 | Finish client analysis, provenance, explicit limit controls, generic endpoint explorer, engine evidence, project dashboard, full French parity and migration from the classic editor |
| 3.1 | Explicit authorized passive discovery, optional Npcap, PCAP/PCAPNG import, multiple listeners, UDP, HTTPS and WSS with legitimate test certificates, advanced diagnostics |
| 3.2 | Packet inspector and protocol lab, TCP stream reconstruction, framing, comparisons, decoder profiles, indexed sessions, quotas and rotation |
| 3.3 | Visual test server builder, forms and graph, state and scenario export, reproducible client tests |
| 3.4 | Versioned plugin contracts, approval and permission model, official specialized extensions |
| 3.5 | Advanced CLI, sanitized Export for Codex, permissioned local MCP server, offline automation |
| 4.0 | Consolidation after cross-module acceptance, performance, security and migration testing |

Suggested analysis sequence after 00.2 covers APK manifests, CPU and runtime metadata, resource files, Java, native formats, .NET, SWF and AIR. Engine-specific rules belong in separate components. Transport support must record detection, decoding, listening, client and server status separately. No planning entry implies runtime support.
