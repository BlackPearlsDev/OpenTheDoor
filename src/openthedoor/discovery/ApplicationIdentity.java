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

    public static final ApplicationIdentity MIXED=new ApplicationIdentity("","","",-1,"",-1,"",
            "MIXED","UNKNOWN",-1,"UNKNOWN","UNKNOWN","");

    public String explanation(){
        if(origin.equals("MIXED"))return "MIXED";
        if(origin.equals("PCAPDROID") && uid<0)return "UID_MINUS_ONE";
        if(origin.startsWith("ANDROID_") && !origin.equals("ANDROID_SOCKET"))return origin.substring(8);
        if(origin.equals("PCAPDROID") && confidence.equals("UNKNOWN"))return "UID_UNKNOWN";
        if(origin.equals("ANDROID_SOCKET"))return "SOCKET";
        if(origin.equals("UNKNOWN"))return "NO_EVIDENCE";
        return "";
    }

    public ApplicationIdentity {
        device=clean(device);display=clean(display);packageName=clean(packageName);process=clean(process);
        instance=clean(instance);version=clean(version);
        if(!Set.of("PCAPDROID_UID","PCAPDROID","PCAPNG","WINDOWS_TCP","WINDOWS_UDP","ANDROID_SOCKET","MIXED",
                "ANDROID_MISSING","ANDROID_SHORT","ANDROID_INVALID","ANDROID_SHARED","ANDROID_ADB","ANDROID_UID_UNKNOWN").contains(origin))origin="UNKNOWN";
        if(!Set.of("HIGH","MEDIUM","LOW").contains(confidence))confidence="UNKNOWN";
        if(!Set.of("SOURCE","DESTINATION").contains(side))side="UNKNOWN";
        if(!Set.of("GAME","SYSTEM","OTHER").contains(group))group="UNKNOWN";
        if(group.equals("GAME") && !confidence.equals("HIGH") && !(Set.of("WINDOWS_TCP","ANDROID_SOCKET").contains(origin) && confidence.equals("MEDIUM")))group="UNKNOWN";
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
                && packageName.equals(other.packageName) && device.equals(other.device)
                && (origin.equals(other.origin) || uid>=0 && !packageName.isEmpty()
                    && Set.of("PCAPDROID_UID","ANDROID_SOCKET").contains(origin)
                    && Set.of("PCAPDROID_UID","ANDROID_SOCKET").contains(other.origin));
    }
    public String direction(String fallback){
        return switch(side){
            case "SOURCE" -> "SENT";
            case "DESTINATION" -> "RECEIVED";
            default -> fallback;
        };
    }
}
