package openthedoor.desktop;

import java.util.*;
import java.util.function.*;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import openthedoor.lab.Protocol.*;
import openthedoor.scenario.*;
import static openthedoor.scenario.Scenario.*;
import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.NetworkControls.*;

class ServerUi extends LabUi {
    private static final ResourceBundle EN=load(Locale.ROOT),FR=load(Locale.FRENCH);
    private static ResourceBundle load(Locale locale){
        return ResourceBundle.getBundle("openthedoor.desktop.messagesServers",locale,
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
    }
    ServerUi(Workspace ui){super(ui);}
    @Override String prefix(){return "sv-";}
    @Override String t(String key){
        if(key==null||key.isBlank())return "—";
        var bundle=ui.french()?FR:EN;
        return bundle.containsKey(key)?bundle.getString(key):key;
    }
    <T> ComboBox<T> options(String key,List<T> values,T current,Function<T,String> show){
        ComboBox<T> c=combo(key,show);
        c.getItems().setAll(values);
        c.setValue(current);
        return c;
    }
    static String id(String root,List<String> used){
        for(int i=1;;i++)if(!used.contains(root+i))return root+i;
    }
    static <T> T require(T v){
        if(v==null || v instanceof String s&&s.isBlank())throw new IllegalArgumentException("missing");
        return v;
    }
    static String validId(String value){
        if(!value.matches("[A-Za-z_][A-Za-z_0-9]{0,47}"))throw new IllegalArgumentException("idHelp");
        return value;
    }
    static Flow blocks(Flow f,List<Block> nodes,List<Edge> edges){
        return new Flow(f.id(),f.name(),f.listener(),f.priority(),nodes,edges);
    }
    static Server flows(Server s,List<Flow> flows){
        return new Server(s.format(),s.id(),s.name(),s.description(),s.author(),s.version(),s.listeners(),
                s.profiles(),flows,s.variables(),s.states(),s.initial(),s.terminal(),s.tests(),s.limits());
    }
    static String summary(Block b){
        return b.id()+(b.title().isBlank()?"":" · "+clip(b.title(),45));
    }
}
