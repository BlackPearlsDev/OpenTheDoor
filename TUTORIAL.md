# First local experiment

Use the [Windows guide](docs/USER_GUIDE_EN.md) or [guide français](docs/USER_GUIDE_FR.md) to start. This demonstration needs no game client.

1. Choose **Try a sample** on the overview. Search for `localhost`. The URL in the sample is a string in a generated ZIP. No connection has been attempted.
2. Open **Diagnostics** and test port 8080. Choose another available port if needed.
3. In **Network monitor → Quick start**, select HTTP/1.1 and start on the chosen port. The bundled mocks folder includes `default.json`.
4. Request [the local example](http://127.0.0.1:8080/default.json) from a browser on the same PC. If needed, use the alternative port. The first request returns JSON. An absent path returns 404. Stop the listener.
5. Create a separate empty test folder containing only a file named `index.json` with the text `{"state":"ready"}`. Choose that folder and start again. Request the root path. The file backs this route only. Stop the listener when finished.

Quick start logs TCP reads without replying. Use **Overview → Try an example** for a managed TCP echo test. The [CLI reference](docs/CLI_REFERENCE.md) covers raw test data, custom mock paths and the TCP proxy. The [protocol guide](docs/PROTOCOL_ENGINE.md) explains what observations mean. Do not expose private files or change machine-wide settings for this experiment.
