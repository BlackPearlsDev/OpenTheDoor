package openthedoor.desktop;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.function.Consumer;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import openthedoor.network.Certificates;
import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.NetworkControls.*;
import static openthedoor.desktop.ExplorerControls.date;

/** Never store unlock secrets in the workspace or in the lifetime of a screen. */
final class CertificatePane {
    private final Workspace ui;

    CertificatePane(Workspace ui){ this.ui=ui; }

    private String t(String key){return ui.t(key);}

    char[] unlock(String name) {
        var password = new PasswordField();
        password.setAccessibleText(t("netPassword"));
        password.setId("netUnlock");
        var dialog = dialog(ui,t("netUnlockTitle"),"netUnlockDialog",
                new VBox(10,label(name,"section"),labeled(t("netPassword"),password),note(t("netPasswordLocal"))),405);
        var ok = new ButtonType(t("apply"),ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(ok, new ButtonType(t("cancel"),ButtonBar.ButtonData.CANCEL_CLOSE));
        dialog.setOnShown(e->password.requestFocus());
        try {
            return dialog.showAndWait().orElse(null)==ok ? password.getText().toCharArray() : null;
        } finally {password.clear();}
    }

    private FileChooser chooser(boolean cert) {
        var files=new FileChooser();
        files.setTitle(t(cert?"netPublic":"netCertificates"));
        files.getExtensionFilters().add(cert?new FileChooser.ExtensionFilter("X.509 DER","*.cer"):
                new FileChooser.ExtensionFilter("PKCS#12","*.p12","*.pfx"));
        if(cert) files.setInitialFileName("localhost.cer");
        return files;
    }

    void open(String current,Consumer<String> assignment) {
        var path = field("netCertFile",current,"PKCS#12");
        path.setEditable(false);
        var name = field("netCertName","OpenTheDoor localhost",t("netName"));
        var password = new PasswordField();
        password.setAccessibleText(t("netPassword"));
        password.setId("netCertPassword");
        var details = new TextArea();
        details.setEditable(false);
        details.setWrapText(true);
        details.setPrefRowCount(6);
        details.setId("netCertDetails");
        details.setPromptText(t("netCertHelp"));
        var body = new VBox(10,note(t("netCertTrust")));
        var dialog=dialog(ui,t("netCertificates"),"certManager",body,530);
        var select = new ButtonType(t("netUseCertificate"),ButtonBar.ButtonData.OK_DONE);
        var done = new ButtonType(t("netClose"),ButtonBar.ButtonData.CANCEL_CLOSE);
        var pane=dialog.getDialogPane();
        if(assignment!=null) {
            pane.getButtonTypes().add(select);
            pane.lookupButton(select).setDisable(true);
        }
        pane.getButtonTypes().add(done);
        var status = note("");
        class Operation {
            void run(boolean generate,boolean export) {
                var files=chooser(export);
                String source=path.getText();
                Path dest=null;
                if(generate || export){
                    if (generate) files.setInitialFileName("localhost.p12");
                    var chosen=files.showSaveDialog(dialog.getDialogPane().getScene().getWindow());
                    if (chosen==null)return;
                    dest=chosen.toPath().toAbsolutePath().normalize();
                }
                if(generate)source=dest.toString();
                if(source.isBlank()){ status.setText(t("netChooseCert")); return; }
                String label=name.getText().strip();
                Path input;
                try { input=Path.of(source); }
                catch(java.nio.file.InvalidPathException ex){status.setText(t("netCertError"));return;}
                char[] secret=password.getText().toCharArray();
                password.clear();
                var output=dest;
                if(assignment!=null)pane.lookupButton(select).setDisable(true);
                status.setText(t("workingLocal"));
                details.clear();
                body.setDisable(true);
                ui.async(()->{
                    try {
                        if(generate)return Certificates.generate(input,label,secret);
                        if(export)Certificates.export(input,secret,output);
                        return Certificates.inspect(input,secret);
                    } finally { Arrays.fill(secret,'\0'); }
                },info->{
                    body.setDisable(false);
                    path.setText(input.toString());
                    details.setText(describe(info));
                    boolean valid="VALID".equals(info.state());
                    status.setText(t(export?"fileSaved":generate?"netCertCreated":"netCertChecked"));
                    if(assignment!=null)pane.lookupButton(select).setDisable(!valid);
                },()->{
                    body.setDisable(false);
                    status.setText(t("netCertError"));
                });
            }
        }
        var operation = new Operation();
        var browse=action(ui,"netImport","netCertImport",()->{
            var input=chooser(false).showOpenDialog(pane.getScene().getWindow());
            if(input!=null) {
                path.setText(input.toPath().toAbsolutePath().normalize().toString());
                details.clear();
                status.setText(t("netCertHelp"));
                if(assignment!=null)pane.lookupButton(select).setDisable(true);
            }
        });
        var make=action(ui,"netGenerate","netCertCreate",()->operation.run(true,false),"primary");
        var inspect=action(ui,"netInspect","netCertRead",()->operation.run(false,false));
        var export=action(ui,"netPublic","netCertExport",()->operation.run(false,true));
        body.getChildren().addAll(row(8,path,browse),row(10,labeled(t("netNewCertName"),name),
                labeled(t("netPassword"),password)),note(t("netCertPasswordHint")),actions(make,inspect,export),
                status,details,note(t("netPasswordLocal")));
        try {
            if(dialog.showAndWait().orElse(null)==select && assignment!=null)assignment.accept(path.getText());
        } finally {password.clear();}
    }

    private String describe(Certificates.Info i){
        return i.name()+" · "+i.type()+" · "+ui.translated("netCertState.",i.state())+"\n"
                +t("netCreated")+"   "+date(i.created())+"    ·    "+t("netExpires")+"   "+date(i.expires())
                +"\n"+t("netNames")+"   "+i.names()+"\nSHA-256   "+i.sha256();
    }
}
