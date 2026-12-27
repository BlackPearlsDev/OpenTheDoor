package openthedoor.android;

import java.util.Objects;
import openthedoor.android.AndroidDevices.App;
import openthedoor.android.AndroidDevices.Device;

/**
 * One immutable snapshot, scoped to the selected device and the two packages already checked
 * by AndroidDevices. No lookups, network operations or use of the current APK during replay.
 */
public final class AndroidResolver {
    private final String device, instance, packageName;
    private final App target, provider;

    public record Match(String device, String instance, int uid, String packageName, String label,
                        String version, String confidence, String group) {}

    public static AndroidResolver forDevice(Device device, String packageName) {
        if (!AndroidDevices.validPackage(packageName) || AndroidPlan.PROVIDER.equals(packageName))
            throw new IllegalArgumentException("SCOPE");
        return new AndroidResolver(device, packageName);
    }

    private AndroidResolver(Device selected, String packageName) {
        device = selected.label();
        instance = selected.pseudonym();
        this.packageName = packageName;
        target = selected.online() ? selected.game() : null;
        provider = selected.online() ? selected.provider() : null;
    }

    private static boolean owns(App app, int uid) {
        return uid >= 0 && app != null && app.installed() && app.uid() == uid;
    }

    /** A missing UID provides no evidence of a match or a mismatch. */
    public boolean excludes(int uid) {
        return uid >= 0 && target != null && target.installed() && target.uid() >= 0 && target.uid() != uid;
    }

    public Match resolve(int uid, String label) {
        boolean game = owns(target, uid), service = owns(provider, uid);
        if (game != service) {
            App app = game ? target : provider;
            if (!app.sharedUid()) {
                String name = game ? packageName : AndroidPlan.PROVIDER;
                String display = Objects.toString(label, "").strip();
                if (display.isBlank() || display.length() > 19 || display.codePoints().anyMatch(Pcapdroid::unsafe))
                    display = name;
                return new Match(device, instance, uid, name, display, app.version(), "HIGH", game ? "GAME" : "OTHER");
            }
        }
        // Unknown, shared or duplicated UID. The short label alone cannot disambiguate it.
        return new Match(device, instance, Math.max(-1, uid), "", "", "", "UNKNOWN", "UNKNOWN");
    }
}
