# OpenTheDoor contributor instructions

Read [MISSION](MISSION.md), [ROADMAP](ROADMAP.md), [ARCHITECTURE](ARCHITECTURE.md), [DECISIONS](DECISIONS.md), [SECURITY](SECURITY.md) and the latest [delivery report](docs/DELIVERY_00_9_5.md) before changing behavior. Respond to the owner in plain French. Keep messages, messagesNetwork, messagesDiscovery, messagesTools, messagesObserve, messagesInspector, messagesActions, messagesLab, messagesResults, messagesServers, messagesScenario, messagesGuide, messagesEasy, messagesAndroid and messagesSimple key sets paired in English and French. Use the [network guide](docs/NETWORK_ENGINE.md) for session boundaries and [transport matrix](docs/SUPPORTED_PROTOCOLS.md) for measured support. Verify facts and record evidence.

Consult [capture mode boundaries](docs/CAPTURE_ENGINE.md) and [privacy controls](docs/CAPTURE_PRIVACY.md). Use generated data for tests. Keep native integration tests explicit and confined to owned loopback endpoints. Keep unknown loss statistics nullable.

Preserve the [inspection model](docs/PACKET_INSPECTOR.md), the distinction between source and derived offsets, the [integrity rules](docs/STREAM_INTEGRITY.md) and proof verification. Re-run the inspector, scanner cancellation and migration checks before release.

Read the [lab contracts](docs/PROTOCOL_LAB.md), [schema](docs/PROTOCOL_DEFINITION_FORMAT.md), [test rules](docs/PROTOCOL_VALIDATION.md), [migration](docs/LAB_MIGRATION.md) and [Codex V7 exclusions](docs/CODEX_V7.md) for lab changes. Keep the profile language closed, limit decoding and preserve independent holdouts and immutable evidence. Re-run the synthesis and comparison workflows with the [benchmarks](docs/PROTOCOL_BENCHMARKS.md).

For server work read [engine](docs/SCENARIO_ENGINE.md), [graph](docs/VISUAL_SERVER_BUILDER.md), [runtime limits](docs/SESSION_CONTEXT.md), [transports](docs/SCENARIO_TRANSPORTS.md), [storage](docs/SERVER_MIGRATION.md) and [Codex V8](docs/CODEX_V8.md). Keep the offline and live interpreter shared. Verify two simultaneous clients, a generated standalone project and the [benchmark cases](docs/SERVER_BENCHMARKS.md).

Read the [field findings](docs/REAL_WORLD_CAPTURE_INVESTIGATION.md) and [PCAPdroid contract](docs/PCAPDROID_METADATA.md). Keep provider UID −1, missing extensions, independent socket matches and excluded UIDs separate. Do not retain excluded data, infer an owner from the selected game or count a TCP sequence hole from a session rejection. Preserve the separation between saved events, reconstruction context, message hypotheses and filtered rows. Keep historical diagnostic gaps explicit. Schema 12 is additive.

A GO for Android requires the [two-app procedure](scripts/android-lab/REAL95.md) with the owner in control of installation and VPN permission. Distinguish the offline check from device evidence. Do not commit any private traces. Treat the owner’s game server as an authorized test reference only. Never put its identifiers, endpoint, payload or rules into product code. A TCP opening reset is a transport diagnostic with no application message. Plugins, MCP and phase 00.10 remain paused.

## Simplicity is a release gate

The [single workspace](docs/SIMPLE_WORKSPACE.md) is the default. Drop a client, select Analyze and observe, then select a row to read it. Keep one primary action, the message list, readable content and a collapsible plain console on one surface. Preserve the left sidebar, both themes, the [design system](docs/DESIGN_SYSTEM.md) and all expert tools. The seven-step journey is optional. No extra menus or mandatory reveal, reconstruction, decoding or lab actions for approved content.

Reuse shared evidence, reconstruction and decoding services. Follow [automatic analysis](docs/AUTOMATIC_PACKET_ANALYSIS.md). Never block recording on derived work, fabricate missing bytes, confirm guessed boundaries, confuse observed direction with role or infer application identity from an endpoint. Keep demo, observed, inferred and unavailable evidence separate. Keep previews and exports filtered. Content retention and unmasking are distinct explicit decisions.

Opening a project, selecting a file or restoring a session never starts observation. Show the exact scope and retention before authorization. Aim for one action after a repeated import of an already authorized client or for a new attempt in the same scope. Revalidate prerequisites. Never treat a stored bookmark as permission. A selection must read available content immediately. Validate with scripts/validation/Test-Simple.ps1, the [historical journeys](docs/USABILITY_TESTS.md) and before/after screenshots. Test keyboard, focus, resizing, both languages and themes at 1280×720 through 2560×1440. A broken or unclear primary workflow blocks delivery. Phase 00.10 stays paused pending owner approval.

Read [application identity](docs/APPLICATION_IDENTITY.md), [PCAPdroid metadata](docs/PCAPDROID_METADATA.md), [Windows attribution](docs/WINDOWS_ATTRIBUTION.md) and [decoder limits](docs/SUPPORTED_DECODERS.md). Preserve original bytes, device-relative directions, confidence and unknown counts. Never promote a filter or a static address to ownership. Keep the v2 simple export filtered by default. A selection of readable values requires separate approval. Re-run DecoderCorpus, IdentityCorpus and the identity mode of Test-Simple.ps1 with generated data. Record real two-app validation separately.

Read [Android live capture](docs/ANDROID_LIVE_CAPTURE.md), [compatibility](docs/EMULATOR_COMPATIBILITY.md) and [validation](docs/ANDROID_CAPTURE_VALIDATION.md). Keep package filter requests separate from proven application attribution. Never infer live traffic from a device count, a successful link probe, an offline file or a simulated provider. Verify the selected local transport, app and service, use explicit approvals and remove only owned mappings. The two generated APKs in the [lab](scripts/android-lab/README.md) require the owner's installation and Android consent. Keep generated binaries and captures out of Git and the portable image.

## Coordination

The primary agent acts as Director. Delegate only independent scopes with a clear benefit. Cap active subagents at four or the lower session limit. Use medium reasoning for ordinary work and high for critical changes. The project configuration and role definitions in .codex follow the [Codex subagent documentation](https://developers.openai.com/codex/subagents/). Roles inherit session permissions. They do not run automatically.

| Profile | Scope |
| --- | --- |
| director | Priorities, interfaces, integration, verdict and handover |
| client_analysis | Static evidence, streaming archives, provenance and limits |
| network | Netty, transports, logging, lifecycle and test clients |
| protocol | Detection, framing, confidence and decoders |
| desktop_ux | Desktop, accessibility, localization and classic compatibility |
| server_builder | Mock responses and synthetic server scenarios |
| security_qa | Safety review, dependency checks, regression and privacy tests |
| build_release | Wrapper, CI, packaging, licenses and guides |

Assign file ownership before edits. In particular agree on net/http between network and server_builder. Read [storage architecture](docs/STORAGE_ARCHITECTURE.md), [analyzer contracts](docs/ANALYZER_ARCHITECTURE.md) and [actual format coverage](docs/SUPPORTED_FORMATS.md). Preserve project migrations, private exports and the separation between observations and role hypotheses. Use a temporary profile with OPENTHEDOOR_HOME for packaged GUI tests. Run scripts/benchmark.ps1 against a fresh build for capture changes. Keep scripts/LoadCheck.java unchanged for baseline comparisons.

The Director owns cross-package contracts and performs the integrated release check. Concurrent Maven builds must use separate working copies. Summarize changed files, commands, actual outcomes and residual risks.

## Workflow

1. Inspect the working directory, Git state, local tools and active configuration keys. Preserve existing settings, user files and unrelated changes. Never run the user's config for a smoke test.
2. Use generated fixtures under temporary paths. Work offline at runtime and keep network tests on loopback. Never execute an imported client, install a certificate, edit hosts, change firewall settings, bypass protections, push or publish without the relevant authorization.
3. Build from the repository root with JDK 21 and `./mvnw.cmd clean verify` or `sh mvnw clean verify`. Desktop checks require an interactive Windows session and `-Dotd.ui=true`. No JavaFX imports in services. Avoid introducing a second path for CLI behavior.
4. For Windows run `./scripts/package-windows.ps1 -TestDesktop` then `./scripts/test-portable.ps1`. See [test strategy](docs/TEST_STRATEGY.md). Use a new directory for new test inputs. Keep personal archives, reports, preferences and captures out of Git, CI and distribution.
5. Update the changelog, decisions and relevant guides. Record PASS, FAIL or NOT TESTED per gate. Deliver a versioned build, exact location, launch steps, known changes, risks, next task and recommended model and reasoning level. Report failures openly. No remote changes without explicit approval.
