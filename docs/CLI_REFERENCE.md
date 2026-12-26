# Command-line reference · 3.0.0-dev.5

## Managed project listeners

Close the desktop first. Run `OpenTheDoor-cli.exe --network <workspace> <project-id>` to list configuration IDs, transports and requested ports without listening. Use the project UUID from its directory under projects. Opening an older workspace follows the same verified migration procedure as the desktop. Add one or more listed IDs to start those local listeners. This CLI command accepts loopback only, records metadata only and prompts for each PKCS#12 password on an interactive console. No password argument is supported. Enter or end of input stops all and flushes accepted writes. Check the printed status and session counters. Historical properties workflows remain separate.

In the extracted Windows application directory use `OpenTheDoor-cli.exe`. The source-build equivalent is `java -jar target/OpenTheDoor.jar` with target/lib beside the JAR.

```text
OpenTheDoor-cli.exe --version
OpenTheDoor-cli.exe --help
OpenTheDoor-cli.exe --doctor [port]
OpenTheDoor-cli.exe --cli [config.properties [host [port]]]
OpenTheDoor-cli.exe config.properties [host [port]]
OpenTheDoor.exe --ui [config.properties]
OpenTheDoor.exe --desktop
```

No arguments opens JavaFX. The classic editor also accepts `--legacy-ui`. The doctor briefly binds and releases a loopback TCP port, default 8080. A missing optional tool is informational. A busy port, unreadable explicit configuration, invalid setting, scan error or bind failure returns nonzero. Stop CLI listeners with Ctrl+C. The classic editor controls its own child process. A forced stop can interrupt writes.

`--cli` without a file uses config.properties in the working directory if present, otherwise private TCP defaults. Passing a missing file explicitly is an error. Arguments override host and port in memory. Paths are relative to the process working directory. Java properties syntax applies. Use forward slashes or escaped backslashes in Windows paths. Unknown keys survive classic saves. Comments and ordering can change.

| Property | Default | Meaning |
| --- | --- | --- |
| mode | auto | auto, tcp, listen, tcp-listen receive TCP. http or http-listen serve local files. proxy or tcp-proxy forward TCP. apk or apk-scan analyze. ui or desktop open Swing for compatibility. |
| host / port | 127.0.0.1 / 8080 | Bind address and port, 1–65535. An explicit wildcard allows remote clients. |
| targetHost / targetPort | empty / 80 | Authorized test destination for proxy mode. Must be distinct from the listener. |
| mockDir | mocks | Dedicated public fixtures only. / maps to index.json. Unknown route 404. |
| defaultHttpStatus | 200 | Response for a found file, 200–599. |
| defaultHttpContentType | application/json with UTF-8 | Fallback MIME type. Recognized extensions override it. |
| savePackets / logDir | false / logs | Opt-in binary and text records plus summary.md per session. Can contain secrets. |
| maxPrintableBytes | 4096 | Preview length 0–65536. Does not limit binary records. |
| apkPath | game.apk | Local client file or supported archive. The historical property name remains valid. |
| scanOutput | reports/apk-scan-report.md | UTF-8 summary. Choose .md, .markdown or .txt, separate from input and config. |

Example scan profile

```properties
mode=apk-scan
apkPath=sample.zip
scanOutput=reports/sample.md
```

Example HTTP profile

```properties
mode=http-listen
host=127.0.0.1
port=8080
mockDir=mocks
savePackets=false
```

Example proxy profile for a synthetic local test server that you control on port 9090

```properties
mode=tcp-proxy
host=127.0.0.1
port=8080
targetHost=127.0.0.1
targetPort=9090
savePackets=false
```

JavaFX owns the persistent project workspace. CLI and Swing retain the original independent console and optional recording directory. A console line confirms output to the stream only. When the writer is saturated, check warnings and the final incomplete or rejected count. No automatic pruning is performed.

The CLI uses the offline analyzer with the default profile and a compatibility Markdown summary. It can include host names and paths. Review before sharing. The JavaFX expert panel controls desktop analysis limits and rules. There is no CLI switch for them yet. The [protocol matrix](PROTOCOL_ENGINE.md) lists the evidence available in each mode.
