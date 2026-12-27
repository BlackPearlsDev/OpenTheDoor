package openthedoor.desktop;

import java.util.*;
import java.util.concurrent.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.image.*;
import javafx.scene.layout.*;
import javafx.scene.SnapshotParameters;
import javafx.scene.transform.Scale;
import javafx.stage.Stage;
import javafx.embed.swing.SwingFXUtils;
import javax.imageio.ImageIO;

/** Visible JavaFX audit on fresh generated projects only. No user workspace or system-wide screenshots. */
public final class UxReview {
    static Workspace ui;
    static Path folder;
    static String[] menus={"overview","projects","analysis","endpoints","investigation","comparison","listener","discovery","inspector","lab","servers","sessions","doctor"};
    static <T>T fx(Callable<T> code)throws Exception{
        var task=new FutureTask<>(code);Platform.runLater(task);return task.get(25,TimeUnit.SECONDS);
    }
    static void settle()throws Exception{
        for(int i=0;i<400;i++){
            Thread.sleep(60);
            if(fx(()->ui.project()!=null&&ui.idle())){Thread.sleep(130);if(fx(ui::idle))return;}
        }
        throw new AssertionError("not idle");
    }
    static Parent root(){return ui.stage.getScene().getRoot();}
    static void press(String key)throws Exception{
        fx(()->{root().applyCss();var b=(ButtonBase)root().lookup("#"+key);
            if(b==null||b.isDisabled())throw new AssertionError(key);
            b.fire();return null;});
        settle();
    }
    static void shot(String name)throws Exception{
        fx(()->{
            root().applyCss();root().layout();
            var img=ui.stage.getScene().snapshot(null);
            System.out.printf(Locale.ROOT,"%s %.0f x %.0f scale=%.2f buttons=%d tables=%d%n",name,img.getWidth(),img.getHeight(),
                ui.stage.getOutputScaleX(),root().lookupAll(".button").size(),root().lookupAll(".table-view").size());
            for(Node node:root().lookupAll(".button"))if(node instanceof ButtonBase b && b.getId()!=null && b.isVisible()){
                var bounds=b.localToScene(b.getBoundsInLocal());
                if(bounds.getMaxX()>img.getWidth()+1 || bounds.getMinX()<-1 || b.getWidth()+1<b.minWidth(-1))
                    System.out.println("CHECK horizontal "+b.getId()+" "+b.getText()+" "+bounds);
                if(b.getId().matches("guide-(start|analyze|observe|inspect|stop|browse|import|more)") && bounds.getMaxY()>img.getHeight()-29)
                    System.out.println("CHECK scroll "+b.getId()+" "+bounds.getMaxY());
            }
            save(img,name);
            var p=new SnapshotParameters();p.setTransform(new Scale(.53,.53));
            save(root().snapshot(p,null),"small/"+name);
            return null;
        });
    }
    static void save(WritableImage image,String name)throws Exception{
        ImageIO.write(SwingFXUtils.fromFXImage(image,null),"png",folder.resolve(name+".png").toFile());
    }
    static void selectTab(TabPane pane,int index)throws Exception{
        fx(()->{pane.getSelectionModel().select(index);return null;});settle();
    }
    static void tabs(String name)throws Exception{
        var panes=fx(()->root().lookupAll(".tab-pane").stream().filter(n->n instanceof TabPane&&n.isVisible()).map(TabPane.class::cast).toList());
        if(!panes.isEmpty()){
            var pane=panes.getFirst();
            int size=fx(()->pane.getTabs().size()),initial=fx(()->pane.getSelectionModel().getSelectedIndex());
            for(int i=0;i<size;i++)if(i!=initial){selectTab(pane,i);shot(name+"-"+i);}
            selectTab(pane,initial);
        }
    }
    static void click(String key)throws Exception {
        fx(()->{root().applyCss();var b=(ButtonBase)root().lookup("#"+key);
            if(b==null||b.isDisabled())throw new AssertionError(key);
            b.fire();return null;});
    }
    static void until(String key)throws Exception {
        for(int i=0;i<200;i++){
            if(fx(()->root().lookup("#"+key) instanceof ButtonBase b && b.isVisible() && !b.isDisabled())){
                Thread.sleep(200);return;
            }
            Thread.sleep(80);
        }
        throw new AssertionError("Missing "+key);
    }
    static void tour()throws Exception{
        press("nav-overview");press("guide-tutorial");shot("tour");press("guide-demo");shot("ready");
        press("guide-analyze");shot("summary");press("guide-observe");shot("plan");
        click("guide-bytes");click("guide-start");until("guide-inspect");shot("live");
        press("guide-stop");shot("saved");
        var summary=fx(()->ui.network.service().listeners().stream().filter(v->v.config().name().contains("Nova DEMO")).findFirst().orElseThrow());
        if(!summary.error().isEmpty() || summary.received()!=1 || summary.bytesIn()!=10 || summary.sent()!=0)
            throw new AssertionError(summary);
        System.out.println("Nova received once, 10 B, no write, no error.");press("guide-inspect");shot("detail");
        press("guide-return");press("guide-more");shot("more");
        press("guide-lab");shot("message");
        press("guide-return");press("guide-server");shot("scenario");
        press("guide-return");press("nav-investigation");shot("review");press("nav-overview");shot("resume");
    }
    public static void main(String[] args)throws Exception{
        folder=Files.createDirectory(Path.of(args[0]).toAbsolutePath());
        Files.createDirectory(folder.resolve("small"));
        boolean expert=Arrays.asList(args).contains("expert");
        boolean before=Arrays.asList(args).contains("before");
        var prefs=folder.resolve("desktop.properties");
        Files.writeString(prefs,"language="+args[3]+"\ntheme="+args[4]+"\nlayout.expert="+expert+"\n");
        Platform.startup(()->Platform.setImplicitExit(false));
        try{
            fx(()->{ui=new Workspace(new Stage(),new Preferences(prefs));ui.show();ui.stage.setWidth(Double.parseDouble(args[1]));
                ui.stage.setHeight(Double.parseDouble(args[2]));return null;});
            settle();
            for(String menu:menus){
                press("nav-"+menu);
                shot(menu);
                if(before||expert)tabs(menu);
            }
            if(Arrays.asList(args).contains("tour"))tour();
            if(before||expert){
                press("nav-overview");press("sample");shot("sample");tabs("sample");
                for(String menu:List.of("endpoints","investigation","comparison")){
                    press("nav-"+menu);shot(menu+"-sample");
                }
            }
        }finally{
            fx(()->{if(ui!=null){ui.close();ui.stage.hide();}return null;});Platform.exit();
        }
    }
}
