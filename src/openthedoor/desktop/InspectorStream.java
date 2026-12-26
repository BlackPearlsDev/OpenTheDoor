package openthedoor.desktop;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import openthedoor.inspection.stream.TcpAssembler;
import openthedoor.inspection.stream.TcpAssembler.*;
import openthedoor.storage.InspectionService;
import openthedoor.storage.InspectionService.*;
import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.InspectorPane.*;
import static openthedoor.desktop.InspectorText.visible;

/** Owns one assembly. Disk access and disposal are serialized on the workspace executor. */
final class InspectorStream {
    private record Row(Segment segment,String preview){}
    private record Data(byte[] bytes,List<Range> ranges,List<Segment> originals){}
    final VBox body;
    private final InspectorText text;
    private final InspectionService service;
    private final Entry origin;
    private final boolean encrypted;
    private final InspectorDetails details;
    private final Runnable changed;
    private final TableView<Row> timeline;
    private final Button left,right,cancel;
    private final Label totals=label("","muted");
    private volatile long processed;
    private volatile boolean closed;
    private TcpAssembler stream;
    private Summary forward,back;
    private record Index(Summary forward,Summary back,List<Range> first,List<Range> second){}
    private Index coverage;
    private final IntegrityStrip strip;
    private boolean revealed,reverse,ignore,more,busy,ready;
    private int revision,read;
    private long index,offset;
    private int count;
    private String progress;

    InspectorStream(InspectorText text,InspectionService service,Entry origin,boolean encrypted,
                    InspectorDetails details,Runnable changed,Runnable original){
        this.text=text;
        this.service=service;
        this.origin=origin;
        this.encrypted=encrypted;
        this.details=details;
        this.changed=changed;
        progress=t("assembling");
        left=text.btn("forward",()->direction(false),"pi-a");
        right=text.btn("backward",()->direction(true),"pi-b");
        if(!origin.source().capture()){left.setText(t("request"));right.setText(t("reply"));}
        left.setDisable(true);
        right.setDisable(true);
        cancel=text.btn("abort",this::cancel);
        timeline=grid(text,"timeline",r->r.segment().reverse());
        timeline.setMinHeight(68);
        col(text,timeline,"number",56,r->r.segment().packet(),true);
        col(text,timeline,"at",163,r->DiscoveryDetails.date(r.segment().at()),true);
        col(text,timeline,"direction",84,r->r.segment().reverse()?right.getText():left.getText(),true);
        col(text,timeline,"offset",71,r->r.segment().offset(),true);
        col(text,timeline,"size",64,r->r.segment().length(),true);
        col(text,timeline,"duplicate",84,r->r.segment().duplicate(),true);
        col(text,timeline,"conflicts",77,r->r.segment().conflicts(),true);
        col(text,timeline,"preview",285,Row::preview,true);
        col(text,timeline,"seq",107,r->number(r.segment().seq()),false);
        col(text,timeline,"ack",107,r->number(r.segment().ack()),false);
        col(text,timeline,"flags",72,r->"0x"+Integer.toHexString(r.segment().flags()),false);
        col(text,timeline,"frameOffset",104,r->r.segment().frameOffset(),false);
        timeline.getSelectionModel().selectedItemProperty().addListener((o,b,row)->{
            if(ignore||row==null||!ready)return;
            reverse=row.segment().reverse();
            seek(Math.max(0,row.segment().offset()),Math.min(row.segment().length(),1048576));
            changed.run();
        });
        timeline.setOnMouseClicked(e->{if(e.getClickCount()==2&&selected()!=null)original.run();});
        strip=new IntegrityStrip(text,pos->seek(pos,0));
        body=new VBox(4,row(6,left,right,cancel,totals),strip,timeline);
        body.setMinHeight(96);
        VBox.setVgrow(body,Priority.ALWAYS);
    }

    private String t(String key){return text.t(key);}
    private static String number(long n){return n<0?"—":Long.toString(n);}
    String count(){return timeline.getItems().isEmpty()?"0":(index+1)+"…"+(index+timeline.getItems().size());}
    Segment selected(){
        var row=timeline.getSelectionModel().getSelectedItem();return row==null?null:row.segment();
    }
    boolean hasPrevious(){return ready&&!busy&&index>0;}
    boolean hasNext(){return ready&&!busy&&more;}
    String state(){return ready?t("chronology"):progress;}
    void tick(){if(!ready&&!closed){progress=t("assembling")+"  "+processed;changed.run();}}
    void start(boolean reveal,Slice target){
        revealed=reveal;
        reverse=target!=null&&target.reverse();
        details.clear(t("flow")+" "+origin.flow(),t("assembling"));
        text.ui.async(()->{
            try{
                stream=service.follow(origin.source(),origin.flow(),()->closed,n->processed=n);
                return new Index(stream.summary(false),stream.summary(true),
                        stream.ranges(false,0,4096),stream.ranges(true,0,4096));
            }catch(CancellationException cancelled){return null;}
        },s->{
            if(closed||s==null)return;
            ready=true;
            visible(cancel,false);
            coverage=s;forward=s.forward();back=s.back();
            if(target==null&&forward.length()==0)reverse=true;
            load();
            seek(target==null?0:target.offset(),target==null?0:target.length());
        },()->{if(!closed)fail();});
    }
    void close(){
        if(closed)return;
        closed=true;
        // May also run after a worker completed and before its FX callback during shutdown.
        text.ui.release(()->{
            if(stream==null)return;
            try{stream.close();}
            catch(IOException ex){javafx.application.Platform.runLater(()->text.ui.log(t("cleanup")));}
        });
    }
    private void fail(){
        close();
        ready=false;
        visible(cancel,false);
        progress=t("cannotFollow");
        details.clear(t("flow")+" "+origin.flow(),progress);
        changed.run();
    }
    private void cancel(){fail();progress=t("cancelled");details.clear(progress,t("retry"));changed.run();}
    void page(int delta){index=Math.max(0,index+delta*LIMIT);load();}
    void reveal(boolean on){
        revealed=on;
        if(!ready)return;
        timeline.getItems().clear();
        load();
        seek(offset,count);
    }
    private void load(){
        int task=++revision;
        boolean show=revealed;
        long from=index;
        busy=true;
        changed.run();
        text.ui.async(()->{
            var output=new ArrayList<Row>();
            try{
                for(var s:stream.timeline(from,LIMIT+1)){
                    byte[] data=show&&s.length()>0&&s.offset()>=0?
                            stream.read(s.reverse(),s.offset(),Math.min(96,s.length())):new byte[0];
                    String preview=show?InspectorHex.decode(data,false).replaceAll("[\\r\\n\\t]"," ")
                            +(s.length()>data.length?"…":""):"•••";
                    output.add(new Row(s,preview));
                }
            }catch(CancellationException cancelled){output.clear();}
            return output;
        },rows->{
            if(task!=revision||closed)return;
            busy=false;
            more=rows.size()>LIMIT;
            ignore=true;
            timeline.getItems().setAll(rows.subList(0,Math.min(LIMIT,rows.size())));
            ignore=false;
            changed.run();
        },()->{if(!closed)fail();});
    }
    private void direction(boolean direction){
        reverse=direction;
        timeline.getSelectionModel().clearSelection();
        seek(0,0);
        changed.run();
    }
    private String describe(Summary s,String name){
        return name+"   ·   "+s.unique()+" "+t("bytes")+"   ·   "+t(s.state());
    }
    private String health(Summary s){
        return t("segments")+" "+s.segments()+"    "+t("observedBytes")+" "+s.observed()+"\n"+
            t("retransmissions")+" "+s.retransmissions()+"    "+t("duplicate")+" "+s.duplicate()+"\n"+
            t("gaps")+" "+s.gaps()+"    "+t("missingBytes")+" "+s.missing()+"\n"+
            t("overlaps")+" "+s.overlaps()+"    "+t("conflicts")+" "+s.conflicts()+
            (s.conflicts()>0?"   "+t("firstWins"):"")+"\n"+
            t("startKnown")+" "+t(s.startKnown()?"yes":"no")+"    "+t("endKnown")+" "+t(s.endKnown()?"yes":"no")+
            (s.reset()?"   RST":"")+(s.fragmented()?"   "+t("fragmented"):"");
    }
    void seek(long at,int size){
        if(!ready||closed)return;
        offset=at;count=size;
        left.setDisable(!reverse);
        right.setDisable(reverse);
        boolean direction=reverse;
        Summary summary=reverse?back:forward;
        String all=describe(forward,left.getText())+"\n"+describe(back,right.getText());
        String current=describe(summary,reverse?right.getText():left.getText());
        strip.display(summary,reverse?coverage.second():coverage.first(),at,reverse);
        totals.setText(current+"   ·   "+t("coverage")+" "+(summary.length()==0?"—":
                String.format(java.util.Locale.ROOT,"%.2f %%",summary.coverage()*100)));
        totals.setTooltip(new Tooltip(all+"\n"+strip.getAccessibleText()));
        String info=(encrypted?t("encrypted")+"\n":"")+(reverse?right.getText():left.getText())+"\n"+health(summary);
        int task=++read;
        if(!revealed||summary.length()==0){
            details.clear(all,(revealed?t("noBytes"):t("privacy"))+"\n"+info);return;
        }
        details.clear(all,info);
        text.ui.async(()->{
            try{
                byte[] bytes=stream.read(direction,at,Math.max(size,InspectorHex.WINDOW));
                return new Data(bytes,stream.ranges(direction,at,128),
                        bytes.length==0?List.of():stream.sources(direction,at,bytes.length,128));
            }catch(CancellationException cancelled){return null;}
        },data->{
            if(closed||data==null||task!=read)return;
            var page=new Slice(origin.source(),0,origin.flow(),direction,true,at,data.bytes().length);
            details.show(page,summary.length(),data.bytes(),size,all,info,encrypted,null,data.ranges(),data.originals());
        },()->{if(!closed&&task==read)details.clear(all,t("missing"));});
    }
}
