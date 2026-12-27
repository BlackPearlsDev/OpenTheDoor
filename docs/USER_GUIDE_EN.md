# OpenTheDoor 3.0.0-dev.9.1 · Windows guide

**First use** — [One-page quick start](QUICK_START_EN.md). Drop your game, select **Analyse my game**, then **Observe this client**. Check the scope before **Start observation**. For APKs, select the device in Prepare. See [Android setup](QUICK_START_EN.md).

Use **Expert mode** at the top right for the detailed procedures below. Simple mode waits for confirmation after file selection.

## Build a local test server

Open **Servers** and select the Orbite demo. Save it, open the test tab and run the nine cases. Use the simulator to step through READY, PING and INC, or edit the graph to change a reply. All these steps work offline. For a live test, save and validate the changes, then explicitly confirm startup on this PC. Use the displayed loopback port and stop the server after testing.

For a simple server keep the wizard defaults PING and PONG, select TCP with port 0 and create the simulation. The reply should end in 0D 0A. Try a different request and check that the server remains silent. From Protocol Lab you can create a server with no reply actions yet. Choose the behavior yourself. Archived versions and private exports can contain sensitive values. Read the [migration guide](SERVER_MIGRATION.md) and review [V8](CODEX_V8.md) before sharing.

## Understand a message

Open **Protocol Lab** and start the offline demo. The first Beacon is ten bytes. Its first two bytes announce an eight-byte body. Select the name field to highlight Nova in hex. Edit a field, undo the change, then generate a synthetic Beacon. Test all nine samples and compare version 2 with version 1. Two separate validation samples must pass and the expected counterexamples must fail. Each saved test retains its revision and results.

In the packet inspector reveal and select authorized bytes, then open the lab. Define framing, select a body range and create a field. Save before adding the current selection or an inspector group in the test tab. Put different examples in validation. Bind a saved version to the flow to use it on the next inspection. An encrypted or unavailable source cannot be interpreted as clear text.

Private profile files can contain names, constants and descriptions. Import a JSON or ZIP copy from the local library to reuse it in another project. Choose **Export for Codex** for a filtered study and review it before sharing.

## From a client to the first packets

1. Choose **Overview → Analyze an EXE or APK**. Select an authorized local test client. The analyzer reads the file without running it.
2. Open **Observe this client**. Check the proposed target, transport and port. The panel distinguishes a port found in the file from a default inferred from a URL. An endpoint may belong to a secondary service. Check the test configuration if the transport is unknown.
3. For an existing connection choose **Targeted capture** on the appropriate Npcap interface. Use the known numeric IP if available. A port alone can match other applications. Choose **Local test server** only for a client configured to connect to 127.0.0.1 on this PC. For Android, start the guided observation from this screen or import an existing authorised PCAP or PCAPNG.
4. Enable private byte retention only when you need it and have permission. Review the scope, start observation and launch your own test client separately. Opening a server does not redirect traffic. Passive HTTPS and WSS remain encrypted.
5. Wait for the first rows in **Packet inspector**, stop recording and allow saving to finish. Select a row, reveal its bytes and follow a saved TCP stream. Check both directions. The first observed byte wins a conflict. Green or blue shows available bytes, orange marks gaps and pink shows conflicts. Grey marks data outside the first 4,096 indexed ranges. Click the strip to seek.

**Packet inspector → Offline demo** generates 18 frames without any driver. Follow flow 1, select each HTTP request under Structure, use Compare to keep A and compare with B, then search the stream for POST. Flow 13 has two U16_BE records and a GZIP reply. Flow 17 has a five-byte gap. Explore displays statistics for a selection. Annotate links a range to Investigation. Groups keeps sample references for comparison. Each reader page starts at 16 KiB, with up to 1 MiB per explicit selection. Stop at a gap and use the next page arrow to continue beyond it.

The Codex ZIP contains saved results with aliases. An explicit private BIN export writes sensitive bytes separately. Keep the workspace, notes, clipboard and private backups secure.

## Discover communications in five steps

1. In a test project, scan the supplied [discovery-client.json](examples/discovery-client.json) in the game analyzer. You can also start with the example alone.
2. Open **Network Discovery** and the assistant. Choose **Offline example**, confirm the scope and start. No driver is required. The ten generated frames stay in your project.
3. Inspect the two flows and DNS. A reply associates api.game.example with 198.51.100.42 for 120 seconds. A TCP flow reaches that address and HTTP carries the same name.
4. Open the packet and client evidence from the correlations view. Recalculate matches if you scanned the file later. Manual decisions remain separate from automatic signals.
5. Open the map. Drag and choose a destination to inspect the packets. Edge width reflects bytes. Grouping applies to the current page.

### Using your own data

- Import or drop one authorized local PCAP or PCAPNG. The default stores metadata, a reference and a SHA-256 digest. Keep the original in place. Optional copying retains captured frame bytes without duplicating the container. Resume requires the original and a completed initial hash. Restart if cancelled before that hash.
- For live capture on Windows x64, select an interface and an authorized test service port. The optional driver is available from [Npcap](https://npcap.com/). Check scope, filter and limits before confirming. Process attribution provides optional clues. Pausing the view leaves recording active. Stop and wait for saving to finish.
- Open Android diagnostics to check host visibility or import a compatible Android capture. No device settings are changed.
- Review errors, truncation, rejection and losses. Unavailable means unknown. Encryption and messages split across frames can hide names. JSON, CSV and Markdown use aliases and cover the selected recording independent of display filters. Raw PCAP and PCAPNG may contain secrets. Deleting a recording leaves the external original and backups intact.

## Try the network in a minute

1. In **Overview**, select **Try an example**. Approve recording of the example message. This starts a TCP listener on this computer using a free port.
2. In **Network monitor → Data**, select a row and choose **UTF-8**. Check that the received and sent JSON match. **Pause display** leaves recording active.
3. Under **Listeners**, select the server and choose **Test client**. Select **Connect**, enter text without secrets, then select **Send**. Check the reply and elapsed time. Disconnect.
4. Select **New listener**, choose UDP and keep port 0. Save and start the second listener. Both can run together. Try **Diagnostics**, then **Stop all**. Reopening the project restores settings and leaves servers stopped.

Advanced settings include interface, limits, timeouts and TLS. Use 127.0.0.1 for a test on this computer. Other interfaces can expose the service to other devices. For HTTP, define a response before testing its method and path. Missing routes return 404 by default. WS initially uses /ws. For HTTPS or WSS, open **Certificates** to create a local PKCS#12 file or inspect an authorized one. Choose a unique password with 8 to 256 printable ASCII characters. Keep the file and password private. Select this file in the listener settings and supply the password when starting and testing. The sample identity covers only loopback and localhost. The application leaves system trust unchanged.

Use **Connections** to select a peer and review its events. UDP tracks temporary peers. Datagrams can be lost before receipt. **Data** reads stored bytes in 4 KiB pages and formats JSON or XML up to 64 KiB. Text pages may split a character. HEX shows each exact byte. A suggested format remains a hypothesis. From **Endpoints**, prepare a local listener or associate a session with a hypothesis. Link a data row to that investigation. Only the user confirms or refutes a hypothesis.

## First analysis

1. Right-click the ZIP, select **Extract All** and open the **OpenTheDoor** folder. Keep the app and runtime directories next to the executable.
2. Double-click **OpenTheDoor.exe**. Java is bundled. No port opens on startup.
3. Use **Français** or **Light** at the bottom left to change the language or appearance. Preferences live in the Windows user profile under `.openthedoor/desktop.properties`.
4. Select **Try a sample**. The app builds a small synthetic ZIP and runs the same scanner used for your files. Expect three URLs and three domains. No address is contacted.
5. In **Summary**, search for `wss://`. Select the result and click **Inspect evidence**. Select a row to see its source, encoding and position when available.

## Analyze an authorized file

Select **Game analyzer → Choose file** or drop a file. Analysis starts immediately. Readers are chosen from the contents. Imported programs are never run. Use **Cancel** to interrupt processing. Completed scans appear in project history. Matching file hashes and settings allow earlier results to be reused.

- **Summary** shows the format, original processing time and first sources. An unknown engine is a valid result. An address may come from documentation or a secondary component. Isolated short fragments in unknown binary files may occur by chance. Use the checkbox in the summary to include them. They remain available in Endpoints and Evidence.
- **Files** lets you explore nested archives. Select a file to see its sizes, SHA-256 and limited previews. Filter by configuration, manifest or library. Partial files can contain additional information.
- **Technologies** groups engine, library and protocol clues. Look for an independent second source. A class name alone cannot establish communication.
- **Strings** pages through readable text. Normal search ignores case. Regular expressions allow up to 128 characters with no braces or backreferences. CSV omits values unless explicitly requested. Exported values could contain secrets.
- **Evidence** shows observations. **Pin evidence** creates a linked hypothesis with unknown status. Give it a name and add notes.

## Understand the summary

A finished task list means the planned work ended. Structural coverage describes how many files yielded readable structures. Recognized-only files count as unsupported. String searches may still identify leads there. An omitted field or a limit may hide other clues. Missing results are inconclusive.

1. Review the name, version and potential technologies. Check individual manifests if multiple identities conflict.
2. Open **Guide and limits**. Look at important files and possible roles. Check **Evidence** for doubtful fragments, including short strings surrounded by binary data.
3. Follow a proof to its source file. Byte offsets start at zero in the decompressed file. Some locations cover the whole field. A possible role is a hypothesis. Session observations and personal notes have separate origins.
4. To cross-check the name and version of a trusted APK, open **Analyzers**. The installation guide is available there. Check the local SDK, publisher and fingerprint before authorizing the next analysis. Optional AAPT2 reads a reduced copy in a temporary directory. Look for `aapt2` in the evidence. Successful checks can come from cache. Multi-APK archives use the built-in readers.

## Continue an investigation

1. In **Investigation**, select a hypothesis or click **New hypothesis**, enter a title, then **Save**.
2. Select **Add evidence** and choose a scan. Search for a term, hold Ctrl to select several rows, then **Link selection**. Repeat with another scan. You may link an existing session manually. This does not verify the origin of its traffic.
3. Save your explanation and judgement. **Timeline** records changes. In **Endpoints**, you can also correct a category and give a reason.
4. Scan another version in the same project. In **Compare versions**, choose A and B, then compare. Select a change for both values. Different settings can also explain differences.

**Export report** offers Markdown, HTML, JSON and CSV. Use a new filename. Addresses, file names and free text are withheld. File hashes and sizes remain visible. Legacy project summaries and CLI reports may include paths and addresses.

**Expert mode** changes subsequent scans until you switch projects or close the application. Select analysis families, set resource limits or add one rule per line such as `example.test=API`. Defaults allow 1 GiB input, 512 MiB per entry, 1 GiB expanded overall, two nested levels below the root, 20,000 entries and 10,000 strings. Streaming text can go beyond the first 16 MiB used for structural analysis. Encrypted, split and ZIP64 archives are unsupported. Recognized files may be partial. IL2CPP metadata support covers selected layouts of versions 24, 27, 29, 31 and 112. The tested 112 layout comes from Unity 6000.7.0f1 WebGL.

Previews, strings, notes and paths are stored locally in plain text. Keep the workspace and backups private. When possible, keep a backup made with the previous version before opening an older project. Before an in-place migration the app creates and checks a private copy under `backups`. Keep enough free space for a second copy. If the backup fails, the project stays unavailable and its schema remains unchanged. Migration to schema 8 is automatic. Older versions cannot open the new schema.

## Return to a project

The app creates a first project and reopens the most recent project automatically. In **Projects**, select **New project** or **Edit** to set a name, notes and hypotheses. Stop the listener and let any pending tasks finish before selecting another project and choosing **Open**.

- **Copy settings** creates an empty project with the same quick start configuration and quota. **Archive** keeps all data. Select the archived project and **Reopen archive** to use it again. Confirmed deletion is permanent.
- **Files and reports** keeps references and fingerprints. Select **Locate…** to reconnect a moved file. Its SHA-256 must match. Original files stay separate and are never deleted. The built-in sample leaves no client file.
- **Endpoints** brings discoveries together. Search by address, source file or annotation. Open a row to inspect sources, change a category or save a note. Later scans add evidence and keep your edits.

## Test a local connection

1. In **Diagnostics**, select **Test port** for 8080. Try 8081 if busy. A successful check is temporary.
2. In **Network monitor → Quick start**, select **HTTP/1.1**, enter the same port and keep the supplied mock directory. Only select a folder dedicated to public test files.
3. Select **Start listener**. Open the [example response](http://127.0.0.1:8080/default.json) in a browser. Adjust the port if necessary. Look for “request received by OpenTheDoor”.
4. Request a missing file and expect 404. Check the totals and select **Stop listener**. Browsers may also request an icon.

The listener accepts local clients on this computer only. TCP receives data without replying. A read can contain part of a message or multiple messages. HTTP counts body bytes. If incomplete logs increase, slow down the test client and repeat. HTTP is plaintext even on port 443. Use a managed listener with a local certificate for HTTPS or WSS.

ADB and Npcap are optional. Requested diagnostics may list devices through an already running local ADB daemon.

## Read a capture

Each desktop listener run creates a session. By default only metadata and lengths are recorded. For an authorized test, enable raw recording before starting. This choice resets on stop. Raw HTTP data includes only the bodies. A TCP read can span message boundaries.

If a warning appears, slow down your client. Stop the listener, wait for the pending count to reach zero and check the incomplete and rejected counts. An interrupted session may have lost an unknown number of queued events. If the disk is full, make space before starting another session.

Use **Sessions** to find, sort, filter or rename a session and read events by page. Select a row and choose **Compare**, then repeat for a second row. The session ZIP includes statistics and an event table. Including recorded bytes requires an extra selection. Raw data may contain secrets.

## Back up and share

In **Projects → Storage and transfers**, **Change workspace** opens a different folder and leaves the old one in place. The default folder is `%USERPROFILE%\.openthedoor\workspace`. Use a private local disk outside the application. **Check integrity** verifies storage. **Reclaim space** compacts remaining data after manual deletion. The default limit per project is 4 GiB. Keep free space for working files and backups. No session is automatically deleted.

- **Export project** writes a private, unencrypted backup including recorded data. **Import project** restores an independent copy. Use trusted backups only. Client archives remain separate.
- **Export settings** and **Import settings** transfer mode, port and limit into a new project. Always choose a fresh output filename.
- **Export for Codex** creates a 75-file local V8 ZIP with a manifest, latest inventory, evidence, address aliases and counts of differences between the two latest detailed scans. It excludes free text, names, paths, clients and raw captures. The network summary includes transports, counts, checks, hypotheses and integrity. Stop listeners and captures and review before sharing. Nothing is uploaded automatically.

## Existing configurations

**Classic editor** opens the separate English editor for advanced settings, TCP proxy and legacy reports. To reuse a profile, keep a backup and place a copy of `config.properties` in the launch directory alongside your test folders. Review older settings before starting. Some may open access to other devices or record private data. Running a scan or listener in the classic editor saves the form.

In **Storage and transfers**, **Use old mode and port** reads a local listener profile. JavaFX retains local access only and leaves raw recording disabled. For upgrades extract to another folder and keep your own files, reports and settings separate. This development build is unsigned.
