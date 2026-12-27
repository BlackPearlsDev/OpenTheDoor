package openthedoor.android;

import java.util.Objects;

/** Explicit read-only Nox check. No app is opened. Do not log serials, UID values or other packages. */
public final class DeviceMetadata {
    public static void main(String[] args)throws Exception{
        if(args.length!=1 || !"--nox".equals(args[0]))throw new IllegalArgumentException("--nox");
        var api=new AndroidDevices();
        String game="org.openthedoor.lab.game", other="org.openthedoor.lab.other";
        var devices=api.inventory(game).devices().stream().filter(d->d.online() && d.label().equals("NoxPlayer")).toList();
        if(devices.size()!=1)throw new IllegalStateException("Select one dedicated lab instance");
        var device=devices.getFirst();
        var second=api.inspect(device.serial(),other);
        var provider=device.provider();
        if(!provider.installed() || provider.uid()<0 || !Objects.equals(second.provider(),provider))
            throw new IllegalStateException("No stable provider identity");
        var resolver=AndroidResolver.forDevice(device,game);
        var observed=resolver.resolve(provider.uid(),"");
        if(!observed.packageName().equals(AndroidPlan.PROVIDER) || !observed.version().equals(provider.version())
                || !observed.instance().equals(device.pseudonym()) || !observed.group().equals("OTHER"))
            throw new IllegalStateException("Provider identity ambiguous");
        System.out.printf("PASS Nox Android=%s PCAPdroid=%s code=%d stable UID mapping and package fallback. LabGame=%s LabOther=%s%n",
                device.android(),provider.version(),provider.code(),device.game().presence(),second.game().presence());
        String activity=AndroidPlan.PROVIDER+"/.activities.CaptureCtrl";
        String answer=new AdbClient().shell(device.serial(),"cmd package resolve-activity --brief --user 0 -n "+activity);
        System.out.println("CaptureCtrl component lookup="+(answer.lines().anyMatch(s->s.strip().equals(activity))?
                "PRESENT":"UNVERIFIED")+" (no launch or permission change)");
        System.out.println("NOT TESTED VPN output, game attribution and per-app isolation");
    }
}
