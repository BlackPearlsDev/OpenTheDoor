package openthedoor.desktop;

import java.util.*;
import openthedoor.network.Check;

final class NetworkText {
    private static final ResourceBundle EN=load(Locale.ROOT), FR=load(Locale.FRENCH);
    private static ResourceBundle load(Locale locale){
        return ResourceBundle.getBundle("openthedoor.desktop.messagesNetwork",locale,
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
    }
    static String t(Workspace ui,String code){
        var b=ui.french()?FR:EN;
        return b.containsKey(code)?b.getString(code):code;
    }
    static String kind(Workspace ui,String code){return t(ui,code);}
    static String error(Workspace ui,String code){return t(ui,code);}
    static String check(Workspace ui,Check check){
        if(check.detail().startsWith("HTTP "))return check.detail()+" · "+t(ui,check.status().equals("WARNING")?"httpStatus":"REPLIED");
        return t(ui,check.detail());
    }
}
