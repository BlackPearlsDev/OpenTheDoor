# OpenTheDoor 3.0.0-dev.1 · Windows guide

## First run

1. Right-click the ZIP, select **Extract All** and open the **OpenTheDoor** folder. Keep the app and runtime directories next to the executable.
2. Double-click **OpenTheDoor.exe**. Java is bundled. No port opens on startup.
3. Use **Français** or **Light** at the bottom left to change the language or appearance. Preferences live in the Windows user profile under `.openthedoor/desktop.properties`.
4. Select **Try a sample**. The app builds a small synthetic ZIP and runs the same scanner used for your files. Expect three URLs and three domains. No address is contacted.
5. Search for `wss://`. Select the remaining row and choose **Copy address**. The right column shows where the address first appeared.

## Analyze an authorized file

Drop one file onto the overview or select **Choose archive**. The scanner treats APK, XAPK, APKS, APKM, AAB, ZIP and JAR as classic ZIP containers. It never runs their contents. Cancel to stop a scan. The latest successful results stay in memory until you close the app.

Click a header to sort. An address may come from documentation or an unused SDK. A string alone cannot confirm a connection. Use SHA-256 to compare file content.

**Export Markdown** creates an English summary readable in Notepad. Choose a separate .md file. The report covers the whole scan regardless of search and shows up to 40 URLs, 25 domains and 30 paths, with omissions indicated. URL user information, queries and fragments are stripped. Review remaining names, paths and addresses before sharing.

Encrypted, split and ZIP64 archives are unsupported. Defaults allow a 1 GiB input, 512 MiB per entry, 1 GiB expanded overall, two nested levels below the root and 20,000 entries. The 20,000 finding cap marks results as partial if reached. For read errors, check the format, permissions and size.

## Test a local connection

1. In **Diagnostics**, select **Test port** for 8080. Try 8081 if busy. A successful check is temporary.
2. In **Local listener**, select **HTTP/1.1**, enter the same port and keep the supplied mock directory. Only select a folder dedicated to public test files.
3. Select **Start listener**. Open the [example response](http://127.0.0.1:8080/default.json) in a browser. Adjust the port if necessary. Look for “request received by OpenTheDoor”.
4. Request a missing file and expect 404. Check the totals and select **Stop listener**. Browsers may also request an icon.

The listener accepts local clients on this computer only. TCP receives data without replying. A read can contain part of a message or multiple messages. HTTP counts body bytes. If incomplete logs increase, slow down the test client and repeat. HTTP is plaintext even on port 443. HTTPS, WSS and decryption are unavailable.

ADB and Npcap are optional. Detection checks local files only. The app does not start passive capture, connect to emulators or change Windows settings.

## Existing configurations

**Classic editor** opens the separate English editor for advanced settings, TCP proxy and legacy reports. To reuse a profile, keep a backup and place a copy of `config.properties` in the launch directory alongside your test folders. Review older settings before starting. Some may open access to other devices or record private data. Running a scan or listener in the classic editor saves the form.

JavaFX keeps these options separate, listens only on this computer and never stores raw bodies. For upgrades extract to another folder and keep your own files, reports and settings separate. This development build is unsigned.
