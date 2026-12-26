# Changelog

## 3.0.0-dev.1 · 2026-12-26 · Phase 00.1

- Added a bilingual JavaFX desktop, local diagnostics, theme preferences, synthetic example, searchable evidence table and live listener counters.
- Added shared services, JDK 21 Maven wrapper build, JUnit, Windows CI and an executable portable image with its own runtime.
- Expanded ZIP-family scanning to nested archives, UTF-16 ASCII-compatible strings, WS/WSS, bare domains, first source and SHA-256. Added explicit budgets, safe output and cancellation.
- Replaced game-specific ranking rules, single-byte protocol guesses, synchronous raw logging and HTTP binary text conversion. Removed seven superseded Java classes omitted by the historical builds.
- Kept the classic English editor under `--ui` and the established CLI modes. The active development JAR now lives under target with its sibling lib folder.
- Changed defaults to loopback and no raw recording. Unknown routes return 404. Unsafe report targets and invalid settings fail early. Classic raw recording can still include sensitive payloads.

See [audit](docs/AUDIT_00_1.md) for before-and-after evidence and [delivery](docs/DELIVERY_00_1.md) for outstanding work.
