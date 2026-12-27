package openthedoor.android;

import java.io.*;
import java.net.*;
import java.security.DigestInputStream;
import java.util.*;
import static java.nio.charset.StandardCharsets.*;

/** ADB host protocol. No daemon startup, device pairing, PATH lookup, or implicit transport. */
class AdbClient {
    private final int port;
    private static final int OUTPUT_LIMIT = 2 << 20;
    private static final int IO_TIMEOUT = 4_000;

    AdbClient() { this(5037); }
    AdbClient(int port) { this.port = port; }

    /** USB serial, Android Emulator, or loopback transport. Decline network ADB and mDNS endpoints. */
    static boolean local(String serial) {
        if (serial == null || serial.length() > 128) return false;
        if (serial.matches("(127\\.0\\.0\\.1|localhost):[1-9][0-9]{0,4}"))
            return Integer.parseInt(serial.substring(serial.indexOf(':') + 1)) <= 65535;
        return serial.matches("[a-zA-Z0-9_-][a-zA-Z0-9._-]*") && !serial.contains("._tcp")
                && !serial.contains("_adb-tls-") && !serial.matches("[0-9]+(\\.[0-9]+){3}");
    }

    Map<String,String> devices() throws IOException {
        String list = request(null, "host:devices", IO_TIMEOUT, AdbClient::framed);
        Map<String,String> found = new LinkedHashMap<>();
        for (String line : list.lines().toList()) {
            String[] fields = line.split("\t", 2);
            if (fields.length != 2 || !local(fields[0])) continue;
            String state = fields[1].matches("[a-z_]{1,32}") ? fields[1] : "unavailable";
            found.merge(fields[0], state, (a, b) -> "ambiguous");
        }
        return found;
    }

    String shell(String serial, String command) throws IOException {
        if (command == null || command.length() > 3900 || !command.matches("[a-zA-Z0-9_ .:/@=,+\\-]+"))
            throw new IOException("ADB_COMMAND");
        return service(serial, "shell:" + command, IO_TIMEOUT);
    }

    /** Filter on Android for the selected user-0 application. Never request an unrestricted socket listing. */
    String selectedSockets(String serial,int uid)throws IOException{
        if(uid<10000 || uid>99999)throw new IOException("ADB_UID");
        String pattern="^[[:space:]]*[^[:space:]]+([[:space:]]+[^[:space:]]+){6}[[:space:]]+"+uid+"[[:space:]]";
        String command="shell:date +%s; for table in tcp tcp6 udp udp6; do echo table:$table; "
                +"toybox grep -E '"+pattern+"' /proc/net/$table; echo status:$?; done; date +%s";
        return service(serial,command,1800);
    }

    String properties(String serial) throws IOException {
        return service(serial, "shell:am get-current-user; getprop ro.build.version.release; "
                + "getprop ro.build.version.sdk; getprop ro.product.model", IO_TIMEOUT);
    }

    String playStore(String serial) throws IOException {
        return service(serial, "shell:am start -a android.intent.action.VIEW -d "
                + "'market://details?id=com.emanuelef.remote_capture' -p com.android.vending", IO_TIMEOUT);
    }

    String packages(String serial, String name, boolean retained) throws IOException {
        if (!AndroidDevices.validPackage(name)) throw new IOException("APK_NAME");
        return service(serial, "shell:pm list packages --user 0 " + (retained ? "-u " : "")
                + name + "; echo otd:$?", IO_TIMEOUT);
    }

    private String service(String serial, String command, int timeout) throws IOException {
        Objects.requireNonNull(serial);
        return request(serial, command, timeout, socket -> {
            byte[] result = socket.getInputStream().readNBytes(OUTPUT_LIMIT + 1);
            if (result.length > OUTPUT_LIMIT) throw new IOException("ADB_LIMIT");
            return new String(result, UTF_8).replace("\r", "").strip();
        });
    }

    /** Stream to a newly created package installer session, without a shared /sdcard copy. */
    void write(String serial, int session, long size, DigestInputStream input) throws IOException {
        Objects.requireNonNull(serial);
        String cmd = "exec:pm install-write -S " + size + " " + session + " base.apk -";
        request(serial, cmd, 180_000, socket -> {
            byte[] buf = new byte[65536];
            for (long left = size; left > 0;) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                int n = input.read(buf, 0, (int) Math.min(buf.length, left));
                if (n < 0) throw new EOFException("APK_CHANGED");
                socket.getOutputStream().write(buf, 0, n);
                left -= n;
            }
            if (input.read() != -1) throw new IOException("APK_CHANGED");
            String result = new String(socket.getInputStream().readNBytes(4096), UTF_8).strip();
            if (!result.equals("Success") && !result.equals("Success: streamed " + size + " bytes"))
                throw new IOException("APK_WRITE");
            return null;
        });
    }

    void commit(String serial, int session) throws IOException {
        if (!service(serial, "shell:pm install-commit " + session, 120_000).equals("Success"))
            throw new IOException("APK_COMMIT");
    }

    /** reverse on the selected transport. Never replace or bulk-remove existing mappings. */
    Closeable reverse(String serial, int remotePort, int localPort) throws IOException {
        Objects.requireNonNull(serial);
        if (remotePort < 1024 || remotePort > 65535 || localPort < 1024 || localPort > 65535)
            throw new IOException("ADB_PORT");
        String remote = "tcp:" + remotePort;
        String local = "tcp:" + localPort;
        mapping(serial, "reverse:forward:norebind:" + remote + ";" + local);
        return new Closeable() {
            private boolean closed;
            @Override public synchronized void close() throws IOException {
                if (closed) return;
                String list = request(serial, "reverse:list-forward", IO_TIMEOUT, AdbClient::framed);
                for (String row : list.lines().toList()) {
                    String[] fields = row.strip().split("\\s+");
                    int size = fields.length;
                    if ((size == 3 || size == 2) && fields[size - 2].equals(remote) && fields[size - 1].equals(local)) {
                        mapping(serial, "reverse:killforward:" + remote);
                        break;
                    }
                }
                closed = true;
            }
        };
    }

    private void mapping(String serial, String command) throws IOException {
        request(serial, command, IO_TIMEOUT, socket -> {
            // The first OKAY acknowledges transport service selection, the second is the mapping result.
            okay(socket);
            return null;
        });
    }

    @FunctionalInterface
    private interface Reply<T> { T read(Socket socket) throws IOException; }

    private <T> T request(String serial, String command, int timeout, Reply<T> reply) throws IOException {
        if (serial != null && !local(serial)) throw new IOException("ADB_SERIAL");
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        try (Socket socket = new Socket(Proxy.NO_PROXY)) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 700);
            socket.setSoTimeout(timeout);
            // Bound writes and partial responses too. A per-read SO_TIMEOUT is insufficient.
            var deadline = Thread.startVirtualThread(() -> {
                try { Thread.sleep(timeout); socket.close(); }
                catch (IOException | InterruptedException ignored) { }
            });
            try {
                if (serial != null) send(socket, "host:transport:" + serial);
                send(socket, command);
                return reply.read(socket);
            } finally { deadline.interrupt(); }
        }
    }

    private static void send(Socket socket, String command) throws IOException {
        byte[] bytes = command.getBytes(US_ASCII);
        socket.getOutputStream().write(String.format(Locale.ROOT, "%04x", bytes.length).getBytes(US_ASCII));
        socket.getOutputStream().write(bytes);
        okay(socket);
    }

    private static String read(Socket socket, int length) throws IOException {
        byte[] value = socket.getInputStream().readNBytes(length);
        if (value.length != length) throw new EOFException("ADB_TRUNCATED");
        return new String(value, US_ASCII);
    }

    private static void okay(Socket socket) throws IOException {
        if (!read(socket, 4).equals("OKAY")) throw new IOException("ADB_REFUSED");
    }

    private static String framed(Socket socket) throws IOException {
        var length = read(socket, 4);
        if (!length.matches("[a-fA-F0-9]{4}")) throw new IOException("ADB_FRAME");
        return read(socket, Integer.parseInt(length, 16));
    }
}
