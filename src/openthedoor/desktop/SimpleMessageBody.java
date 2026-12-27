package openthedoor.desktop;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.layout.StackPane;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

/** Style the already masked representation. Never parse markup or load external resources. */
final class SimpleMessageBody extends StackPane {
    private static final Set<String> LITERALS=Set.of("true","false","null","GET","HEAD","POST","PUT","DELETE","PATCH","OPTIONS");
    private final TextArea plain=new TextArea();
    private final TextFlow flow=new TextFlow();
    private final ScrollPane scroll=new ScrollPane(flow);
    private final SimpleWorkspace workspace;
    final Button toggle;
    private boolean colors,plainMode;
    private String previous="";

    SimpleMessageBody(SimpleWorkspace workspace) {
        this.workspace=workspace;
        plain.setId("simple-content");
        plain.setAccessibleText(workspace.t("content"));
        plain.setPromptText(workspace.t("select"));
        plain.setEditable(false);
        plain.setWrapText(true);
        plain.getStyleClass().add("simple-content");
        plain.setMinSize(0,0);
        plain.setPrefRowCount(5);
        flow.setId("simple-highlight");
        flow.setLineSpacing(2);
        flow.setMinWidth(0);
        flow.setPadding(new Insets(9,14,9,14));
        scroll.setId("simple-syntax");
        scroll.setFitToWidth(true);
        scroll.setFocusTraversable(true);
        scroll.setMinSize(0,0);
        toggle=GuideUi.link("simple-plain","",()->{plainMode=!plainMode;mode();});
        getChildren().addAll(plain,scroll);
        setMinSize(0,42);
        mode();
    }

    private void mode(){
        boolean rich=colors && !plainMode;
        scroll.setVisible(rich);scroll.setManaged(rich);
        plain.setVisible(!rich);plain.setManaged(!rich);
        toggle.setVisible(colors);toggle.setManaged(colors);
        toggle.setText(workspace.t(rich?"plain":"colors"));
    }

    String displayed(){return plain.getText();}

    void display(String value,String format){
        if(previous.equals(format) && displayed().equals(value))return;
        previous=format;
        plain.setText(value);
        plain.positionCaret(0);
        flow.getChildren().clear();
        var pieces=format.isEmpty()?List.<Text>of():tokens(value,format);
        colors=!pieces.isEmpty();
        if(colors)flow.getChildren().setAll(pieces);
        scroll.setAccessibleText(colors?value:"");
        scroll.setVvalue(0);
        mode();
    }

    // One linear scan with a fixed node limit. Large values keep the selectable text view.
    private static List<Text> tokens(String s,String format){
        if(s.isEmpty() || s.length()>12288)return List.of();
        var parts=new ArrayList<Text>();
        int start=0;
        boolean xml=format.contains("XML"), http=format.contains("HTTP");
        for(int i=0;i<s.length();){
            int pos=i;
            char c=s.charAt(i++);
            String style;
            if(c=='"'){
                while(i<s.length()){
                    char next=s.charAt(i++);
                    if(next=='\\' && i<s.length())i++;
                    else if(next=='"')break;
                }
                int after=i;
                while(after<s.length() && s.charAt(after)==' ')after++;
                style=after<s.length() && s.charAt(after)==':'?"key":"value";
            }else if(xml && c=='<'){
                while(i<s.length() && s.charAt(i++)!='>'){}
                style="key";
            }else if(Character.isLetterOrDigit(c) || c=='#' || c=='-'){
                while(i<s.length() && word(s.charAt(i)))i++;
                if(c=='#' || http && i<s.length() && s.charAt(i)==':')style="key";
                else if(Character.isDigit(c) || c=='-' && i>pos+1 && Character.isDigit(s.charAt(pos+1))
                        || LITERALS.contains(s.substring(pos,i)))style="literal";
                else continue;
            }else continue;
            if(pos>start)parts.add(new Text(s.substring(start,pos)));
            var piece=new Text(s.substring(pos,i));
            piece.getStyleClass().add("syntax-"+style);
            parts.add(piece);
            start=i;
            if(parts.size()>=384)return List.of();
        }
        if(!parts.isEmpty() && start<s.length())parts.add(new Text(s.substring(start)));
        return parts;
    }

    private static boolean word(char c){
        return Character.isLetterOrDigit(c) || c=='_' || c=='-' || c=='.';
    }
}
