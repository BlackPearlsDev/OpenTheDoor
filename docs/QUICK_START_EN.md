# Read your game’s messages

Extract the entire ZIP and open **OpenTheDoor.exe**. Java is included. Select **English** at the bottom left if needed. The default workspace is **My messages**.

1. Drop the APK, EXE or game folder at the top. Click **Analyze and observe**. Analysis stays on this PC and the game remains closed.
2. Check the target app and device or the suggested address and port before the first observation. To read content, choose **In-depth message analysis**. This saves available bytes locally and can include private information. **Connection information** keeps metadata only. Discarded bytes cannot be recovered later.
3. Start only with permission for the displayed scope. Wait for the prompt, then launch the game yourself and perform an online action.
4. Select a row to read available content below. Check the application, direction and remote server. Details explain where the name came from. Raw bytes are optional. Encrypted content stays protected. Click **Stop** when done.

Use the application and format filters or search the current page. An uncertain name carries a question mark. The unverified count reveals messages with uncertain ownership. Freeze the view to read earlier pages while recording continues. Return to live results when ready. Keep the default filtered export when sharing. Selected readable values may contain secrets.

**Try again** starts another observation in one click for the same approved scope and recording choice while the window remains open. Use **Change** to review them. Changed targets and new launches require approval. **Previous sessions** reopens saved data without starting the network.

## NoxPlayer

Start Nox. Choose **Check my emulators** if needed, select the device and check the package and version. If missing, **Install my game** asks you to confirm the APK. For a split game, install the complete application through its official source.

If needed, choose **Set up Android observation** and approve installation on the device. If the store fails, **Without Google Play** opens the official release page on GitHub after approval. Check the emulator again from OpenTheDoor.

Use an authorized test instance without a competing VPN, blocking or forwarding rules. Choose **Start observing my game**. Tap **Allow** in PCAPdroid and **OK** if Android requests a local VPN. Wait for the prompt before opening the game. Confirm shutdown if requested and check that the VPN has stopped. No manual capture file transfer is needed.

## Check what arrived

Open **Diagnostics** to compare received, accepted, rejected and saved frames for the whole recording with reconstructed flows, empty frames and rows visible on this page. Several frames may form one message. A shortened preview leaves the stored bytes intact.

Select an unknown application and open **Details**. UID −1 means PCAPdroid lacked an owner. On Android 9 and earlier, OpenTheDoor also checks recent connections for the selected UID over ADB during authorized observation. A question mark indicates uncertainty. Requesting the game filter alone cannot identify each frame. Use a test device.

**Connection reset before any message** means a TCP opening attempt received a reset. Check that the server is running and that the installed client uses the intended address and port. The row represents an attempt with zero application bytes.

Suggested boundaries can expose a readable document inside a stream. Other blocks may remain binary. For TLS, compare visible endpoints and times with your own test server log.

## If the list stays empty

Open **Diagnostics** during observation. A local listener only receives traffic already directed to this computer. Windows observation may include multiple applications using the same destination. Use **Raw packets** to inspect all stored events. Choose **Try the demo** on the initial screen to use generated local data.

[Full guide](USER_GUIDE_EN.md) · [Technical notes in French](AUTOMATIC_PACKET_ANALYSIS.md)
