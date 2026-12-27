package openthedoor.android;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static openthedoor.android.AndroidDevices.*;
import static org.junit.jupiter.api.Assertions.*;
import static java.nio.charset.StandardCharsets.US_ASCII;

class AndroidDevicesTest {
    private static final String GAME = "org.example.game";
    private static final String SERIAL = "emulator-5554";
    private static final String DUMP = """
            Packages:
              Package [org.example.game] (ab123):
                userId=10092
                versionCode=12 minSdk=23 targetSdk=33
                versionName=1.2
                User 0: installed=true hidden=false suspended=false enabled=0
            Hidden system packages:
              Package [org.example.game] (old):
                userId=911
                versionCode=11
            """;

    @Test void activePackageUidAndSharedIdentity() {
        assertEquals(new App(Presence.INSTALLED, "1.2", 12, 10092, false), parseApp(GAME, DUMP));
        var shared = parseApp(GAME, DUMP.replace("userId=", "sharedUser=SharedUserSetting{example}\n    appId="));
        assertEquals(10092, shared.uid());
        assertTrue(shared.sharedUid());
        assertTrue(parseApp(GAME, DUMP.replace("userId=10092", "userId=10092 sharedUserId=example")).sharedUid());
        assertEquals(Presence.UNKNOWN, parseApp(GAME, DUMP.replace("userId=10092", "userId=10092\n    appId=10093")).presence());
        for (String invalid : List.of(DUMP.replace(GAME, GAME + ".extra"), DUMP.replace("User 0:", "User 1:"),
                DUMP.replace("enabled=0", "enabled=3"), DUMP.replace("installed=true", "installed=false"), ""))
            assertEquals(Presence.UNKNOWN, parseApp(GAME, invalid).presence());
    }

    @Test void exactNamesAndConclusiveAbsenceOnly() throws Exception {
        assertFalse(listed("package:" + GAME + ".edition\notd:0", GAME));
        assertTrue(listed("package:" + GAME + "\notd:0", GAME));
        for (var response : List.of("", "Error: unknown argument\notd:0", "otd:1", "package:" + GAME))
            assertThrows(IOException.class, () -> listed(response, GAME));
        for (String name : List.of("a", "-a.b", "a..b", ".a.b", "org.a$", "org.a;b", "org.game,org.other",
                "com.a\n", "α.β", "a." + "a".repeat(222))) assertFalse(validPackage(name));
        assertTrue(validPackage("com.Example_2.client"));
    }

    @Test void multipleDevicesOfflineAndNonOwnerProfilesAreNotQueriedForApps() throws Exception {
        var devices = new AndroidDevices(new AdbClient() {
            @Override Map<String,String> devices() {
                return Map.of(SERIAL, "device", "USB_A", "unauthorized", "USB_B", "device");
            }
            @Override String properties(String serial) {
                if (serial.equals("USB_A")) throw new AssertionError();
                return (serial.equals("USB_B") ? "11" : "0") + "\n7.1.2\n25\ntest";
            }
            @Override String packages(String serial, String name, boolean retained) {
                assertEquals(SERIAL, serial);
                return (name.equals(GAME) ? "package:" + GAME + "\n" : "") + "otd:0";
            }
            @Override String shell(String serial, String command) {
                assertEquals("dumpsys package " + GAME, command);
                return DUMP;
            }
        });
        var inventory = devices.inventory(GAME);
        assertTrue(inventory.adb());
        assertEquals(3, inventory.devices().size());
        var online = inventory.devices().stream().filter(Device::online).toList();
        assertEquals(1, online.size());
        var game = online.getFirst();
        assertEquals(SERIAL, game.serial());
        assertEquals("Android Emulator", game.label());
        assertTrue(game.pseudonym().matches("[a-f0-9]{64}"));
        assertTrue(game.game().installed());
        assertEquals(Presence.ABSENT, game.provider().presence());
        assertEquals("profile", devices.inspect("USB_B", GAME).state());
        assertEquals("unauthorized", devices.inspect("USB_A", GAME).state());
        assertFalse(devices.inspect("USB_C", GAME).online());
    }

    @Test void rejectRemoteOrAmbiguousTransportAndShellSyntax() {
        var client = new AdbClient(1);
        for (String serial : List.of("192.0.2.1:5555", "127.0.0.1:66666", "host:devices",
                "adb-test._adb-tls-connect._tcp", "abc;test", "", "a\nb")) {
            assertFalse(AdbClient.local(serial));
            assertEquals("ADB_SERIAL", assertThrows(IOException.class, () -> client.shell(serial, "test")).getMessage());
        }
        for (String command : List.of("test; test", "test\n", "x | y", "x$y", "x > y", "$(x)", "a".repeat(3901)))
            assertEquals("ADB_COMMAND", assertThrows(IOException.class, () -> client.shell(SERIAL, command)).getMessage());
    }

    private static class Session extends AdbClient {
        final List<String> operations = new ArrayList<>();
        boolean exists, changed;
        int sdk = 25;
        @Override Map<String,String> devices() { return Map.of(SERIAL, "device"); }
        @Override String properties(String serial) { return "0\n7.1.2\n" + sdk + "\nSynthetic"; }
        @Override String packages(String serial, String name, boolean retained) {
            return (exists && retained ? "package:" + GAME + "\n" : "") + "otd:0";
        }
        @Override String shell(String serial, String command) {
            assertEquals(SERIAL, serial);
            operations.add(command);
            return "Success: created install session [15]";
        }
        @Override void write(String serial, int session, long size, DigestInputStream input) throws IOException {
            assertEquals(SERIAL, serial);
            assertEquals(15, session);
            assertEquals(3, size);
            assertArrayEquals(new byte[]{1, 2, 3}, input.readAllBytes());
            if (changed) input.getMessageDigest().update((byte) 4);
        }
        @Override void commit(String serial, int session) {
            assertEquals(SERIAL, serial);
            operations.add("commit " + session);
        }
    }

    @Test void explicitInstallVerifiesBothDigestsAndNeverReplaces(@TempDir Path temp) throws Exception {
        Path apk = Files.write(temp.resolve("test.apk"), new byte[]{1, 2, 3});
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(apk)));
        var adb = new Session();
        var devices = new AndroidDevices(adb);
        assertThrows(IOException.class, () -> devices.install(SERIAL, GAME, apk, digest, false));
        assertThrows(IOException.class, () -> devices.install(SERIAL, GAME, apk, "0".repeat(64), true));
        adb.exists = true;
        assertThrows(IOException.class, () -> devices.install(SERIAL, GAME, apk, digest, true));
        assertTrue(adb.operations.isEmpty());
        adb.exists = false;
        adb.changed = true;
        assertThrows(IOException.class, () -> devices.install(SERIAL, GAME, apk, digest, true));
        assertEquals(List.of("pm install-create --user 0 -S 3", "pm install-abandon 15"), adb.operations);
        adb.operations.clear();
        adb.changed = false;
        adb.sdk = 34;
        devices.install(SERIAL, GAME, apk, digest, true);
        assertEquals(List.of("pm install-create -R --user 0 -S 3", "commit 15"), adb.operations);
    }

    @Test void storeOrOfficialPageOnlyOnAction() throws Exception {
        var adb = new Session() {
            @Override String shell(String serial, String command) {
                operations.add(command);
                return "Starting: Intent {}";
            }
        };
        new AndroidDevices(adb).openStore(SERIAL);
        assertEquals(List.of("am start -a android.intent.action.VIEW -d https://github.com/emanuele-f/PCAPdroid/releases/latest"),
                adb.operations);
    }

    /** Test ADB itself against a private smart-socket server. No local daemon is used. */
    private static String wire(String text) { return String.format(Locale.ROOT, "%04x", text.length()) + text; }
    private static void exchange(ServerSocket listener, String command, String reply) throws IOException {
        try (var peer = listener.accept()) {
            peer.setSoTimeout(2000);
            if (!command.startsWith("host:")) step(peer, "host:transport:" + SERIAL, "OKAY");
            step(peer, command, reply);
        }
    }
    private static void step(Socket peer, String command, String reply) throws IOException {
        String expected = wire(command);
        assertEquals(expected, new String(peer.getInputStream().readNBytes(expected.length()), US_ASCII));
        peer.getOutputStream().write(reply.getBytes(US_ASCII));
    }
    private static ServerSocket server() throws IOException {
        var socket = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
        socket.setSoTimeout(2000);
        return socket;
    }

    @Test void malformedListTruncationAndDuplicateSerial() throws Exception {
        try (var socket = server(); var pool = Executors.newSingleThreadExecutor()) {
            var client = new AdbClient(socket.getLocalPort());
            var fixture = pool.submit(() -> {
                exchange(socket, "host:devices", "OKAYzzzz");
                exchange(socket, "host:devices", "OKAY0020short");
                exchange(socket, "host:devices", "OKAY" + wire("a\tdevice\na\tdevice\n127.0.0.1:62001\tdevice\n192.0.2.1:5555\tdevice\n"));
                return null;
            });
            assertThrows(IOException.class, client::devices);
            assertThrows(EOFException.class, client::devices);
            assertEquals(Map.of("a", "ambiguous", "127.0.0.1:62001", "device"), client.devices());
            fixture.get(3, TimeUnit.SECONDS);
        }
    }

    @Test void reverseRequiresBothAcknowledgementsAndOnlyRemovesOwnedMapping() throws Exception {
        try (var socket = server(); var pool = Executors.newSingleThreadExecutor()) {
            var client = new AdbClient(socket.getLocalPort());
            var fixture = pool.submit(() -> {
                String create = "reverse:forward:norebind:tcp:32100;tcp:32200";
                exchange(socket, create, "OKAYFAIL");
                exchange(socket, create, "OKAYOKAY");
                exchange(socket, "reverse:list-forward", "OKAY" + wire("(reverse) tcp:32100 tcp:9999\n"));
                exchange(socket, create, "OKAYOKAY");
                exchange(socket, "reverse:list-forward", "OKAY" + wire("(reverse) tcp:32100 tcp:32200\n"));
                exchange(socket, "reverse:killforward:tcp:32100", "OKAYOKAY");
                return null;
            });
            assertThrows(IOException.class, () -> client.reverse(SERIAL, 32100, 32200));
            client.reverse(SERIAL, 32100, 32200).close();
            var owned = client.reverse(SERIAL, 32100, 32200);
            owned.close();
            owned.close();
            fixture.get(3, TimeUnit.SECONDS);
        }
    }
}
