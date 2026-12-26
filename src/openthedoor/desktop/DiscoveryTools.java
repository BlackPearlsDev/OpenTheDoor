package openthedoor.desktop;

import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import java.awt.Desktop;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.US_ASCII;
import openthedoor.diagnostic.LocalChecks;
import openthedoor.discovery.Discovery.*;
import openthedoor.discovery.nativecap.Npcap;
import openthedoor.storage.*;
import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.NetworkControls.*;

/** Requested local diagnostics only. No driver install, device command, serial number or packet in reports. */
final class DiscoveryTools {
    private DiscoveryTools(){}
    static String t(Workspace ui,String key){
        return ResourceBundle.getBundle("openthedoor.desktop.messagesTools",ui.french()?Locale.FRENCH:Locale.ROOT,
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES)).getString(key);
    }
    private static String adb(){
        try(var socket=new Socket(Proxy.NO_PROXY)){
            socket.connect(new InetSocketAddress("127.0.0.1",5037),400);
            socket.setSoTimeout(700);
            socket.getOutputStream().write("000chost:devices".getBytes(US_ASCII));
            var in=socket.getInputStream();
            if("OKAY".equals(new String(in.readNBytes(4),US_ASCII))){
                int length=Integer.parseInt(new String(in.readNBytes(4),US_ASCII),16);
                if(length>=0 && length<=16384){
                    var data=in.readNBytes(length);
                    if(data.length==length){
                        var ready=new String(data,US_ASCII).lines().filter(s->s.endsWith("\tdevice")).toList();
                        return ready.size()+"  ·  Android Emulator  "+ready.stream().filter(s->s.matches("emulator-[0-9]+\\tdevice")).count();
                    }
                }
            }
        }catch(IOException|RuntimeException unavailable){/* optional local provider */}
        return "—";
    }
    private static String nox(){
        try(var processes=ProcessHandle.allProcesses()){
            return processes.map(p->p.info().command().orElse("")).map(path->new File(path).getName())
                    .anyMatch(name->name.equalsIgnoreCase("Nox.exe")||name.equalsIgnoreCase("NoxVMHandle.exe"))?"✓":"—";
        }catch(RuntimeException unsupported){return "—";}
    }
    private static String inspect(Workspace ui,Summary item,DiscoveryStore store,Path root,int queue)throws IOException{
        var lines=new ArrayList<String>();
        lines.add("Npcap   "+Npcap.status()+"   "+Npcap.version());
        List<Npcap.Device> devices=List.of();
        if(Npcap.status().equals("READY")){
            try{devices=Npcap.devices();}catch(IOException ex){lines.add(t(ui,"permission"));}
        }
        lines.add(t(ui,"virtual")+"   "+devices.stream().filter(Npcap.Device::virtual).count()+" / "+devices.size());
        lines.add(t(ui,"disk")+"   "+(Files.getFileStore(root).getUsableSpace()>>20)+" MiB");
        lines.add("ADB   "+(LocalChecks.environment().adb()?"✓":"—")+"   ·   "+t(ui,"authorized")+"   "+adb()+"   ·   Nox   "+nox());
        lines.add(t(ui,"queue")+"   "+queue);
        if(item!=null){
            var p=item.progress();
            lines.add(t(ui,"packets")+"   "+p.stored()+"   ·   "+t(ui,"loss")+"   "+Objects.toString(p.dropped(),"—")
                    +"   ·   "+t(ui,"missed")+"   "+(p.incomplete()+p.rejected()));
            if(p.stored()==0)lines.add(t(ui,"none"));
            if(p.source().equals("LIVE")){
                boolean valid;
                try{Npcap.validate(item.filter());valid=true;}catch(IllegalArgumentException ex){valid=false;}
                lines.add(t(ui,"target")+"   "+(devices.stream().anyMatch(d->d.id().equals(item.name())&&d.available())?"✓":"—")
                        +"   ·   "+t(ui,"filterOk")+"   "+(valid?"✓":"—"));
                lines.add(t(ui,"permission")+"   "+(item.interfaces()>0?"✓":"—"));
            }
            if(p.source().equals("FILE")&&!p.active()){
                boolean verified;
                try{verified=store.verifyFile(p.id());}catch(IOException|RuntimeException err){verified=false;}
                lines.add("SHA-256   "+(verified?"✓":t(ui,"checkFile")));
            }
            var links=new TreeSet<String>();
            for(int offset=0;offset<item.interfaces();offset+=500)
                for(var row:store.page(p.id(),View.INTERFACES,Filter.all(),offset,500))links.add(row.fields().get(3));
            lines.add(t(ui,"links")+"   "+links+"   ·   "+t(ui,"alerts")+"   "+item.warnings());
            lines.add(t(ui,"linkHelp"));
        }
        return String.join("\n",lines);
    }
    static void open(Workspace ui,Summary item,Runnable choose,Runnable live){
        var output=new TextArea(t(ui,"pending"));
        output.setPrefRowCount(10);output.setEditable(false);output.setWrapText(true);
        var body=new VBox(11);
        var dialog=dialog(ui,t(ui,"doctor"),"dc-diagnostics",body,660);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        ((Button)dialog.getDialogPane().lookupButton(ButtonType.CLOSE)).setText(t(ui,"close"));
        var save=button(t(ui,"save"),()->{
            var picker=new FileChooser();
            picker.setInitialFileName("discovery-diagnostic.txt");
            var file=picker.showSaveDialog(dialog.getDialogPane().getScene().getWindow());
            String report=output.getText()+"\n\n"+t(ui,"limits")+"\n";
            if(file!=null)ui.async(()->Files.writeString(file.toPath(),report,StandardOpenOption.CREATE_NEW),ok->ui.log(t(ui,"saved")));
        },"compact");
        save.setDisable(true);
        var link=new Hyperlink("https://npcap.com/");
        link.setOnAction(e->ui.async(()->{Desktop.getDesktop().browse(URI.create("https://npcap.com/"));return true;},ok->{}));
        body.getChildren().addAll(label(t(ui,"doctor"),"eyebrow"),output,actions(save,link),note(t(ui,"unknownHelp")),
                note(t(ui,"limits")),label("Android  /  PCAPdroid","eyebrow"),note(t(ui,"android")),
                actions(button(t(ui,"import"),()->{dialog.close();choose.run();},"primary","compact"),
                        button(t(ui,"live"),()->{dialog.close();live.run();},"compact")),note(t(ui,"after")));
        var service=ui.discovery.service();
        var job=service.liveJob();
        var root=ui.store().root();
        ui.async(()->inspect(ui,item,service.data(),root,job==null?0:job.progress().queue()),
            report->{output.setText(report);save.setDisable(false);},()->output.setText(t(ui,"unknown")));
        dialog.show();
    }
}
