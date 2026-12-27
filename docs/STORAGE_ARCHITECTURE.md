# Persistent storage in 3.0.0-dev.9.5

## Schema 12

`capture_diagnostics` holds nonnegative totals by capture and metric. Deleting a capture removes its counters. Flush and finish record snapshots. A read during activity can include frames awaiting commit. The final snapshot distinguishes queue admission, stored frames, extension failures, excluded UID ranges and independent socket correlations. Historical sessions have no new metrics. The diagnostic reader identifies them explicitly and counts only available evidence. No historical owner or missing payload is synthesized. The original source frames and identities remain unchanged. Preserve the verified pre-upgrade backup to reopen in older releases.

## Schema 11

The migration adds `capture_identity` with a composite foreign key to `capture_packets` and cascading deletion. [Device, application name, attribution source, confidence, side and time](APPLICATION_IDENTITY.md) share the packet transaction. The new table starts empty for historical projects. Older Windows samples retain their original semantics. The default simple export never copies this table. Keep the verified backup before opening a project with an older release.

## Schema 10

[Server migration](SERVER_MIGRATION.md) adds five tables to the existing project database. A revision holds the graph, embedded profile snapshots, variable definitions, state list and synthetic test inputs. A report references the immutable revision. The final live report and optional persistent values share one transaction. Each start uses temporary listener slots and ordinary V2 session records. Resetting simulation data leaves packet evidence untouched.

## Schema 9

[Protocol Lab migration](LAB_MIGRATION.md) adds six tables for private versioned definitions, corpus and interpretation. Historical results reference immutable sample ids. Removed samples referenced by earlier reports stay private until profile deletion. External data still needs its verified original to decode again. Only explicit copies go through the local protocols folder. No persistent derived cache.

## Schema 8

The [inspection model](PACKET_INSPECTOR.md) adds seven tables. Existing data remains in place after verified backup. Derived summaries, profiles and proof-bound references contain no second copy of reconstructed streams. Scratch bytes live under the private workspace while a stream is open. Do not copy or sync this directory during inspection. Read the [migration check](SCANNER_RESTART_00_7.md) and [reassembly limits](TCP_STREAM_RECONSTRUCTION.md).

## Schema 7

[Verified migration](DISCOVERY_MIGRATION.md) adds captures, interfaces, packets, flows, DNS, TLS, processes, name records, issues, matches and reviews. Source metadata and statistics belong to captures. References point to external files and offsets. Optional byte retention uses one BLOB per frame. A private backup includes that data and retains external references. A new workspace cannot retrieve missing originals. [Batch boundaries and failure handling](CAPTURE_ENGINE.md).

## Workspace ownership

The JavaFX desktop keeps preferences in `~/.openthedoor/desktop.properties`. An explicit `OPENTHEDOOR_HOME` replaces that profile directory. Existing theme, language and unrelated preference keys survive updates. The desktop adds the selected workspace path and an active project ID per workspace. A previous profile without a workspace key uses the adjacent `workspace` directory. The listener settings import reads a legacy properties file and takes only the supported local mode and port. It never starts a listener.

Select a private local folder in Projects. Changing folders switches workspaces and leaves the previous one in place. Keep the folder outside build outputs, the application installation and cloud synchronization folders. SQLite depends on reliable locks and local files. Moving or replacing the application preserves the separately stored profile. Moving a closed workspace requires selecting its new location, and the preferred project is keyed by location.

| Workspace path | Contents |
| --- | --- |
| `.openthedoor.lock` | One exclusive file lock for the desktop process. The presence of the file alone says nothing about lock ownership. |
| `projects/<uuid>/project.sqlite` | One database per project, including settings, references, notes, reports and session data. |
| `project.sqlite-wal`, `project.sqlite-shm` | SQLite working files beside the database. Leave them in place. A WAL can contain committed changes. |
| `backups/` | Suggested destination for private full database snapshots. |
| `exports/` | Suggested destination for portable settings and review archives. |
| `reports/` | Space for separately saved reports. The analysis history lives inside the database. |
| `tmp/` | Staging directories for new projects and restores. |

Project names are labels. Only canonical UUIDs select project folders. Storage rejects links and special files on managed database paths. A unique staging folder holds creation or restore work until it succeeds. The store requests an atomic directory move where the filesystem supports it. A failed operation cleans up only its own known staging files. After an abrupt termination, abandoned staging files may remain. Treat these as private data.

`ProjectStore` owns the lock and validates project identity. Calls are blocking and the desktop schedules database work off the JavaFX application thread. Each capture writer has its own connection. ProjectWrite serializes local write transactions fairly by database path before SQLite starts its busy timeout. A bounded set of locks can also serialize unrelated files that share a stripe. The lock never covers network I/O or waiting for the queue. Read-only queries continue on their own connections. CLI and classic compatibility logging keep their existing separate output paths.

## SQLite and migration policy

Connections use foreign keys, a five-second busy timeout, `trusted_schema=OFF` and `synchronous=FULL`. The workspace requires [SQLite WAL mode](https://www.sqlite.org/wal.html). Readers can use a committed snapshot during capture. SQLite serializes writers, so expensive operations such as compaction belong outside a capture. No transaction spans separate projects.

The database header carries application ID `0x4F544444` and `PRAGMA user_version`. The migration runner applies missing schema steps and advances the version in the same transaction. An error rolls back all pending steps. Existing files with a foreign application ID, an unsupported version or unexpected active schema objects are unavailable. The application preserves these files and reports the number of unavailable projects.

| Version | Tables and relationships |
| --- | --- |
| 1 | `projects` holds one identity, creation and modification times, archive state, description, listener settings and quota. `notes` separates observations from hypotheses. `diagnostics` stores dated check results. |
| 2 | `artifacts` stores the absolute client path and SHA-256. `analysis_runs` references the artifact when present. `reports` contains one Markdown snapshot per run. `findings` links each run and source to a deduplicated `endpoints` row. |
| 3 | `sessions` owns `connections` and `network_events`. Both children use composite primary keys and cascade on explicit session deletion. |
| 4 | `research_cache` owns inventory, observations and inferred roles. `research_runs` links new detailed runs to content. Hypotheses, evidence links, recording links and a revision history stay local. |

Schema 5 adds source module and version columns to observations, plus lookup indexes for existing roles and manual corrections. Empty producer columns mean that the source version was never recorded. Historical records remain immutable. New guesses may refresh a previously inferred project category only in the absence of an edit or note. Repeated analyses preserve recorded corrections even with empty notes.

Schema 6 adds listener_settings, listener_sessions, event_details, peer_details, inquiry_events and listener_checks. The settings include local file references and mock data. Passwords and private keys remain outside SQLite. Event details retain a format hint, confidence, reason and alternatives. A peer and an observation each have one detail row in V2. A disabled recording still saves metadata. See [migration results](NETWORK_MIGRATION.md).

Before upgrading schemas 1–5 in place the application uses VACUUM INTO to prepare a private, version-preserving snapshot under backups. Integrity and foreign keys are checked, including recorded event accounting for schemas 3 and later. Snapshot failure leaves the project unavailable without migration. Restoring a backup migrates a separate staging copy. Keep the old image with the snapshot to roll back. Never replace an open database. Original summaries, preferences and recordings remain available. Only newly enriched readings have an inventory. Reusing the same content and policy writes a new dated journal entry referencing immutable results. See the [evidence model](EVIDENCE_MODEL.md). Keep a private backup for downgrade purposes.

Times use Unix milliseconds. The session start index supports chronological queries. Keys on `(session_id, seq)` and `(session_id, id)` order events and connections within each session. The endpoint value is unique. Category, domain, discovery time and reverse endpoint-to-run lookup are indexed. Paged queries limit results to 1,000 rows and use fixed sort expressions. Complete, contiguous sessions seek directly to the first sequence of each requested page. Substring filters and large offsets in incomplete sessions can still scan rows.

## References and analysis history

The scanner reads the selected client file. Short previews and observations are stored in clear text. Persisting a result stores its digest and location without copying the file. A new digest at the same path creates a separate artifact version. Repeated scans of the same version share that reference. A built-in example creates a run without retaining its temporary input.

A scan commits its artifact, run, findings and report as one unit. Prepared batches contain up to 256 findings. Each distinct source per endpoint and run remains queryable. The endpoint keeps its first discovery time, evidence, confidence and any user edits to classification or annotation. A later scan adds sources without replacing those edits. Explicit URL ports are optional. A URL scheme supplies a transport hint and a bare domain has unknown transport. Static evidence does not establish a connection.

Verify streams the referenced file through SHA-256. Relink changes the reference only after a digest match. Missing originals leave the analysis and report history intact. The original client remains outside the scope of archive, delete, backup and restore operations.

## Capture consistency and recovery

The stable reference to a recorded body is the pair of session ID and sequence number. The optional BLOB lives in the event row. This keeps metadata, bytes, connection transitions and progress counters in the same SQLite transaction. Raw recording is opt-in. The metadata-only mode stores a null BLOB and retains the observed byte count. In raw mode an empty body is a zero-length BLOB. An HTTP body excludes headers. A TCP read can contain part of a message or several messages.

No separate segment files or duplicate hex dumps are needed by the project store. Session lists and event pages exclude BLOB content. Backups and explicit raw exports can require significant additional space. See [capture benchmarks](CAPTURE_BENCHMARKS.md) for measured conditions and binary verification.

The application reacquires the workspace lock before recovering projects at startup. A previously active session becomes `INTERRUPTED`. Selecting a project during normal use does not run recovery again. SQLite can recover committed transactions. Events still queued in memory at a crash, unknown losses and unknown end times cannot be reconstructed. Treat interrupted counters as evidence of persisted progress only.

The integrity command checks SQLite structures, foreign keys and project identity. It reconciles session counts with event and connection rows, recorded byte totals, raw body presence and lengths. It allows sequence gaps after rejections. These checks detect inconsistent records. They cannot detect every same-length byte substitution. Independent fixture digests are part of the capture tests.

## Space and maintenance

The default quota is 4 GiB. A positive value ranges from 16 MiB through 1 TiB and zero disables the project limit. Project edits and capture batches check live SQLite bytes before commit using `(page_count - freelist_count) * page_size`. An excessive batch rolls back and the writer signals failure. No quota action removes older sessions.

The disk indicator measures the main database and any WAL, shared-memory and journal files present at the time of measurement. Free pages, sidecars, temporary work, exported reports and backups require disk headroom beyond the logical quota. The indicator excludes output files and original archives. Leave additional free space for snapshots and `VACUUM`.

- Archiving retains every row. Reactivating restores the project to the active list.
- Compaction requires an idle project. It uses `VACUUM` and requests a truncating WAL checkpoint. It retains all live data.
- Session deletion removes the selected session and its dependent rows after confirmation. Project deletion refuses active sessions and unexpected contents in the project directory.
- Capture retention is manual. Removing a database does not guarantee secure erasure of recoverable disk blocks or other copies.

## Backup, restore and sharing

| Operation | Data boundary |
| --- | --- |
| Duplicate configuration | New UUID and name, same local listener mode, port, mock directory and quota. History and notes start empty. |
| Portable JSON | A strict, size-limited profile contains the format tag, mode, port and quota only. Import creates a new project with no local mock path. |
| Private SQLite backup | `VACUUM INTO` produces a standalone snapshot. The application verifies integrity before publishing the chosen new file. This contains private metadata, paths, notes, reports and any recorded BLOBs. |
| Restore | The application copies a standalone backup into staging, migrates it, compares its schema with a fresh database and verifies integrity. It assigns a fresh project UUID, updates session ownership and marks any active session interrupted. The source and existing projects remain intact. |
| Export for Codex | A review ZIP uses anonymous endpoint labels, selected categories and summary counts. Client files, local paths, private free text and bodies are excluded. |
| Session export | The default ZIP contains summary and event metadata. Including available raw bodies requires explicit selection. |

Use private backups only from trusted sources. Databases and backups are unencrypted. Store them on protected local storage. Never share a database as a public report. After a restore, check the selected local mock directory and relink moved inputs before resuming work. A private backup is the full project transfer format. Portable JSON transfers settings only.

## Verification

[ProjectStoreTest](../src/test/java/openthedoor/storage/ProjectStoreTest.java) uses generated temporary projects, synthetic archives and binary fixtures. It covers restart, exclusive ownership, version migration and rollback, profile privacy, unsafe imports, evidence history, relinking, quota rollback, binary consistency, backup and restore. Run it from the repository root with JDK 21 using `./mvnw.cmd -Dtest=ProjectStoreTest test` on Windows or `sh mvnw -Dtest=ProjectStoreTest test` elsewhere.

[RecoveryTest](../src/test/java/openthedoor/storage/RecoveryTest.java) runs a separate child JVM. The two-process test on Windows with JDK 21.0.13.1 exercised an abrupt exit. A synthetic writer committed one five-byte event, began a second transaction with a 4 MiB event and halted without closing SQLite or releasing the workspace lock in application code. The WAL contained 2,463,792 bytes before and after the halt. A second JVM acquired the workspace, found exactly the first event with matching bytes, recovered the session as `INTERRUPTED` and passed the integrity check. This test covers a process exit. Physical media failure and a Windows reboot were not tested.

A separate integration run passed synthetic TCP reads and HTTP bodies directly to the session logger in both recording modes. A private backup was restored under a new project ID. After deleting the original synthetic project, the restored database passed integrity checks with four sessions, 20,004 events, 80,006 observed bytes and zero missing events. Every one of the 10,000 retained TCP bodies matched its fixture sequence. This exercise covers storage integration without measuring socket throughput.
