package openthedoor.android;

import openthedoor.discovery.nativecap.NoxWindows;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Blocking inventory and explicitly requested actions on a selected local ADB transport. */
public class AndroidDevices {
    static final String PROVIDER = "com.emanuelef.remote_capture";
    private static final String STORE = "com.android.vending";
    private static final long MAX_APK = 2L << 30;
    private static final App UNKNOWN = new App(Presence.UNKNOWN, "", -1, -1, false);
    private static final App ABSENT = new App(Presence.ABSENT, "", -1, -1, false);
    private final AdbClient adb;

    public AndroidDevices() { this(new AdbClient()); }
    AndroidDevices(AdbClient adb) { this.adb = Objects.requireNonNull(adb); }

    public enum Presence { INSTALLED, ABSENT, UNKNOWN }
    public record App(Presence presence, String version, int code, int uid, boolean sharedUid) {
        public boolean installed() { return presence == Presence.INSTALLED; }
    }

    public record Device(String serial, String label, String state, String android, int sdk, App game, App provider) {
        public boolean online() { return state.equals("device") && sdk > 0; }
        public String pseudonym() { return HexFormat.of().formatHex(digest().digest(serial.getBytes(UTF_8))); }
        @Override public String toString() { return label + " · " + serial; }
    }

    public record Inventory(boolean noxInstalled, boolean noxRunning, boolean avdInstalled,
                            boolean avdRunning, boolean adb, List<Device> devices) {
        public Inventory { devices = List.copyOf(devices); }
    }

    public static boolean validPackage(String name) {
        return name != null && name.length() <= 223
                && name.matches("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+");
    }

    /** Do not start a daemon and do not enumerate installed applications. Query only the two targets. */
    public Inventory inventory(String packageName) {
        boolean nox = false, avd = false;
        try (var processes = ProcessHandle.allProcesses()) {
            for (var p : processes.limit(8192).toList()) {
                var command = p.info().command();
                if (command.isEmpty()) continue;
                Path binary = Path.of(command.get());
                String name = binary.getFileName().toString().toLowerCase(Locale.ROOT);
                nox |= name.equals("nox.exe") || name.equals("noxvmhandle.exe");
                avd |= name.equals("emulator.exe") || name.equals("emulator")
                        || (name.startsWith("qemu-system-") && binary.toString().contains("emulator"));
            }
        } catch (RuntimeException unavailable) { /* rely on ADB and the installation checks */ }
        List<Device> devices = new ArrayList<>();
        boolean available = false;
        try {
            var serials = adb.devices();
            available = true;
            // Keep a slow phone from delaying every other transport. Never target a duplicate serial.
            var pool = Executors.newVirtualThreadPerTaskExecutor();
            try {
                var rows = serials.entrySet().stream().limit(16).toList();
                var calls = rows.stream().<Callable<Device>>map(row ->
                        () -> read(row.getKey(), row.getValue(), packageName)).toList();
                var tasks = pool.invokeAll(calls, 6, TimeUnit.SECONDS);
                for (int i = 0; i < tasks.size(); i++) {
                    try { devices.add(tasks.get(i).get()); }
                    catch (ExecutionException | CancellationException failed) {
                        devices.add(unavailable(rows.get(i).getKey(), "unavailable"));
                    }
                }
            } finally { pool.shutdownNow(); }
        } catch (InterruptedException stopped) { Thread.currentThread().interrupt(); }
        catch (IOException | RuntimeException unavailable) { /* preserve installation and process hints */ }
        return new Inventory(nox || NoxWindows.installation().isPresent(), nox, avd || emulatorInstalled(),
                avd, available, devices);
    }

    private static boolean emulatorInstalled() {
        for (String key : List.of("ANDROID_HOME", "ANDROID_SDK_ROOT", "LOCALAPPDATA")) {
            try {
                String home = System.getenv(key);
                if (home == null || home.isBlank() || home.startsWith("\\\\")) continue;
                Path root = key.equals("LOCALAPPDATA") ? Path.of(home, "Android", "Sdk") : Path.of(home);
                if (root.isAbsolute() && Files.isRegularFile(root.resolve("emulator")
                        .resolve(File.separatorChar == '\\' ? "emulator.exe" : "emulator"), NOFOLLOW_LINKS)) return true;
            } catch (RuntimeException ignored) { /* invalid environment */ }
        }
        return false;
    }

    public Device inspect(String serial, String packageName) throws IOException {
        if (!AdbClient.local(serial)) throw new IOException("ADB_SERIAL");
        return read(serial, adb.devices().getOrDefault(serial, "unavailable"), packageName);
    }

    private static String label(String serial, String model) {
        if (serial.startsWith("127.0.0.1:") || serial.startsWith("localhost:")) {
            int port = Integer.parseInt(serial.substring(serial.indexOf(':') + 1));
            if (NoxWindows.ownsPort(port)) return "NoxPlayer";
        }
        if (serial.matches("emulator-\\d+")) return "Android Emulator";
        return model.isBlank() ? "Android" : model;
    }

    private static Device unavailable(String serial, String state) {
        return new Device(serial, label(serial, ""), state, "", -1, UNKNOWN, UNKNOWN);
    }

    private Device read(String serial, String state, String name) throws IOException {
        if (!state.equals("device")) return unavailable(serial, state);
        String[] info = adb.properties(serial).split("\n", -1);
        if (info.length < 3 || !info[0].matches("\\d+")) return unavailable(serial, "unavailable");
        if (!info[0].equals("0")) return unavailable(serial, "profile");
        int sdk = number(info[2]);
        if (sdk <= 0) return unavailable(serial, "unavailable");
        String model = info.length > 3 ? clean(info[3]) : "";
        return new Device(serial, label(serial, model), state, clean(info[1]), sdk, app(serial, name), app(serial, PROVIDER));
    }

    private App app(String serial, String name) {
        if (!validPackage(name)) return UNKNOWN;
        try {
            if (!listed(adb.packages(serial, name, false), name)) return ABSENT;
            return parseApp(name, adb.shell(serial, "dumpsys package " + name));
        } catch (IOException ignored) { return UNKNOWN; }
    }

    /** pm may report errors with exit code zero. Empty output is only conclusive with a success marker. */
    static boolean listed(String response, String name) throws IOException {
        var lines = response.lines().toList();
        if (lines.isEmpty() || !lines.getLast().equals("otd:0")) throw new IOException("ADB_PACKAGES");
        boolean found = false;
        for (String line : lines.subList(0, lines.size() - 1)) {
            if (!line.startsWith("package:")) throw new IOException("ADB_PACKAGES");
            if (line.equals("package:" + name)) found = true;
        }
        return found;
    }

    /** Only consume the active entry. Some devices include a second, older system package in the dump. */
    static App parseApp(String name, String dump) {
        boolean packages = false, active = false, shared = false, installed = false;
        String version = "";
        int uid = -1, code = -1;
        for (String line : dump.lines().toList()) {
            String value = line.strip();
            if (line.equals("Packages:")) { packages = true; continue; }
            if (!packages || value.isEmpty()) continue;
            if (!Character.isWhitespace(line.charAt(0))) break;
            if (value.startsWith("Package [")) {
                if (active) break;
                active = value.startsWith("Package [" + name + "]");
            } else if (active) {
                if (value.startsWith("userId=") || value.startsWith("appId=")) {
                    int parsed = number(field(value));
                    if (parsed < 0 || uid >= 0 && parsed != uid) return UNKNOWN;
                    uid = parsed;
                    if (value.contains(" sharedUser=") || value.contains(" sharedUserId=")) shared = true;
                }
                else if (value.startsWith("versionCode=")) code = number(field(value));
                else if (value.startsWith("versionName=")) version = clean(value.substring(12));
                else if (value.startsWith("sharedUser=") || value.startsWith("sharedUserId=")) shared = true;
                else if (value.startsWith("User 0:")) {
                    installed = value.contains("installed=true") && !value.contains("hidden=true")
                            && !value.contains("suspended=true") && !value.matches(".*\\benabled=[234]\\b.*");
                    break;
                }
            }
        }
        if (!installed) return UNKNOWN;
        return new App(Presence.INSTALLED, version.equals("null") ? "" : version, code, uid, shared);
    }

    /** A literal ApplicationInfo label only. Activity labels and unresolved resources are not app names. */
    static String installedLabel(AdbClient adb,Device device,String name){
        if(!validPackage(name) || !device.game().installed() || device.game().sharedUid())return "";
        try{
            String result=adb.shell(device.serial(),"cmd package resolve-activity --user 0 -a android.intent.action.MAIN "
                    +"-c android.intent.category.LAUNCHER -p "+name);
            return literalLabel(result,name,device.game().uid());
        }catch(IOException|RuntimeException unavailable){return "";}
    }

    static String literalLabel(String result,String name,int uid){
        int pos=result.indexOf("ApplicationInfo:");
        if(pos<0 || result.indexOf("ApplicationInfo:",pos+1)>=0 || uid<0)return "";
        String details=result.substring(pos);
        if(!Pattern.compile("(?m)^\\s*packageName="+Pattern.quote(name)+"\\s*$").matcher(details).find()
                || !Pattern.compile("(?m)^\\s*uid="+uid+"\\s").matcher(details).find())return "";
        var m=Pattern.compile("(?m)^\\s*labelRes=0x0 nonLocalizedLabel=([^\\r\\n]{1,128}?) icon=0x").matcher(details);
        if(!m.find())return "";
        String text=m.group(1).strip();
        return m.find() || text.equals("null") || text.codePoints().anyMatch(Pcapdroid::unsafe)?"":text;
    }

    private static String field(String line) { return line.substring(line.indexOf('=') + 1).split("\\s", 2)[0]; }
    private static int number(String value) {
        try { return value.matches("[0-9]{1,10}") ? Integer.parseInt(value) : -1; }
        catch (NumberFormatException unavailable) { return -1; }
    }
    private static String clean(String value) {
        return value.substring(0, Math.min(96, value.length())).replaceAll("[\\p{Cc}\\p{Cf}]", "").strip();
    }

    /** User action only. Recheck the machine-registered, signed image at click time. */
    public void launchNox() throws IOException {
        var binary = NoxWindows.installation().orElseThrow(() -> new IOException("NOX_UNAVAILABLE"));
        new ProcessBuilder(binary.toString()).directory(binary.getParent().toFile())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD)
                .start().getOutputStream().close();
    }

    public void openStore(String serial) throws IOException {
        var selected = inspect(serial, STORE);
        if (!selected.online()) throw new IOException("ADB_OFFLINE");
        if (selected.game().installed() && opened(adb.playStore(serial))) return;
        releasePage(serial);
    }

    /** Explicit alternative if the store opened but installation did not succeed. */
    public void openRelease(String serial) throws IOException {
        if (!inspect(serial, STORE).online()) throw new IOException("ADB_OFFLINE");
        releasePage(serial);
    }
    private void releasePage(String serial) throws IOException {
        String action = "am start -a android.intent.action.VIEW -d ";
        if (!opened(adb.shell(serial, action + "https://github.com/emanuele-f/PCAPdroid/releases/latest")))
            throw new IOException("STORE_UNAVAILABLE");
    }

    private static boolean opened(String result) {
        return result.contains("Starting:") && !result.contains("Error") && !result.contains("Exception");
    }

    /** One explicit desktop confirmation. No replacement, privilege grants, launch, or shared APK copy. */
    public void install(String serial, String packageName, Path apk, String sha256, boolean confirmed) throws IOException {
        if (!confirmed || !validPackage(packageName) || sha256 == null || !sha256.matches("[a-fA-F0-9]{64}")
                || apk == null || apk.toString().startsWith("\\\\") || !Files.isRegularFile(apk, NOFOLLOW_LINKS)
                || !apk.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".apk"))
            throw new IOException("APK_NOT_APPROVED");
        long size = Files.size(apk);
        if (size <= 0 || size > MAX_APK) throw new IOException("APK_SIZE");
        try (var input = input(apk)) {
            byte[] buf = new byte[65536];
            long count = 0;
            for (int n; (n = input.read(buf)) >= 0;) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                if ((count += n) > size) throw new IOException("APK_CHANGED");
            }
            verify(input, sha256);
        }
        var device = inspect(serial, packageName);
        if (!device.online() || device.sdk() < 24 || device.game().presence() != Presence.ABSENT
                || listed(adb.packages(serial, packageName, true), packageName))
            throw new IOException("APK_NOT_ABSENT");
        // From Android 9, replacement is the default and -R explicitly opts out.
        String create = "pm install-create " + (device.sdk() >= 28 ? "-R " : "") + "--user 0 -S " + size;
        var match = Pattern.compile("Success: created install session \\[(\\d{1,10})]").matcher(adb.shell(serial, create));
        if (!match.matches() || number(match.group(1)) <= 0) throw new IOException("APK_SESSION");
        int session = number(match.group(1));
        boolean committed = false;
        try (var input = input(apk)) {
            adb.write(serial, session, size, input);
            verify(input, sha256); // digest the actual upload before commit
            if (listed(adb.packages(serial, packageName, true), packageName)) throw new IOException("APK_EXISTS");
            adb.commit(serial, session);
            committed = true;
        } finally {
            if (!committed) {
                try { adb.shell(serial, "pm install-abandon " + session); }
                catch (IOException unavailable) { /* the device may have disconnected */ }
            }
        }
    }

    private static DigestInputStream input(Path path) throws IOException {
        return new DigestInputStream(Files.newInputStream(path, NOFOLLOW_LINKS), digest());
    }
    private static void verify(DigestInputStream input, String sha256) throws IOException {
        if (!sha256.equalsIgnoreCase(HexFormat.of().formatHex(input.getMessageDigest().digest())))
            throw new IOException("APK_CHANGED");
    }
    private static MessageDigest digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
}
