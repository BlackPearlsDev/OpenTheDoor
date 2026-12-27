package openthedoor.desktop;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import java.util.MissingResourceException;
import java.util.Set;
import javafx.geometry.Insets;
import javafx.scene.control.ButtonBar;
import javafx.stage.FileChooser;
import openthedoor.storage.ClientLog;
import javafx.scene.control.ButtonType;
import javafx.scene.layout.VBox;
import openthedoor.storage.AutoMessages.Row;
import static openthedoor.desktop.GuideUi.*;

/** Keep the application, the device, the direction and the remote endpoint independent. */
final class SimpleMessageDetails {
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());
    private final SimpleWorkspace workspace;
    SimpleMessageDetails(SimpleWorkspace workspace){this.workspace=workspace;}
    private String t(String key){return workspace.t(key);}
    private String available(String value){return value==null || value.isBlank()?t("unknown"):value;}

    String application(Row r){
        var id=r.identity();
        if(id.group().equals("UNKNOWN") || !id.confidence().equals("HIGH"))
            return id.display().isBlank() || id.confidence().equals("UNKNOWN")?t("unknownApp"):id.display()+" ?";
        if(!id.display().isBlank())return id.display();
        if(!id.packageName().isBlank())return id.packageName();
        return id.process().isBlank()?t("unknownApp"):id.process();
    }
    String server(Row r){return r.destination().isBlank()?"—":r.destination();}
    private String meaning(String prefix,String code){
        try{return t(prefix+"."+code);}
        catch(MissingResourceException unknown){return t("unknown");}
    }
    String note(Row r){
        if(r.category().equals("ENCRYPTED") && r.note().equals("CANDIDATE"))return t("protectedCandidate");
        return meaning("note",r.note());
    }
    String format(String code){
        return code.replace("UNKNOWN",t("unknown")).replace("PROFILE",t("profile"));
    }
    String format(Row r){
        String label=format(r.format());
        return switch(r.note()){
            case "CANDIDATE","FRAMED","FRAMED_PREVIEW","PROTO_WIRE" -> label+" ?";
            default -> label;
        };
    }
    String preview(Row r){
        return r.category().equals("BINARY") || r.category().equals("UNKNOWN") ||
                r.category().equals("ENCRYPTED") || r.preview().isBlank()?note(r):r.preview();
    }
    boolean binary(Row r){
        return (r.category().equals("BINARY") || r.category().equals("UNKNOWN")) &&
                !r.content().isBlank() && !r.note().equals("UNSUPPORTED");
    }
    String title(Row r){
        var format=format(r);
        if(r.category().equals("ENCRYPTED"))return format+"   ·   "+
                t(r.note().equals("CANDIDATE")?"possibleProtection":"protected");
        if(r.note().equals("NO_BYTES"))return format+"   ·   "+t("metadata");
        if(r.note().equals("DECODED") && r.stage().equals("REASSEMBLED"))
            return format+"   ·   "+t("stage.REASSEMBLED");
        return format+"   ·   "+note(r);
    }
    String detail(Row r,boolean raw){
        boolean encrypted=r.category().equals("ENCRYPTED");
        if(!encrypted && !r.content().isBlank() && (r.category().equals("READABLE") || raw && binary(r)))return r.content();
        var body=new StringBuilder();
        if(r.note().equals("TCP_RESET"))body.append(t("resetHelp"));
        else if(encrypted || Set.of("NO_BYTES","CONFLICT","UNSUPPORTED").contains(r.note()))body.append(note(r));
        else{
            body.append(t("unknownExplanation"));
            if(r.note().equals("GAP") || r.note().equals("TRUNCATED"))body.append("  ").append(note(r));
        }
        body.append("\n\n").append(application(r)).append("   ·   ").append(t("dir."+r.direction()));
        if(!r.destination().isBlank())body.append("   ·   ").append(r.destination());
        if(!r.identity().explanation().isBlank())body.append("\n").append(meaning("why",r.identity().explanation()));
        body.append("\n").append(r.transport()).append("   ·   ").append(t("size").formatted(r.size()));
        return body.toString();
    }

    void open(Workspace ui,Row r){
        var id=r.identity();
        var pane=new VBox(8,section(application(r)),fact(t("deviceName"),available(id.device())),
                fact(t("confidence"),t("confidence."+id.confidence())),fact(t("origin"),t("origin."+id.origin())));
        if(!id.explanation().isEmpty())pane.getChildren().add(caption(meaning("why",id.explanation())));
        else if(id.group().equals("UNKNOWN"))pane.getChildren().add(caption(t("unverified")));
        if(id.at()>0)pane.getChildren().add(fact(t("attributed"),DATE.format(Instant.ofEpochMilli(id.at()))));
        if(!id.instance().isBlank())pane.getChildren().add(fact(t("instance"),id.instance()));
        if(!id.packageName().isBlank())pane.getChildren().add(fact(t("package"),id.packageName()));
        if(!id.version().isBlank())pane.getChildren().add(fact(t("version"),id.version()));
        if(id.uid()>=0)pane.getChildren().add(fact("UID",Long.toString(id.uid())));
        if(!id.process().isBlank())pane.getChildren().add(fact(t("process"),id.process()));
        if(id.pid()>=0)pane.getChildren().add(fact("PID",Long.toString(id.pid())));
        pane.getChildren().addAll(section(t("connection")),
                fact(t("server"),available(r.destination())),fact(t("evidence"),meaning("server",r.serverOrigin())),
                fact(t("source"),available(r.sourceEndpoint())),fact(t("target"),available(r.targetEndpoint())),
                fact(t("direction"),t("dir."+r.direction())),caption(t("directionHelp")),
                fact(t("transport"),r.transport()),fact(t("format"),format(r)),
                fact(t("stage"),meaning("stage",r.stage())),fact(t("interpretation"),note(r)),
                fact(t("events"),r.seq()==r.lastSeq()?Long.toString(r.seq()):r.seq()+" – "+r.lastSeq()));
        if(!Objects.equals(r.note(),r.reason()) && !r.reason().isBlank())pane.getChildren().add(fact(t("reason"),meaning("note",r.reason())));
        pane.setPadding(new Insets(10,14,10,14));
        var comparison=caption("");
        comparison.setId("simple-log-result");
        comparison.managedProperty().bind(comparison.textProperty().isNotEmpty());
        var compare=link("simple-log-compare",t("compareLog"),()->{});
        compare.setTooltip(new javafx.scene.control.Tooltip(t("compareHelp")));
        compare.setOnAction(event->{
            var chooser=new FileChooser();
            chooser.setTitle(t("compareLog"));
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON Lines","*.jsonl"));
            var file=chooser.showOpenDialog(compare.getScene().getWindow());
            if(file==null)return;
            compare.setDisable(true);
            comparison.setText(t("comparing"));
            ui.async(()->ClientLog.compare(file.toPath(),r),result->{
                comparison.setText(meaning("comparison",result.name()));
                compare.setDisable(false);
            },()->{
                comparison.setText(t("comparison.INVALID"));
                compare.setDisable(false);
            });
        });
        pane.getChildren().addAll(compare,comparison);
        var dialog=NetworkControls.dialog(ui,t("infoTitle"),"simple-info-dialog",pane,620);
        dialog.getDialogPane().getButtonTypes().add(new ButtonType(t("close"),ButtonBar.ButtonData.CANCEL_CLOSE));
        dialog.show();
    }
}
