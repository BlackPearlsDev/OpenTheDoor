# OpenTheDoor · Mission

Created by Black Pearl · MIT · [Official repository](https://github.com/BlackPearlsDev/OpenTheDoor)

Give people a local way to study authorized game clients, understand how a test client communicates and prototype compatible services for preservation. The primary user should be able to launch a Windows application without Java, an IDE, a terminal, an account or a network service.

## Product principles

- Generality across engines. Keep vendor knowledge in reviewed signatures or future extensions.
- Reliability and transparency. Distinguish a file string, an inference, observed traffic and behavior verified by tests. Allow unknown results.
- Simple guided actions with a shared expert workflow. English by default, French available. Explain errors and avoid inert controls.
- Measured performance. Stream large files, bound work and make cancellation and loss visible.
- Extensibility through small testable services independent of JavaFX. Future integrations must be optional.
- Local autonomy. Preserve originals and existing settings. Any capture needs an explicit start.
- Responsible use. No credential collection, weakening of encryption, protection bypass or unauthorized contact with services.

## Current commitment

Phase 00.6 connects game analysis to authorized passive observation, PCAP and PCAPNG imports, flow evidence and manual review. Preserve the [listener baseline](docs/DELIVERY_00_5.md) and [capture boundaries](docs/DELIVERY_00_6.md). Phase 00.7 adds guided observation, [packet inspection](docs/PACKET_INSPECTOR.md), stream reconstruction and binary analysis. Phase 00.8 adds a [visual protocol designer](docs/PROTOCOL_DESIGNER.md), bounded codecs and reproducible private tests. Phase 00.9 uses the same [scenario engine](docs/SCENARIO_ENGINE.md) for visual simulation, tests and explicitly configured loopback servers. Phase 00.9.1 introduced the optional [guided journey](docs/USER_JOURNEY.md). A user must be able to understand the next step, the observation scope and the limits of attribution. Keep the full toolset reachable. Phase 00.9.2 carries a selected Android package through device checks, explicit preparation and a local live stream. Preserve the [evidence limits](docs/ANDROID_CAPTURE_VALIDATION.md). Phase 00.9.3 puts approved capture, automatic message reading and the console in [one workspace](docs/SIMPLE_WORKSPACE.md). Phase 00.9.4 adds [application evidence](docs/APPLICATION_IDENTITY.md) and [bounded interpretation](docs/SUPPORTED_DECODERS.md) to that workspace. Preserve uncertain ownership, protected data and incomplete messages as distinct outcomes. Phase 00.9.5 prioritizes [field verification](docs/REAL_WORLD_CAPTURE_INVESTIGATION.md), bounded reconstruction across pages and honest reporting of missing identities. Keep generic behavior independent of game names. Phase 00.10 is paused pending human acceptance. Maintain the scanner [quality backlog](ROADMAP.md).

Phase 00.4 validates static investigation against controlled builds and authorized software. Treat network usage and backend roles as hypotheses until independently verified. Keep external checks optional, preserve evidence and expand the independent validation set before widening compatibility claims. See the [delivery report](docs/DELIVERY_00_4.md).
