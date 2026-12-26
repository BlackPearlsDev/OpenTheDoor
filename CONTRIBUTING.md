# Contributing

Start with [AGENTS.md](AGENTS.md) and [SECURITY.md](SECURITY.md). Use a maintained JDK 21. The first wrapper build requires access to Maven Central. Runtime use is local.

| Task | Windows PowerShell |
| --- | --- |
| Verify Java | `java -version` |
| Build and test | `./build.bat` |
| Interactive JavaFX checks | `./mvnw.cmd "-Dotd.ui=true" clean verify` |
| Run the new desktop | `./OpenTheDoor.bat` |
| Portable release check | `./scripts/package-windows.ps1 -TestDesktop` then `./scripts/test-portable.ps1` |

For POSIX development, use `sh build.sh`. Windows x64 is the validated distribution target. Import the POM into an IDE to resolve current dependencies. The legacy Eclipse metadata is machine-local.

Use focused changes with a synthetic regression test, update both language bundles and explain any compatibility change. Respect package ownership and explicit lifecycle management. Keep generated data under target or out. Never check in client files, private settings, screenshots of real traffic, captures or reports. Review the dependency tree, advisories, licenses, packaging allowlist and test reports before release. Local CI configuration does not authorize remote execution or publication.
