package openthedoor.desktop;

import java.util.function.Consumer;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import openthedoor.scan.ExternalAnalyzers;
import openthedoor.scan.ExternalAnalyzers.Tool;
import openthedoor.scan.ExternalAnalyzers.State;

import static openthedoor.desktop.Controls.*;

final class ExternalPane {
    private final Workspace ui;
    ExternalPane(Workspace ui){this.ui=ui;}
    private String t(String key){return ui.t(key);}
    void edit(Tool current,Consumer<Tool> save){
        ui.async(ExternalAnalyzers::detect,tool->show(current,tool,save));
    }
    private void show(Tool current,Tool tool,Consumer<Tool> save){
        var dialog=new Dialog<ButtonType>();
        dialog.setTitle(t("ext.title"));
        ExplorerControls.style(ui,dialog);
        var pane=dialog.getDialogPane();
        pane.setId("externalManager");
        var done=new ButtonType(t("apply"),ButtonBar.ButtonData.OK_DONE);
        pane.getButtonTypes().setAll(done,new ButtonType(t("cancel"),ButtonBar.ButtonData.CANCEL_CLOSE));
        var enabled=new CheckBox(t("ext.consent"));
        enabled.setWrapText(true);
        enabled.setId("allowAapt");
        enabled.setDisable(tool.state()!=State.AVAILABLE);
        enabled.setSelected(!enabled.isDisabled() && current!=null && current.hash().equals(tool.hash())
                && current.binary().equals(tool.binary()));
        var state=label("","section");
        Runnable refresh=()->state.setText("AAPT2  ·  "+tool.version()+"  ·  "+t("ext."+tool.state().name())
                +(!enabled.isDisabled()&&!enabled.isSelected()?"  /  "+t("ext.DISABLED"):""));
        enabled.selectedProperty().addListener((o,old,value)->refresh.run());
        refresh.run();
        var body=new VBox(10,label(t("ext.builtIn"),"section"),note(t("ext.offline")),new Separator(),
                state,note(t("ext.description")),note(t("ext.license")));
        if(tool.binary()!=null){
            var path=new TextField(tool.binary().toString());
            path.setEditable(false);
            body.getChildren().add(path);
        }
        if(!tool.hash().isEmpty())body.getChildren().add(note("SHA-256  "+tool.hash()));
        body.getChildren().addAll(note(t("ext.warning")),enabled);
        var url=new TextField("https://developer.android.com/studio/intro/update#sdk-manager");
        url.setEditable(false);
        var help=new TitledPane(t("ext.setup"),new VBox(8,note(t("ext.steps")),url));
        help.setExpanded(tool.state()!=State.AVAILABLE);
        body.getChildren().add(help);
        var scroll=new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportWidth(570);
        scroll.setPrefViewportHeight(Math.min(510,ui.stage.getHeight()*0.68));
        pane.setContent(scroll);
        dialog.showAndWait().filter(done::equals).ifPresent(button->save.accept(enabled.isSelected()?tool:null));
    }
}
