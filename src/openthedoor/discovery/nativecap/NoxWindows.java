package openthedoor.discovery.nativecap;

import com.sun.jna.*;
import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.HexFormat;
import java.util.Optional;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Local Windows x64 hints only. Socket ownership identifies a VM endpoint, never a game. */
public final class NoxWindows {
    private NoxWindows() {}

    private static final String UNINSTALL = "SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\Nox";
    private interface Trust extends Library {
        int WinVerifyTrust(Pointer window, Pointer action, Pointer data);
    }

    /** Fixed machine registration only. No user-supplied paths, PATH search, elevation or installer execution. */
    public static Optional<Path> installation() {
        if (!WinApi.supported()) return Optional.empty();
        try (var buffer = new Memory(8192)) {
            for (int view : new int[]{0x20000, 0x10000}) {
                int status = WinApi.registry().RegGetValueW(Pointer.createConstant((long)0x80000002),
                        new WString(UNINSTALL), new WString("DisplayIcon"), view | 2,
                        null, buffer, new int[]{(int) buffer.size()});
                if (status != 0) continue;
                String icon = buffer.getWideString(0).strip().replaceFirst(",\\s*-?\\d+$", "");
                if (icon.startsWith("\"") && icon.endsWith("\"") && icon.length() > 2)
                    icon = icon.substring(1, icon.length() - 1);
                Path path = Path.of(icon).resolveSibling("Nox.exe");
                if (!path.isAbsolute() || path.toString().startsWith("\\\\") || !path.equals(path.normalize())
                        || !path.endsWith("Nox\\bin\\Nox.exe") || !WinApi.fixed(path.getRoot())) continue;
                Path current = path.getRoot();
                for (Path segment : path) {
                    current = current.resolve(segment);
                    var info = Files.readAttributes(current, BasicFileAttributes.class, NOFOLLOW_LINKS);
                    if (info.isOther() || info.isSymbolicLink() || !current.equals(current.toRealPath()))
                        return Optional.empty();
                }
                if (Files.isRegularFile(path, NOFOLLOW_LINKS) && signed(path)) return Optional.of(path);
            }
        } catch (IOException | RuntimeException | LinkageError unavailable) { /* voluntary manual start */ }
        return Optional.empty();
    }

    /** WinTrust Authenticode V2 with cache-only chain retrieval. Windows SDK WINTRUST_DATA, x64. */
    private static boolean signed(Path path) {
        try (var name = new Memory(2L * (path.toString().length() + 1));
             var action = new Memory(16); var file = new Memory(32); var data = new Memory(88)) {
            name.setWideString(0, path.toString());
            action.write(0, HexFormat.of().parseHex("6bc5aa0044cdd0118cc200c04fc295ee"), 0, 16);
            file.clear();
            file.setInt(0, 32);
            file.setPointer(8, name);
            data.clear();
            data.setInt(0, 88);
            data.setInt(24, 2); // WTD_UI_NONE
            data.setInt(32, 1); // WTD_CHOICE_FILE
            data.setPointer(40, file);
            data.setInt(72, 0x1000); // WTD_CACHE_ONLY_URL_RETRIEVAL
            return WinApi.systemLibrary("wintrust.dll", Trust.class)
                    .WinVerifyTrust(Pointer.createConstant(-1L), action, data) == 0;
        }
    }

    /** Both the ADB listener and the exact client socket of a reverse tunnel must belong to one process. */
    public static boolean adbPeer(java.net.Socket peer) {
        if (!peer.getInetAddress().isLoopbackAddress() || !peer.getLocalAddress().isLoopbackAddress()) return false;
        if (!WinApi.supported()) return !System.getProperty("os.name","").startsWith("Windows");
        try {
            int[] size={0};
            var api=WinApi.tables();
            for(int retry=0;retry<3;retry++){
                int length=size[0];
                if(length<0 || length>(2<<20))return false;
                try(var table=length==0?null:new Memory(length)){
                    int rc=api.GetExtendedTcpTable(table,size,0,2,5,0);
                    if(rc==122 && size[0]>length)continue;
                    if(rc!=0 || table==null || length<4)return false;
                    int count=table.getInt(0);
                    if(count<0 || count>(length-4)/24)return false;
                    int daemon=0, client=0;
                    for(int i=0;i<count;i++){
                        long row=4+24L*i;
                        if(table.getInt(row+4)!=0x0100007f)continue;
                        int local=Short.toUnsignedInt(Short.reverseBytes(table.getShort(row+8)));
                        if(local==5037 && table.getInt(row)==2)daemon=table.getInt(row+20);
                        if(local==peer.getPort() && table.getInt(row+12)==0x0100007f && table.getInt(row)==5
                                && Short.toUnsignedInt(Short.reverseBytes(table.getShort(row+16)))==peer.getLocalPort())
                            client=table.getInt(row+20);
                    }
                    return daemon!=0 && client==daemon;
                }
            }
        } catch(RuntimeException | LinkageError unavailable) { /* No reliable association. */ }
        return false;
    }

    /** The Nox VM presents a configurable model. Prefer the actual owner of its loopback ADB port. */
    public static boolean ownsPort(int port) {
        if (!WinApi.supported()) return false;
        try {
            int[] size = {0};
            var api = WinApi.tables();
            for (int retry = 0; retry < 3; retry++) {
                int n = size[0];
                if (n < 0 || n > (2 << 20)) return false;
                try (var table = n == 0 ? null : new Memory(n)) {
                    int rc = api.GetExtendedTcpTable(table, size, 0, 2, 3, 0); // TCP_TABLE_OWNER_PID_LISTENER
                    if (rc == 122 && size[0] > n) continue;
                    if (rc != 0 || table == null || n < 4) return false;
                    int count = table.getInt(0);
                    if (count < 0 || count > (n - 4) / 24) return false;
                    for (int i = 0; i < count; i++) {
                        int row = 4 + 24 * i;
                        if (table.getInt(row + 4) != 0x0100007f
                                || Short.toUnsignedInt(Short.reverseBytes(table.getShort(row + 8))) != port) continue;
                        long pid = Integer.toUnsignedLong(table.getInt(row + 20));
                        return ProcessHandle.of(pid).flatMap(p -> p.info().command())
                                .map(path -> Path.of(path).getFileName().toString().equalsIgnoreCase("NoxVMHandle.exe"))
                                .orElse(false);
                    }
                    return false;
                }
            }
        } catch (RuntimeException | LinkageError unavailable) { /* show the model instead */ }
        return false;
    }
}
