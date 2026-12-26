package openthedoor.desktop;

import java.util.*;
import java.util.function.LongConsumer;
import javafx.geometry.Pos;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.*;
import openthedoor.discovery.Discovery.Row;
import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.NetworkControls.*;
import static openthedoor.desktop.DiscoveryTools.t;

/** Only the visible page of observed flows. Never infer hosts from a static candidate. */
final class DiscoveryMap {
    private DiscoveryMap(){}
    static Node view(Workspace ui,List<Row> rows,LongConsumer openFlow){
        return graph(ui,rows,openFlow,false);
    }
    private static Node graph(Workspace ui,List<Row> rows,LongConsumer openFlow,boolean expanded){
        var graph=new Pane();
        var zoom=new Slider(.55,2,1);
        zoom.setPrefWidth(104);
        graph.scaleXProperty().bind(zoom.valueProperty());
        graph.scaleYProperty().bind(zoom.valueProperty());
        var scroll=new ScrollPane(new Group(graph));
        scroll.setPannable(true);
        scroll.setId("dc-map");
        scroll.setMinHeight(expanded?344:186);
        scroll.setPrefHeight(264);
        VBox.setVgrow(scroll,Priority.ALWAYS);
        var group=new CheckBox(t(ui,"group"));
        var show=new CheckBox(t(ui,"show"));
        var match=new CheckBox(t(ui,"match"));

        var selected=note(t(ui,"pick"));
        var open=button(t(ui,"open"),()->{}, "primary","compact");
        open.setDisable(true);
        var addresses=new HashMap<String,Integer>();
        var domains=new HashMap<String,Integer>();
        Runnable render=()->{
            graph.getChildren().clear();
            open.setDisable(true);
            selected.setText(t(ui,"pick"));
            var edges=new LinkedHashMap<List<String>,List<Row>>();
            var sources=new LinkedHashMap<String,Integer>();

            for(var row:rows){
                var a=row.fields();
                if(match.isSelected() && a.get(7).isEmpty())continue;

                String target=group.isSelected()&&!a.get(4).isBlank()?a.get(4):a.get(1);
                var key=List.of(a.get(0),target,a.get(2),group.isSelected()?"":a.get(8));
                if(edges.size()>=60&&!edges.containsKey(key))continue;
                sources.computeIfAbsent(a.get(0),i->sources.size());
                edges.computeIfAbsent(key,i->new ArrayList<>()).add(row);
            }
            double height=Math.max(108,edges.size()*74+12);
            graph.setPrefSize(760,height);
            if(edges.isEmpty()){
                var none=note(t(ui,"empty"));none.relocate(14,18);graph.getChildren().add(none);
            }
            int i=0;
            var edgeLayer=new Group();
            graph.getChildren().add(edgeLayer);
            for(var bucket:edges.values()){
                var first=bucket.getFirst();
                var a=first.fields();
                double y=43+i++*74;
                double from=(sources.get(a.get(0))+.5)*height/sources.size();
                long bytes=bucket.stream().mapToLong(r->Long.parseLong(r.fields().get(6))).sum();
                long packets=bucket.stream().mapToLong(r->Long.parseLong(r.fields().get(5))).sum();
                String confidence=bucket.stream().map(r->r.fields().get(7)).max(String::compareTo).orElse("");
                var color=Color.web(confidence.isEmpty()?"#269ca8":"#df8835");
                var path=new CubicCurve(162,from,236,from,222,y,296,y);
                path.setStroke(color);path.setFill(null);path.setStrokeWidth(Math.min(9,1+Math.log10(1+bytes)));
                var line=new Line(296,y,521,y);
                line.setStroke(color);line.setStrokeWidth(path.getStrokeWidth());
                edgeLayer.getChildren().addAll(path,line,new Circle(162,from,5,color),new Circle(521,y,5,color));
                var label=label(a.get(2)+"   "+(bucket.size()==1?a.get(3):"× "+bucket.size())+"   ·   "+packets+" pkt");
                label.relocate(293,y-24);
                var sub=label(bytes+" B  "+(confidence.isBlank()?"":t(ui,confidence)),"muted");
                sub.relocate(293,y+4);
                String addr=alias(a.get(1),show.isSelected(),addresses,"IP");
                String name=alias(a.get(4),show.isSelected(),domains,t(ui,"name"));
                var dest=new MenuButton((bucket.size()==1 || name.isBlank()?addr:"× "+bucket.size())+
                        (name.isBlank()?"":"   ·   "+name));
                dest.setMinWidth(202);dest.setMaxWidth(202);dest.relocate(536,y-18);
                for(var row:bucket){
                    var item=new MenuItem("#"+row.flow()+"   "+row.fields().get(2)+"   "+row.fields().get(3)+"   "+row.fields().get(6)+" B");
                    item.setOnAction(e->openFlow.accept(row.flow()));
                    dest.getItems().add(item);
                }
                Runnable select=()->{
                    selected.setText("#"+first.flow()+"    "+dest.getText()+"    "+bytes+" B");
                    open.setDisable(false);open.setOnAction(e->openFlow.accept(first.flow()));
                };
                dest.setOnShowing(e->select.run());
                for(Node n:List.of(label,sub,path,line)){
                    n.setCursor(Cursor.HAND);
                    n.setOnMouseClicked(e->{select.run();if(e.getClickCount()==2)openFlow.accept(first.flow());});
                }
                graph.getChildren().addAll(label,sub,dest);
            }
            sources.forEach((value,n)->{
                var src=label(alias(value,show.isSelected(),addresses,"IP"));
                src.setAlignment(Pos.CENTER_RIGHT);src.setMinWidth(135);src.setMaxWidth(135);
                src.relocate(9,(n+.5)*height/sources.size()-10);
                graph.getChildren().add(src);
            });
        };
        for(var box:List.of(group,show,match))box.setOnAction(e->render.run());

        render.run();
        var tools=actions(label("−"),zoom,label("+"),match,group,show);
        if(!expanded)tools.getChildren().add(button(t(ui,"enlarge"),()->{
            var body=new VBox(8);
            var modal=dialog(ui,t(ui,"enlarge"),"dc-mapLarge",body,912);
            modal.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
            ((Button)modal.getDialogPane().lookupButton(ButtonType.CLOSE)).setText(t(ui,"close"));
            body.getChildren().add(graph(ui,rows,id->{modal.close();openFlow.accept(id);},true));
            modal.show();
        },"compact"));
        return new VBox(5,tools,scroll,actions(open,selected),note(t(ui,"legend")));
    }
    private static String alias(String value,boolean show,Map<String,Integer> ids,String name){
        return show||value.isEmpty()?value:name+" "+ids.computeIfAbsent(value,k->ids.size()+1);
    }
}
