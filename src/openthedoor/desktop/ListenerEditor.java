package openthedoor.desktop;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Consumer;
import javafx.event.ActionEvent;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.DirectoryChooser;
import openthedoor.network.ListenerConfig;
import openthedoor.network.MockRoute;
import openthedoor.network.Transport;
import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.NetworkControls.*;

/** No DNS lookup, redirect, remote request or implicit listener start. */
final class ListenerEditor {
    private final Workspace ui;
    private final ListenerConfig base;
    private final ArrayList<MockRoute> rules;
    private final Label issue = note("");

    ListenerEditor(Workspace ui,ListenerConfig base) {
        this.ui=ui;
        this.base=base;
        rules=new ArrayList<>(base.mocks());
        issue.getStyleClass().add("warning");
        issue.setId("netIssue");
    }

    private String t(String key){return ui.t(key);}

    private TextField number(String id,int initial) {
        var f=field(id,String.valueOf(initial),t(id));
        f.setPrefColumnCount(7);
        return f;
    }

    private int read(TextField f,int min,int max) {
        try {
            int value=Integer.parseInt(f.getText().strip());
            if(value>=min && value<=max)return value;
        } catch(NumberFormatException ignored) {}
        f.requestFocus();
        throw new IllegalArgumentException(f.getId());
    }

    void open(boolean existing,Consumer<ListenerConfig> accept) {
        var name=field("netName",base.name(),t("netName"));
        var type=new ComboBox<Transport>();
        type.setId("netTransport");
        type.getItems().setAll(Transport.values());
        type.setValue(base.transport());
        type.setAccessibleText(t("transport"));
        var port=number("netPort",base.port());
        var host=field("netHost",base.host(),"127.0.0.1");
        var description=new TextArea(base.description());
        description.setId("netDescription");
        description.setWrapText(true);
        description.setPrefRowCount(2);
        description.setPrefColumnCount(25);
        var timeout=number("netTimeout",base.timeoutSeconds());
        var connections=number("netLimit",base.maxConnections());
        var max=number("netMax",base.maxBytes());
        var echo=new CheckBox(t("netEcho"));
        echo.setId("netEcho");
        echo.setSelected(base.echo());
        var route=field("netRoute",base.route(),"/ws");
        var tls=new ComboBox<String>();
        tls.setId("netTls");
        tls.getItems().addAll("AUTO","TLSv1.2","TLSv1.3");
        tls.setValue(base.tlsVersion());
        var cert=field("netCertificate",base.certificate(),"PKCS#12");
        cert.setEditable(false);
        var choose=action(ui,"netCertificates","netCertificateChoose",
                ()->new CertificatePane(ui).open(cert.getText(),cert::setText));
        var certBox=new VBox(6,row(8,cert,choose),note(t("netCertRequired")));
        var fallback=number("netFallback",base.fallback());
        var mockDir=field("netDirectory",base.mockDir(),t("netNoDir"));
        mockDir.setEditable(false);
        var pick=action(ui,"directory","netFolderChoose",()->{
            var directory=new DirectoryChooser();
            directory.setTitle(t("mocks"));
            var chosen=directory.showDialog(issue.getScene().getWindow());
            if (chosen!=null) mockDir.setText(chosen.toString());
        });
        var mocks=new VBox(8,rules(),row(7,mockDir,pick,action(ui,"clear","netClearDir",mockDir::clear)),
                labeled(t("netFallback"),fallback),note(t("netFileRisk")));
        var tlsChoice=labeled(t("netTls"),tls);
        var wsPath=labeled(t("netRoute"),route);
        var expert=new TitledPane(t("expert"),new VBox(9,labeled(t("netHost"),host),note(t("netHostHint")),
                row(10,labeled(t("netTimeout"),timeout),labeled(t("netLimit"),connections),labeled(t("netMax"),max)),
                labeled(t("netDescription"),description),tlsChoice));
        expert.setExpanded(!base.host().equals("127.0.0.1") || existing);
        var help=note("");
        Runnable adapt=()->{
            var current=type.getValue();
            show(mocks,current.http());
            show(wsPath,current.websocket());
            show(echo,!current.http());
            show(tlsChoice,current.secure());
            show(certBox,current.secure());
            help.setText(t("netGuide."+current));
        };
        adapt.run();
        type.valueProperty().addListener((o,old,current)->{
            if(!existing && name.getText().equals(old+" "+base.port()))name.setText(current+" "+base.port());
            adapt.run();
        });
        var settings = new VBox(10,row(12,labeled(t("netName"),name),labeled(t("transport"),type),
                labeled(t("netPort"),port)),note(t("netPortHint")),help,certBox,wsPath,echo,mocks,expert);
        var dialog=dialog(ui,t(existing?"netEdit":"netNew"),"listenerEditor",settings,575);
        var pane=dialog.getDialogPane();
        var scroll=pane.getContent();
        var body=new VBox(6,issue,scroll);
        VBox.setVgrow(scroll,Priority.ALWAYS);
        pane.setContent(body);
        var apply=new ButtonType(t("captureSave"),ButtonBar.ButtonData.OK_DONE);
        pane.getButtonTypes().addAll(apply,new ButtonType(t("cancel"),ButtonBar.ButtonData.CANCEL_CLOSE));
        var save=pane.lookupButton(apply);
        save.setId("netSave");
        final ListenerConfig[] result = {null};
        save.addEventFilter(ActionEvent.ACTION,event->{
            try {
                var current=type.getValue();
                if (name.getText().isBlank() || name.getText().length()>80)throw new IllegalArgumentException("NAME");
                if(current.secure() && cert.getText().isBlank())throw new IllegalArgumentException("CERTIFICATE");
                result[0]=new ListenerConfig(base.id(),name.getText().strip(),description.getText(),current,
                        host.getText().strip(),read(port,0,65535),read(timeout,1,3600),read(connections,1,512),
                        read(max,1,10485760),echo.isSelected(),current.websocket()?route.getText().strip():"/ws",
                        current.http()?rules:List.of(),current.http()?read(fallback,200,599):404,
                        current.http()?mockDir.getText():"",current.secure()?cert.getText():"",tls.getValue());
            } catch(IllegalArgumentException ex) {
                String key=switch(String.valueOf(ex.getMessage())){
                    case "CERTIFICATE" -> "netCertRequired";
                    case "MOCK" -> "netRuleError";
                    case "NAME" -> "netNameHint";
                    case "netPort" -> "netPortHint";
                    default -> "netInvalid";
                };
                issue.setText(t(key));
                expert.setExpanded(true);
                event.consume();
            }
        });
        if(dialog.showAndWait().orElse(null)==apply && result[0]!=null)accept.accept(result[0]);
    }

    private void show(javafx.scene.Node control,boolean visible){
        control.setManaged(visible);
        control.setVisible(visible);
    }

    private TitledPane rules(){
        var list=new ListView<MockRoute>();
        list.setId("netRoutes");
        list.setPrefHeight(102);
        list.setPlaceholder(note(t("netEmptyRules")));
        list.setCellFactory(v->new ListCell<>(){
            @Override protected void updateItem(MockRoute m,boolean empty) {
                super.updateItem(m,empty);
                setText(empty || m==null?null:m.method()+"  "+m.path()+"   ·   "+m.status()+"  "+m.contentType());
            }
        });
        list.getItems().setAll(rules);
        var add=action(ui,"netRuleNew","netRuleNew",()->rule(-1,list));
        var edit=action(ui,"netEdit","netRuleEdit",()->rule(list.getSelectionModel().getSelectedIndex(),list));
        var remove=action(ui,"netRemove","netRuleRemove",()->{
            rules.remove(list.getSelectionModel().getSelectedIndex());
            list.getItems().setAll(rules);
        },"danger");
        edit.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        remove.disableProperty().bind(edit.disableProperty());
        add.disableProperty().bind(javafx.beans.binding.Bindings.size(list.getItems()).greaterThanOrEqualTo(16));
        var panel=new TitledPane(t("netRules"),new VBox(6,list,actions(add,edit,remove)));
        panel.setExpanded(true);
        return panel;
    }

    private void rule(int index,ListView<MockRoute> list){
        MockRoute source=index<0?new MockRoute("GET","/",200,"application/json",java.util.Map.of(),
                "{\"ok\":true}".getBytes(StandardCharsets.UTF_8)):rules.get(index);
        var method=new ComboBox<String>();
        method.setId("netMethod");
        method.getItems().setAll(MockRoute.METHODS);
        method.setValue(source.method());
        var path=field("netRulePath",source.path(),"/");
        var status=number("netStatus",source.status());
        var mime=field("netMime",source.contentType(),"application/json");
        var headers=new TextArea();
        headers.setId("netHeaders");
        headers.setPromptText("X-Example: test");
        headers.setPrefRowCount(2);
        headers.setPrefColumnCount(25);
        source.headers().forEach((k,v)->headers.appendText(k+": "+v+"\n"));
        byte[] raw=source.body();
        String text=new String(raw,StandardCharsets.UTF_8);
        var hex=new CheckBox("HEX");
        hex.setId("netHex");
        hex.setSelected(!Arrays.equals(text.getBytes(StandardCharsets.UTF_8),raw) ||
                text.chars().anyMatch(c->Character.isISOControl(c) && c!='\n' && c!='\t'));
        var body=new TextArea(hex.isSelected()?HexFormat.of().formatHex(raw):text);
        body.setId("netBody");
        body.setWrapText(true);
        body.setPrefRowCount(4);
        body.setPrefColumnCount(25);
        var warning=note(t("netRuleHint"));
        var content=new VBox(9,row(8,labeled(t("netMethod"),method),labeled(t("netRoute"),path),labeled(t("netStatus"),status)),
                labeled("Content-Type",mime),labeled(t("netHeaders"),headers),row(8,label(t("netBody")),space(),hex),body,warning);
        var dialog=dialog(ui,t("netRules"),"mockEditor",content,510);
        var save=new ButtonType(t("apply"),ButtonBar.ButtonData.OK_DONE);
        var pane=dialog.getDialogPane();
        pane.getButtonTypes().addAll(save,new ButtonType(t("cancel"),ButtonBar.ButtonData.CANCEL_CLOSE));
        pane.lookupButton(save).setId("netRuleSave");
        pane.lookupButton(save).addEventFilter(ActionEvent.ACTION,e->{
            try {
                String key=path.getText().strip();
                for(int i=0;i<rules.size();i++) if(i!=index && rules.get(i).path().equals(key)
                        && rules.get(i).method().equals(method.getValue()))throw new IllegalArgumentException();
                var map=new LinkedHashMap<String,String>();
                for(String line:headers.getText().lines().toList()) if(!line.isBlank()){
                    int colon=line.indexOf(':');
                    if(colon<1 || map.putIfAbsent(line.substring(0,colon).strip(),line.substring(colon+1).strip())!=null)
                        throw new IllegalArgumentException();
                }
                if(body.getLength()>(4<<20))throw new IllegalArgumentException();
                byte[] bytes=hex.isSelected()?HexFormat.of().parseHex(body.getText().replaceAll("\\s",""))
                        :body.getText().getBytes(StandardCharsets.UTF_8);
                var next=new MockRoute(method.getValue(),key,read(status,200,599),mime.getText(),map,bytes);
                if(index<0)rules.add(next);
                else rules.set(index,next);
                list.getItems().setAll(rules);
            } catch(IllegalArgumentException error){
                e.consume();
                warning.setText(t("netRuleError"));
                warning.getStyleClass().add("warning");
            }
        });
        dialog.showAndWait();
    }
}
