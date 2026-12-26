package openthedoor.desktop;

import java.util.List;
import java.util.Locale;
import java.util.function.LongConsumer;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import openthedoor.inspection.stream.TcpAssembler.Range;
import openthedoor.inspection.stream.TcpAssembler.Summary;

/** Logical offsets, including holes. Grey beyond the index is explicitly unknown. */
final class IntegrityStrip extends Region {
    private final Canvas bar=new Canvas();
    private final Tooltip tip=new Tooltip();
    private final InspectorText text;
    private List<Range> spans=List.of();
    private long size,at;
    private boolean reverse;
    IntegrityStrip(InspectorText text,LongConsumer seek){
        this.text=text;
        setId("pi-coverage");
        setMinSize(60,14);setMaxHeight(14);
        getChildren().add(bar);Tooltip.install(this,tip);
        setOnMouseMoved(e->{
            long pos=offset(e.getX());
            String state=text.t("unindexed");
            for(var r:spans)if(pos>=r.offset()&&pos-r.offset()<r.length()){
                state=text.t(r.kind())+"   @"+r.offset()+" +"+r.length();break;
            }
            tip.setText("@"+pos+"    ·    "+state+"\n"+text.t("mapHint"));
        });
        setOnMouseClicked(e->{if(size>0)seek.accept(offset(e.getX()));});
    }
    private long offset(double x){
        return Math.max(0,Math.min(size-1,(long)(size*x/Math.max(1,getWidth()))));
    }
    void display(Summary summary,List<Range> ranges,long offset,boolean direction){
        spans=ranges;size=summary.length();at=offset;reverse=direction;
        var last=spans.isEmpty()?null:spans.getLast();
        boolean partial=last!=null && last.offset()+last.length()<size;
        String coverage=size==0?"—":String.format(Locale.ROOT,"%.2f %%",100*summary.coverage());
        setAccessibleText(text.t("coverage")+" "+coverage+" "+(partial?text.t("unindexed"):"")+" "+text.t("mapHint"));
        requestLayout();
    }
    @Override protected void layoutChildren(){
        double w=getWidth();
        bar.setWidth(w);bar.setHeight(14);
        var g=bar.getGraphicsContext2D();
        g.setFill(Color.web("#657481"));g.fillRect(0,2,w,10);
        if(size==0)return;
        for(var r:spans){
            double x=w*r.offset()/size,end=w*(r.offset()+r.length())/size;
            g.setFill(switch(r.kind()){
                case "CONFLICT" -> Color.web("#ee4a75");
                case "GAP" -> Color.web("#ffab44");
                default -> Color.web(reverse?"#5b99ec":"#22bca2");
            });
            g.fillRect(x,2,Math.max(1,end-x),10);
        }
        double x=Math.min(w-2,w*at/size);
        g.setFill(Color.BLACK);g.fillRect(x-1,0,4,14);
        g.setFill(Color.WHITE);g.fillRect(x,0,2,14);
    }
}
