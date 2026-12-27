package openthedoor.android;

import java.util.Objects;
import openthedoor.android.AndroidDevices.App;
import openthedoor.android.AndroidDevices.Device;

/**
 * One immutable snapshot, scoped to the selected device and the two packages already checked
 * by AndroidDevices. No lookups, network operations or use of the current APK during replay.
 */
public final class AndroidResolver {
    private final String device, instance, packageName, apkLabel;
    private volatile String installedLabel="";
    private volatile AndroidSockets sockets;
    private final App target, provider;

    public record Match(String device, String instance, int uid, String packageName, String label,
                        String version, String confidence, String group) {}

    public static AndroidResolver forDevice(Device device, String packageName) {
        if (!AndroidDevices.validPackage(packageName) || AndroidPlan.PROVIDER.equals(packageName))
            throw new IllegalArgumentException("SCOPE");
        return new AndroidResolver(device, packageName,"");
    }

    public static AndroidResolver forDevice(Device device, AndroidPlan.Game game){
        if(!AndroidDevices.validPackage(game.packageName()) || AndroidPlan.PROVIDER.equals(game.packageName()))
            throw new IllegalArgumentException("SCOPE");
        var app=device.game();
        String label=device.online() && app.installed() && game.code()>=0 && app.code()==game.code() && !game.different(app)
                ? Objects.toString(game.label(),"") : "";
        return new AndroidResolver(device,game.packageName(),label);
    }

    private AndroidResolver(Device selected, String packageName, String label) {
        apkLabel=safe(label)?label.strip():"";
        device = selected.label();
        instance = selected.pseudonym();
        this.packageName = packageName;
        target = selected.online() ? selected.game() : null;
        provider = selected.online() ? selected.provider() : null;
    }

    private static boolean safe(String label){
        return label!=null && !label.isBlank() && label.length()<=128 && !label.startsWith("@")
                && !label.equals("null") && label.codePoints().noneMatch(Pcapdroid::unsafe);
    }

    void startEvidence(AdbClient adb,Device selected){
        if(target==null || !target.installed() || target.sharedUid() || target.uid()<10000 || target.uid()>99999
                || selected.sdk()>28 || !selected.pseudonym().equals(instance))return;
        sockets=new AndroidSockets(target.uid(),selected.serial(),adb);
        sockets.start(()->installedLabel=AndroidDevices.installedLabel(adb,selected,packageName));
    }
    void closeEvidence(){if(sockets!=null)sockets.close();}
    public int socketChecks(){return sockets==null?0:sockets.checks();}
    public int socketErrors(){return sockets==null?0:sockets.errors();}
    public boolean socketOwner(byte[] frame,String side,long millis){
        return sockets!=null && sockets.matches(frame,side,millis);
    }
    public int selectedUid(){return target==null?-1:target.uid();}
    public String missingReason(int uid){
        if(uid<0)return "UID_MINUS_ONE";
        if(target==null || !target.installed() || target.uid()<0)return "ADB";
        if(owns(target,uid) && (target.sharedUid() || owns(provider,uid)))return "SHARED";
        return "UID_UNKNOWN";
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
                if(game && safe(installedLabel))display=installedLabel;
                else if(game && !apkLabel.isEmpty())display=apkLabel;
                else if(!safe(display) || display.length()>19)display=name;
                return new Match(device, instance, uid, name, display, app.version(), "HIGH", game ? "GAME" : "OTHER");
            }
        }
        // Unknown, shared or duplicated UID. The short label alone cannot disambiguate it.
        return new Match(device, instance, Math.max(-1, uid), "", "", "", "UNKNOWN", "UNKNOWN");
    }
}
