package openthedoor.desktop;

import java.util.Locale;
import java.util.ResourceBundle;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Tooltip;

final class InspectorText {
    private static final ResourceBundle EN=load(Locale.ROOT), FR=load(Locale.FRENCH);
    private static ResourceBundle load(Locale locale){
        return ResourceBundle.getBundle("openthedoor.desktop.messagesInspector",locale,
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
    }

    final Workspace ui;
    InspectorText(Workspace ui){this.ui=ui;}
    String t(String code){
        if(code==null||code.isBlank())return "—";
        var b=ui.french()?FR:EN;
        return b.containsKey(code)?b.getString(code):code;
    }
    Button btn(String code,Runnable run,String... classes){
        var b=Controls.button(t(code),run,classes);
        b.getStyleClass().add("compact");
        b.setId("pi-"+code);
        if(t(code+"Hint").equals(code+"Hint"))return b;
        b.setAccessibleText(t(code+"Hint"));
        b.setTooltip(new Tooltip(t(code+"Hint")));
        return b;
    }
    ComboBox<String> choices(String name,String... keys){
        var b=new ComboBox<String>();
        b.setId("pi-"+name);
        b.setAccessibleText(t(name));
        b.setConverter(NetworkControls.display(this::t));
        b.getItems().addAll(keys);
        b.getSelectionModel().selectFirst();
        return b;
    }
    static void visible(Node node,boolean on){node.setVisible(on);node.setManaged(on);}
}
