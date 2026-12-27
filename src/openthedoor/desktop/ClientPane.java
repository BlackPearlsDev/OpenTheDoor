package openthedoor.desktop;

import java.net.*;
import java.util.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import openthedoor.network.*;
import openthedoor.detect.ProtocolDetector;
import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.NetworkControls.*;

final class ClientPane implements AutoCloseable {
    private final Workspace ui;
    private final NetworkService service;
    private volatile LocalTestClient client;
    private volatile boolean disposed;
    private volatile int generation;

    ClientPane(Workspace ui,NetworkService service){this.ui=ui;this.service=service;}
    private String t(String key){return NetworkText.t(ui,key);}
    @Override public void close(){disposed=true;drop();}
    private synchronized void drop(){
        generation++;
        var previous=client;
        client=null;
        if(previous!=null)Thread.startVirtualThread(previous::close);
    }
    private synchronized boolean install(int token,LocalTestClient next){
        if(disposed || token!=generation){next.close();return false;}
        client=next;
        return true;
    }
    Node view(String id){return new Form(id).view();}
    private final class Form {
        final ComboBox<ListenerView> target=new ComboBox<>();
        final ComboBox<String> method=new ComboBox<>(), type=new ComboBox<>();
        final TextField route=field("testRoute","/",t("route"));
        final PasswordField secret=new PasswordField();
        final TextArea input=new TextArea("{\"message\":\"OpenTheDoor\"}"),reply=new TextArea();
        final Label status=note(t("pick")),fileLabel=note("");
        final Button connect=button(t("connect"),this::connect,"primary");
        final Button disconnect=button(t("disconnect"),this::disconnect);
        final Button send=button(t("send"),this::send,"primary");
        final Button pick=button(t("choose"),this::choose);
        Path file;
        boolean busy;
        Form(String id){
            target.setId("testTarget");
            target.getItems().addAll(service.listeners().stream().filter(v->v.state()==State.RUNNING).toList());
            target.setConverter(display(v->v==null?"":v.config().name()+" · "+v.config().transport()+" · "+v.port()));
            target.setMaxWidth(365);
            target.getSelectionModel().selectFirst();
            target.getItems().stream().filter(v->v.config().id().equals(id)).findFirst().ifPresent(target::setValue);
            method.getItems().setAll(MockRoute.METHODS);
            method.setValue("POST");
            method.setId("testMethod");
            type.getItems().addAll("plain","JSON","HEX","file");
            type.setConverter(display(k->k==null?"":t(k)));
            type.setValue("plain");
            type.setId("testType");
            secret.setPromptText(t("password"));secret.setId("testSecret");
            connect.setId("testConnect");disconnect.setId("testDisconnect");send.setId("testSend");
            input.setId("testData");reply.setId("testReply");status.setId("testStatus");
            reply.setEditable(false);
            for(var area:List.of(input,reply)){
                area.setWrapText(true);area.setPrefRowCount(3);area.getStyleClass().add("mono");
            }
            type.setOnAction(e->update());
            target.setOnAction(e->{secret.clear();reply.clear();update();});
            update();
        }
        void update(){
            boolean linked=client!=null,missing=target.getValue()==null;
            var transport=missing?Transport.TCP:target.getValue().config().transport();
            target.setDisable(linked||busy);
            connect.setDisable(missing||linked||busy);
            disconnect.setDisable(!linked);
            send.setDisable(!linked||busy);
            method.setVisible(transport.http());method.setManaged(transport.http());
            route.setVisible(transport.http());route.setManaged(transport.http());
            secret.setManaged(transport.secure());secret.setVisible(transport.secure());
            secret.setDisable(linked||busy);
            input.setDisable(type.getValue().equals("file")||busy);
            pick.setDisable(!type.getValue().equals("file")||busy);
            if(missing)status.setText(t("none"));
        }
        Node view(){
            var back=button(t("manage"),ui.network::listeners);
            var form=new VBox(9,actions(target,secret,connect,disconnect,back),note(t("clientHint")),
                    actions(type,method,route,pick),fileLabel,input,actions(send,status),reply);
            form.setPadding(new Insets(10));
            form.sceneProperty().addListener((o,old,scene)->{if(scene==null){secret.clear();drop();}});
            var scroll=new ScrollPane(form);scroll.setFitToWidth(true);
            return scroll;
        }
        void choose(){
            var selector=new FileChooser();selector.setTitle(t("choose"));
            var chosen=selector.showOpenDialog(ui.stage);
            if(chosen!=null){file=chosen.toPath();fileLabel.setText(chosen.getName());}
        }
        void disconnect(){drop();busy=false;update();status.setText(t("off"));}
        void connect(){
            var id=target.getValue().config().id();
            var password=secret.getText().toCharArray();secret.clear();
            busy=true;update();status.setText(t("wait"));
            int token=generation;
            ui.async(()->{
                try{
                    var next=new LocalTestClient(service,id,password);
                    return install(token,next)?"connected":"off";
                }catch(Exception e){return failure(e);}
                finally{Arrays.fill(password,'\0');}
            },msg->{if(token==generation){busy=false;update();status.setText(t(msg));}});
        }
        String failure(Exception e){
            Throwable cause=e;
            while(cause.getCause()!=null && cause.getCause()!=cause)cause=cause.getCause();
            if(cause instanceof SocketTimeoutException || cause instanceof java.util.concurrent.TimeoutException)
                return "TIMEOUT";
            if(cause instanceof java.security.GeneralSecurityException || cause instanceof javax.net.ssl.SSLException)
                return "CERTIFICATE";
            if(cause instanceof IllegalArgumentException)return "inputError";
            return "CONNECTION";
        }
        void send(){
            var active=client;
            int token=generation;
            String selected=type.getValue(),text=input.getText(),path=route.getText(),verb=method.getValue();
            int limit=target.getValue().config().maxBytes();
            String listener=target.getValue().config().id();
            var lab=new openthedoor.lab.LabService(ui.store(),ui.project());
            Path source=file;
            busy=true;update();status.setText(t("wait"));reply.clear();
            ui.async(()->{
                try{
                    byte[] data;
                    switch(selected){
                        case "file" -> {
                            if(source==null || source.toString().startsWith("\\\\") || source.toString().startsWith("//") || !Files.isRegularFile(source,LinkOption.NOFOLLOW_LINKS))
                                throw new IllegalArgumentException();
                            for(var p=source.getParent();p!=null;p=p.getParent()){
                                var attrs=Files.readAttributes(p,java.nio.file.attribute.BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
                                if(attrs.isSymbolicLink()||attrs.isOther())throw new IllegalArgumentException();
                            }
                            try(var stream=Files.newInputStream(source,LinkOption.NOFOLLOW_LINKS)){
                                data=stream.readNBytes(limit+1);
                            }
                        }
                        case "HEX" -> data=HexFormat.of().parseHex(text.replaceAll("\\s+",""));
                        default -> {
                            data=text.getBytes(StandardCharsets.UTF_8);
                            if(selected.equals("JSON") && !ProtocolDetector.detect(data).format().equals("JSON"))
                                throw new IllegalArgumentException();
                        }
                    }
                    if(data.length>limit)return new Result(null,"SIZE_LIMIT","");
                    var response=active.send(data,selected.equals("HEX")||selected.equals("file"),verb,path,selected.equals("JSON"));
                    var body=response.body();
                    int size=Math.min(4096,body.length);
                    String content=selected.equals("HEX") || selected.equals("file")?
                            HexFormat.ofDelimiter(" ").formatHex(body,0,size):new String(body,0,size,StandardCharsets.UTF_8);
                    String info="";
                    // A decoding failure can never turn a completed local exchange into a send failure.
                    if(response.replied())try{
                        var profile=lab.client(listener);
                        if(profile!=null){
                            var test=openthedoor.lab.LabService.decode(profile,"","B",body,"COMPLETE",()->false);
                            info="\n"+profile.name()+" v"+profile.version()+" · "+test.status()+" · "+test.messages().size();
                        }
                    }catch(RuntimeException failure){info="\nProtocol Lab · UNAVAILABLE";}
                    return new Result(response,response.replied()?"REPLIED":"SENT",content+(body.length>size?" …":"")+info);
                }catch(Exception e){return new Result(null,failure(e),"");}
            },result->{
                if(token!=generation)return;
                busy=false;
                String message=t(result.message());
                if(result.response()!=null){
                    var res=result.response();
                    if(res.status()>0)message="HTTP "+res.status()+" · "+message;
                    message+=" · "+String.format(Locale.ROOT,"%.2f ms · %d B",res.micros()/1000.0,res.body().length);
                }else if(!result.message().equals("inputError")&&!result.message().equals("SIZE_LIMIT"))drop();
                status.setText(message);reply.setText(result.content());update();
            });
        }
        record Result(LocalTestClient.Response response,String message,String content){}
    }
}
