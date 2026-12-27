package openthedoor.android;

import java.util.*;
import openthedoor.android.AndroidDevices.*;
import openthedoor.inspection.InvestigationPlanner.Plan;
import openthedoor.inspection.ObservationPlan;
import openthedoor.scan.Analysis;
import openthedoor.scan.Coverage;

/** Resolves only structured game identities. A package from a library string is not a capture scope. */
public final class AndroidPlan {
    private AndroidPlan() {}
    public static final String PROVIDER = AndroidDevices.PROVIDER;
    // v92 accepts collector_host, TCP export and the explicit privacy controls used here.
    public static final int MIN_PROVIDER = 92;

    public enum Step { UNKNOWN_GAME, START_NOX, CHECK, OFFLINE, UNKNOWN_APP, ABSENT, SHARED,
                       UNSUPPORTED, SETUP, UPDATE, READY }

    public record Game(String packageName, String version, int code, String abi, String sha256, boolean installable, String label) {
        public Game(String packageName,String version,int code,String abi,String sha256,boolean installable){
            this(packageName,version,code,abi,sha256,installable,"");
        }
        public boolean different(App app) {
            return app.installed() && (code >= 0 && app.code() >= 0 && code != app.code()
                    || !version.isBlank() && !app.version().isBlank() && !version.equals(app.version()));
        }
    }

    public static Game game(Analysis data) {
        var packages = new HashSet<String>();
        var abis = new TreeSet<String>();
        for (var fact : data.facts()) {
            if (!fact.kind().equals("METADATA")) continue;
            if (Set.of("android.package","aapt2.package").contains(fact.key())) packages.add(fact.value());
            if (fact.key().equals("android.abi") && fact.value().matches("[A-Za-z0-9_-]{1,32}") && abis.size()<8)
                abis.add(fact.value());
        }
        String id = packages.size()==1 ? packages.iterator().next() : "";
        if (!AndroidDevices.validPackage(id) || PROVIDER.equals(id)) id = "";
        int code = -1;
        try { code = Integer.parseInt(Coverage.value(data,"android.versionCode","aapt2.versionCode")); }
        catch (NumberFormatException unavailable) { /* No unique version code. */ }
        return new Game(id, Coverage.version(data), code, String.join(", ",abis), data.sha256(),
                !id.isEmpty() && data.format().equals("APK") && data.sha256().matches("(?i)[0-9a-f]{64}")
                        && Coverage.value(data,"android.split").isEmpty(), Coverage.androidLabel(data,id,code));
    }

    /** Windows NAT obscures application identity. Only offer the exact numeric endpoint as an alternative. */
    public static ObservationPlan.Candidate windowsTarget(Plan plan) {
        if (!plan.inventory().provider().equals("READY") || plan.inventory().devices().isEmpty()) return null;
        return plan.candidates().stream().filter(c->c.automatic() && c.explicit() && !c.local()
                && !ObservationPlan.address(c).isBlank()).findFirst().orElse(null);
    }

    public static Step step(Game game, Inventory inventory, Device selected) {
        if (!AndroidDevices.validPackage(game.packageName()) || PROVIDER.equals(game.packageName())) return Step.UNKNOWN_GAME;
        if (selected == null)
            return inventory.noxInstalled() && !inventory.noxRunning() && inventory.devices().isEmpty()
                    ? Step.START_NOX : Step.CHECK;
        if (!selected.online()) return Step.OFFLINE;
        if (selected.sdk()<23) return Step.UNSUPPORTED;
        App target = selected.game();
        if (target.presence()==Presence.ABSENT) return Step.ABSENT;
        if (!target.installed() || target.uid()<0) return Step.UNKNOWN_APP;
        if (target.sharedUid()) return Step.SHARED;
        App provider = selected.provider();
        if (provider.presence()==Presence.ABSENT) return Step.SETUP;
        if (!provider.installed() || provider.code()<0) return Step.CHECK;
        if (provider.code()<MIN_PROVIDER) return Step.UPDATE;
        if (provider.uid() == target.uid()) return Step.SHARED;
        return Step.READY;
    }
}
