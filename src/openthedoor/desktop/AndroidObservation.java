package openthedoor.desktop;

import java.util.List;
import javafx.scene.Node;
import javafx.scene.layout.VBox;
import openthedoor.android.AndroidDevices.Device;
import openthedoor.android.AndroidLive;
import openthedoor.android.AndroidPlan;
import openthedoor.android.AndroidPlan.Game;
import openthedoor.discovery.CaptureService;
import openthedoor.discovery.Discovery.Summary;
import openthedoor.inspection.ObservationPlan.Candidate;
import openthedoor.storage.ObservationStatus;
import static openthedoor.desktop.GuideUi.*;

/** Binds one immutable Android selection to one live job, including the consent interval. */
final class AndroidObservation {
    private final GuidedPane guide;
    private final Device selected;
    private final Game game;
    private final AndroidLive live;
    private final String label, packageName;
    private final boolean deep;
    long checked;
    String match="";

    AndroidObservation(GuidedPane guide,Device device,Game game,AndroidLive live,boolean deep){
        this.guide=guide;this.game=game;this.selected=device;this.live=live;this.deep=deep;
        label=GuidedPane.clean(device.label())+" · "+device.serial();
        packageName=game.packageName();
    }

    AndroidObservation(GuidedPane guide,Summary source){
        this.guide=guide;game=null;selected=null;live=null;deep=source.keepBytes();
        label="Android · "+source.name().substring(0,Math.min(10,source.name().length()));
        packageName=source.filter();
    }

    private String t(String key){return guide.t(key);}
    String subject(){return label+"    ·    "+packageName+"    ·    "+t(deep?"record":"metadata");}

    String message(ObservationStatus status,String fallback){
        if(live==null)return fallback;
        if(!status.active()){
            String end=status.issue().startsWith("ANDROID_")?guide.ui.discovery.t(status.issue()):fallback;
            if(live.cleanup()!=AndroidLive.Cleanup.NONE)end+="   "+t("cleanup."+live.cleanup());
            return end;
        }
        return switch(live.phase()){
            case CONSENT -> guide.single()?guide.simple.t("allow"):t("androidAllow");
            case PROBING -> t("androidProbing");
            case CHECKING -> t("androidChecking");
            case CONNECTED -> status.packets()==0?t("androidLaunch").formatted(GuidedPane.clean(selected.label())):fallback;
            case CLOSED -> t("stopping");
        };
    }

    Node diagnose(GuideMonitor monitor,ObservationStatus status,boolean encrypted){
        var box=new VBox(8,caption(subject()));
        var details=text(status==null?t("androidChecking"):message(status,t(status.active()?"receiving":"off")));
        box.getChildren().add(details);
        if(status!=null && status.packets()>0)box.getChildren().add(text(t(encrypted?"androidEncrypted":"androidScope")));
        else if(live!=null && live.phase()==AndroidLive.Phase.CONNECTED)box.getChildren().add(text(t("androidSilent")));
        if(live!=null && status!=null && status.active()){
            var result=caption(t("androidChecking"));
            box.getChildren().add(result);
            var devices=monitor.devices;
            guide.ui.async(()->{
                var list=devices.inventory(packageName);
                var now=list.devices().stream().filter(d->d.serial().equals(selected.serial())).findFirst().orElse(null);
                if(now==null)return selected.label().equals("NoxPlayer")&&!list.noxRunning()?"NOX_CLOSED":"ANDROID_OFFLINE";
                var step=AndroidPlan.step(game,list,now);
                if(step!=AndroidPlan.Step.READY)return "ANDROID_"+step;
                if(!now.game().equals(selected.game()) || !now.provider().equals(selected.provider()))return "ANDROID_CHANGED";
                return "ANDROID_AVAILABLE";
            },code->result.setText(guide.ui.discovery.t(code)),()->result.setText(t("androidUnknown")));
        }
        return box;
    }

    /** Correlation is descriptive only. No addresses from the APK are used to narrow the Android VPN. */
    void correlate(CaptureService service,ObservationStatus status,List<Candidate> hints){
        checked=status.saved();
        if(hints.isEmpty() || !match.isEmpty())return;
        guide.ui.async(()->{
            var recent=ObservationStatus.contacts(service,status.id());
            for(var c:hints.stream().limit(512).toList()){
                if(c.port()==0 || c.transport().isEmpty())continue;
                for(var contact:recent)if(c.port()==contact.port() && c.transport().equals(contact.transport())
                        && (c.host().equalsIgnoreCase(contact.host()) || c.host().equalsIgnoreCase(contact.domain())))
                    return c;
            }
            return null;
        },candidate->{
            if(candidate!=null){
                match=guide.candidate(candidate);
                if(candidate.secondary())match+="   ·   "+t("matchSecondary");
                else if(java.util.Set.of("API","BACKEND","LOGIN").contains(candidate.category()))match+="   ·   "+t("matchPrimary");
                if(guide.monitor.capture.equals(status.id()) && !status.active())guide.refresh();
            }
        });
    }
}
