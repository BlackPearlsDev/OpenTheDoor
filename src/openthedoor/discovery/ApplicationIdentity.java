package openthedoor.discovery;

import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/** Private, immutable evidence at capture time. The owner is not necessarily the packet sender. */
public record ApplicationIdentity(String device,String display,String packageName,long uid,String process,long pid,
                                  String instance,String origin,String confidence,long at,String side,String group,
                                  String version) {
    private static final Pattern UNSAFE=Pattern.compile("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]");
    public static final ApplicationIdentity UNKNOWN=new ApplicationIdentity("","","",-1,"",-1,"",
            "UNKNOWN","UNKNOWN",-1,"UNKNOWN","UNKNOWN","");

    public ApplicationIdentity {
        device=clean(device);display=clean(display);packageName=clean(packageName);process=clean(process);
        instance=clean(instance);version=clean(version);
        if(!Set.of("PCAPDROID_UID","PCAPDROID","PCAPNG","WINDOWS_TCP","WINDOWS_UDP").contains(origin))origin="UNKNOWN";
        if(!Set.of("HIGH","MEDIUM","LOW").contains(confidence))confidence="UNKNOWN";
        if(!Set.of("SOURCE","DESTINATION").contains(side))side="UNKNOWN";
        if(!Set.of("GAME","SYSTEM","OTHER").contains(group))group="UNKNOWN";
        if(group.equals("GAME") && !confidence.equals("HIGH") && !(origin.equals("WINDOWS_TCP") && confidence.equals("MEDIUM")))group="UNKNOWN";
        if(confidence.equals("UNKNOWN")){
            display="";group="UNKNOWN";
        }else if(display.isBlank())display=packageName.isBlank()?process:packageName;
    }
    private static String clean(String value){
        String text=Objects.toString(value,"");
        return UNSAFE.matcher(text.substring(0,Math.min(text.length(),256))).replaceAll(" ").strip();
    }

    /** Ignore side, label and timestamp when comparing the owner in a single recording. */
    public boolean sameOwner(ApplicationIdentity other){
        return uid==other.uid && pid==other.pid && instance.equals(other.instance)
                && packageName.equals(other.packageName) && origin.equals(other.origin) && device.equals(other.device);
    }
    public String direction(String fallback){
        return switch(side){
            case "SOURCE" -> "SENT";
            case "DESTINATION" -> "RECEIVED";
            default -> fallback;
        };
    }
}
