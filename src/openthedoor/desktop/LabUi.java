package openthedoor.desktop;

import java.util.*;
import java.util.function.*;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.NetworkControls.*;

/** Shared, localized, keyboard-accessible controls for profile and field editors. */
class LabUi {
    final Workspace ui;
    private static final ResourceBundle EN=load(Locale.ROOT),FR=load(Locale.FRENCH);
    private static ResourceBundle load(Locale locale){
        return ResourceBundle.getBundle("openthedoor.desktop.messagesLab",locale,
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
    }
    LabUi(Workspace ui){this.ui=ui;}
    String prefix(){return "lab-";}
    String t(String code){
        if(code==null||code.isBlank())return "—";
        var words=ui.french()?FR:EN;
        return words.containsKey(code)?words.getString(code):code;
    }
    String diagnostic(Exception e){
        if(e instanceof NumberFormatException)return t("numbers");
        if(!(e instanceof IllegalArgumentException)||e.getMessage()==null)return t("failed");
        String code=clip(e.getMessage(),160);
        String key=code.substring(code.lastIndexOf(' ')+1);
        return (t(key).equals(key)?t("invalid"):t(key))+"  ·  "+code;
    }
    static String clip(String s,int n){return s.length()>n?s.substring(0,n)+"…":s;}
    Button btn(String key,Runnable action,String... styles){
        var b=button(t(key),action,styles);
        b.getStyleClass().add("compact");
        b.setId(prefix()+key);
        if(!t(key+"Help").equals(key+"Help")) {
            b.setAccessibleHelp(t(key+"Help"));
            b.setTooltip(new Tooltip(t(key+"Help")));
        }
        return b;
    }
    TextField input(String key,Object value){
        return field(prefix()+key,String.valueOf(value),t(key));
    }
    <T> ComboBox<T> combo(String key,Function<T,String> show){
        ComboBox<T> c=new ComboBox<>();
        c.setId(prefix()+key);
        c.setAccessibleText(t(key));
        c.setPromptText(t(key));
        c.setConverter(display(show));
        c.setMinWidth(80);
        c.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(c,Priority.ALWAYS);
        return c;
    }
    ComboBox<String> choose(String key,String current,String... keys){
        var c=combo(key,this::t);
        c.getItems().setAll(keys);
        c.setValue(current);
        return c;
    }
    <T> TableView<T> grid(String id,String empty){
        TableView<T> grid=new TableView<>();
        grid.setId(prefix()+id);
        grid.setAccessibleText(t(id));
        grid.setPlaceholder(note(t(empty)));
        grid.setMinSize(0,88);
        grid.setPrefHeight(170);
        VBox.setVgrow(grid,Priority.ALWAYS);
        return grid;
    }
    static VBox stack(Node... nodes){
        VBox box=new VBox(7,nodes);
        box.setPadding(new Insets(7));
        box.setMinWidth(0);
        VBox.setVgrow(box,Priority.ALWAYS);
        return box;
    }
    static ScrollPane scroll(Node content){
        var scroll=new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setFitToHeight(true);
        return scroll;
    }
    static String text(TextInputControl input){return input.getText().strip();}
    static int number(TextInputControl input){return Integer.parseInt(text(input));}
    static <T> T pick(TableView<T> grid){return grid.getSelectionModel().getSelectedItem();}
    VBox named(String key,Node field){return labeled(t(key),field);}
    void form(String title,Runnable apply,Node... fields){
        var warning=note("");
        warning.getStyleClass().add("warning");
        var content=stack(fields);
        content.getChildren().add(warning);
        var window=dialog(ui,t(title),prefix()+title+"Dialog",content,635);
        var ok=new ButtonType(t("apply"),ButtonBar.ButtonData.OK_DONE);
        var pane=window.getDialogPane();
        pane.getButtonTypes().addAll(ok,new ButtonType(ui.t("cancel"),ButtonBar.ButtonData.CANCEL_CLOSE));
        var button=(Button)pane.lookupButton(ok);
        button.setId(prefix()+"apply");
        button.getStyleClass().add("primary");
        button.addEventFilter(ActionEvent.ACTION,e->{
            try{apply.run();}
            catch(IllegalArgumentException ex){
                warning.setText(diagnostic(ex));
                if(pane.getContent() instanceof ScrollPane sc)sc.setVvalue(1);
                e.consume();
            }
        });
        window.show();
    }
    static <T> List<T> update(List<T> previous,int index,T next){
        List<T> fields=new ArrayList<>(previous);
        if(next==null)fields.remove(index);
        else if(index<0)fields.add(next);
        else fields.set(index,next);
        return fields;
    }
}
