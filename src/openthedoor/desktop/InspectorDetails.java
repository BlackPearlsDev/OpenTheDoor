package openthedoor.desktop;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import openthedoor.inspection.binary.BinaryTools;
import openthedoor.inspection.binary.BinaryTools.*;
import openthedoor.inspection.stream.Frames;
import openthedoor.inspection.stream.TcpAssembler.Range;
import openthedoor.inspection.stream.TcpAssembler.Segment;
import openthedoor.storage.InspectionBook;
import openthedoor.storage.InspectionService;
import openthedoor.storage.InspectionService.Slice;
import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.NetworkControls.*;
import static openthedoor.desktop.InspectorText.visible;

/** The summary and the technical views refer to the same selection and never edit it. */
final class InspectorDetails extends SplitPane {
    private final InspectorText text;
    private final InspectionService service;
    private final BiConsumer<Long,Integer> seek;
    private final Consumer<Slice> open;
    private final TreeView<Part> tree=new TreeView<>();
    private final TabPane tabs=new TabPane();
    private final Tab summary,structure,values,tools;
    private final Label overview=note(""),reason=note(""),suggestion=note(""),hint=note("");
    private final Label association=note("");
    private final TextArea interpretations=output("numbers"),result=output("output");
    private final VBox hidden;
    private final InspectorHex hex;
    private final ComboBox<String> decoder,compression,framing;
    private final TextField size;
    private final Button cancel;
    private final VBox expert;
    private final Map<String,TreeItem<Part>> layers=new LinkedHashMap<>();
    private Slice page;
    private int revision;
    private AtomicBoolean stop=new AtomicBoolean();
    private boolean encrypted,edited;
    private record Part(String name,long offset,int count,Slice from) {
        @Override public String toString(){return name+(count>0?"   ·   "+offset+" + "+count:"");}
    }

    InspectorDetails(InspectorText text,InspectionService service,BiConsumer<Long,Integer> seek,Consumer<Slice> open){
        this.text=text;
        this.service=service;
        this.seek=seek;
        this.open=open;
        hidden=new VBox(7,label(text.t("hidden"),"section"),hint);
        hidden.setPadding(new Insets(14));
        hex=new InspectorHex(text,seek,this::changed);
        tree.setId("pi-tree");
        tree.setShowRoot(false);
        tree.setCellFactory(view->new TreeCell<>(){
            @Override protected void updateItem(Part part,boolean empty){
                super.updateItem(part,empty);
                setText(empty||part==null?null:part.toString());
                setTooltip(getText()==null?null:new Tooltip(getText()));
            }
        });
        tree.getSelectionModel().selectedItemProperty().addListener((o,b,node)->{
            if(node==null||page==null)return;
            Part part=node.getValue();
            if(part.from()!=null){open.accept(part.from());return;}
            if(part.count()<1)return;
            long local=part.offset()-hex.base();
            if(local>=0&&local+part.count()<=hex.size())hex.select((int)local,part.count());
            else seek.accept(part.offset(),Math.min(part.count(),1048576));
        });
        decoder=text.choices("decoder","AUTO","TEXT","UTF16LE","UTF16BE","HTTP","WEBSOCKET","DNS","DNS_TCP","JSON","XML","TLS");
        compression=text.choices("compression","AUTO","GZIP","ZLIB","DEFLATE");
        framing=text.choices("framing","FIXED","DELIMITER","U16_BE","U16_LE","U32_BE","U32_LE","VARINT");
        size=field("pi-size","16",text.t("frameSize"));
        size.setPrefColumnCount(5);
        size.textProperty().addListener((o,b,v)->edited=true);
        framing.valueProperty().addListener((o,b,v)->{
            edited=true;
            visible(size,v.equals("FIXED")||v.equals("DELIMITER"));
        });
        text.ui.async(()->new InspectionBook(service).profile("default"),saved->saved.ifPresent(profile->{
            if(edited||getScene()==null||!framing.getItems().contains(profile.framing()))return;
            framing.setValue(profile.framing());
            size.setText(profile.framing().equals("DELIMITER")?profile.delimiter():Integer.toString(profile.size()));
        }));
        size.setTooltip(new Tooltip(text.t("frameSize")));
        cancel=text.btn("cancel",()->stop.set(true));
        visible(cancel,false);
        expert=new VBox(5,actions(decoder,text.btn("decode",()->run("decode")),cancel),
                actions(compression,text.btn("inflate",()->run("inflate"))),
                actions(framing,size,text.btn("frame",()->run("frame"))),
                result,note(text.t("toolNote")));
        expert.setPadding(new Insets(5));
        result.setPrefRowCount(5);
        VBox.setVgrow(result,Priority.ALWAYS);
        overview.setId("pi-overview");
        overview.getStyleClass().add("pi-lead");
        suggestion.getStyleClass().add("success");
        reason.setId("pi-integrity");
        association.setId("pi-association");
        association.getStyleClass().add("mono");
        var intro=new VBox(6,overview,association,reason,suggestion,note(text.t("observed")));
        intro.setPadding(new Insets(8));
        summary=tab("summary",scroll(intro));
        structure=tab("structure",tree);
        values=tab("values",interpretations);
        tools=tab("tools",scroll(expert));
        tabs.setId("pi-details");
        tabs.setMinWidth(214);
        tabs.setMinHeight(122);
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getTabs().setAll(summary,structure,values,tools);
        tabs.getSelectionModel().selectedItemProperty().addListener((o,b,t)->{if(t==values)changed();});
        var right=new StackPane(hidden,hex);
        right.setMinWidth(330);
        right.setPadding(new Insets(2,0,0,5));
        getItems().addAll(tabs,right);
        text.ui.layout.split(this,"readerPane",.38);
        clear("",text.t("pick"));
    }

    private static ScrollPane scroll(Node node){
        var pane=new ScrollPane(node);
        pane.setFitToWidth(true);
        return pane;
    }
    private Tab tab(String key,Node node){
        var tab=new Tab(text.t(key),node);tab.setId("pi-"+key);
        return tab;
    }
    private static TextArea output(String key){
        var area=new TextArea();
        area.setId("pi-"+key);
        area.getStyleClass().add("mono");
        area.setWrapText(true);
        area.setEditable(false);
        return area;
    }

    void clear(String description,String why){
        stop.set(true);
        revision++;
        page=null;
        visible(cancel,false);
        association.setText("");
        visible(association,false);
        overview.setText(description);
        reason.setText(why);
        hint.setText(why);
        suggestion.setText("");
        interpretations.clear();
        result.clear();
        layers.clear();
        tree.setRoot(new TreeItem<>(new Part("",0,0,null)));
        hex.clear();
        visible(hex,false);
        visible(hidden,true);
        tabs.getSelectionModel().select(summary);
        structure.setDisable(true);
        values.setDisable(true);
        tools.setDisable(true);
    }

    Slice selection(){
        return page==null||hex.size()==0?null:new Slice(page.source(),page.seq(),page.flow(),
                page.reverse(),page.stream(),page.offset()+hex.start(),hex.count());
    }

    void show(Slice slice,long total,byte[] data,int count,String description,String info,boolean tls,
              Frames.Frame frame,List<Range> ranges,List<Segment> original){
        Tab previous=tabs.getSelectionModel().getSelectedItem();
        clear(description,info);
        page=slice;
        int lookup=revision;
        var serviceLab=new openthedoor.lab.LabService(text.ui.store(),text.ui.project());
        text.ui.async(()->serviceLab.association(slice),link->{
            if(lookup!=revision||link==null)return;
            var words=LabResults.messages(text.ui);
            var state=words.containsKey(link.decision())?words.getString(link.decision()):words.getString("UNKNOWN");
            association.setText(text.ui.t("lab")+" · "+link.name()+" · v"+link.version()+" · "+state);
            visible(association,true);
        });
        encrypted=tls;
        structure.setDisable(false);
        tools.setDisable(data.length==0);
        values.setDisable(data.length==0);
        if(previous==structure||!previous.isDisable())tabs.getSelectionModel().select(previous);
        visible(hidden,false);
        visible(hex,true);
        var next=ranges.stream().filter(r->r.offset()+r.length()>slice.offset()&&!r.kind().equals("GAP")).findFirst();
        long after=data.length>0?slice.offset()+data.length:next.map(Range::offset).orElse(total);
        hex.show(data,slice.offset(),total,after,slice.reverse(),count);
        if(count>data.length)reason.setText(info+"\n"+text.t("short"));
        if(data.length==0)reason.setText(info+"\n"+text.t("gap"));
        if(frame!=null){
            for(var f:frame.fields())part(f.layer(),f.name()+"  "+shorten(f.value()),f.offset(),f.length());
            if(frame.truncated()||frame.fragmented()||!frame.issue().isEmpty())
                reason.setText(reason.getText()+"\n"+text.t("limited")+"  "+text.t(frame.issue()));
        }
        for(var r:ranges)part(text.t("ranges"),text.t(r.kind())+"   ("+r.length()+")",r.offset(),
                (int)Math.min(r.length(),1048576));
        for(var s:original) {
            var link=new Slice(page.source(),s.packet(),page.flow(),s.reverse(),false,s.frameOffset(),s.length());
            layer(text.t("sources")).getChildren().add(new TreeItem<>(new Part("#"+s.packet()+
                    "   ·   "+s.offset()+"  →  "+(s.offset()+s.length()),s.frameOffset(),s.length(),link)));
        }
        if(data.length>0)part(text.t("data"),text.t("window"),slice.offset(),data.length);
        if(tls){suggestion.setText(text.t("encrypted"));return;}
        long at=frame==null?slice.offset():frame.payloadOffset();
        int length=frame==null?data.length:frame.payloadLength();
        if(at<0||length<=0||at<slice.offset()||at-slice.offset()>=data.length)return;
        int local=(int)(at-slice.offset());
        int end=local+Math.min(length,data.length-local);
        var payload=Arrays.copyOfRange(data,local,end);
        part(text.t("data"),text.t("payload"),at,payload.length);
        if(payload.length>1&&(payload[0]==31&&(payload[1]&255)==139||payload[0]==120))
            suggestion.setText(text.t("maybeCompressed")+"\n");
        int task=revision;
        boolean dns=frame!=null&&(frame.sport()==53||frame.dport()==53);
        String protocol=dns?("TCP".equals(frame.transport())?"DNS_TCP":"DNS"):"AUTO";
        text.ui.async(()->BinaryTools.decode(payload,protocol),decoded->{
            if(task==revision)populate(decoded,at);
        });
    }

    private TreeItem<Part> layer(String name){
        return layers.computeIfAbsent(name,key->{
            var node=new TreeItem<>(new Part(key,0,0,null));
            node.setExpanded(true);
            tree.getRoot().getChildren().add(node);
            return node;
        });
    }
    private void part(String name,String value,long offset,int length){
        layer(name).getChildren().add(new TreeItem<>(new Part(value,offset,length,null)));
    }
    private static String shorten(String s){
        if(s==null)return "";
        String shown=s.substring(0,Math.min(200,s.length())).replaceAll("\\p{Cntrl}","·");
        return s.length()>200?shown+"…":shown;
    }

    private void populate(Decode d,long at){
        String title=d.format()+"   ·   "+text.t(d.status())+
                (d.issue()==null||d.issue().isBlank()?"":"   ·   "+text.t(d.issue()));
        suggestion.setText((suggestion.getText().startsWith(text.t("maybeCompressed"))?text.t("maybeCompressed")+"\n":"")
                +text.t("detected")+"  "+title);
        String group=title+"  @ "+at;
        int i=0;
        for(var f:d.fields()){
            if(i++>=256)break;
            part(group,f.name()+"  "+shorten(f.value()),at+f.offset(),f.offset()<0?0:f.length());
        }
        for(var m:d.messages()){
            if(i++>=256)break;
            part(group,m.kind()+"  "+text.t(m.status()),at+m.offset(),m.length());
        }
        if(i>256)part(group,text.t("truncated"),at,0);
    }

    private void changed(){
        if(page==null||tabs.getSelectionModel().getSelectedItem()!=values)return;
        if(!hex.hasSelection()){interpretations.setText(text.t("select"));return;}
        byte[] reading=hex.selected();
        var out=new StringBuilder(text.t("meaning")).append('\n');
        if(reading.length>512)out.append(text.t("first512")).append('\n');
        BinaryTools.read(Arrays.copyOf(reading,Math.min(512,reading.length))).forEach((key,value)->
                out.append(key).append("   ").append(shorten(value)).append('\n'));
        interpretations.setText(out.toString());
        interpretations.positionCaret(0);
    }

    private record Output(String message,Decode decoded,Framing frames){}
    private void run(String kind){
        var target=selection();
        if(target==null)return;
        if(encrypted){result.setText(text.t("encrypted"));return;}
        byte[] data=hex.selected();
        String hint=decoder.getValue(),zip=compression.getValue(),frame=framing.getValue(),param=size.getText().strip();
        stop.set(true);
        AtomicBoolean token=stop=new AtomicBoolean();
        visible(cancel,true);
        result.setText(text.ui.t("workingLocal"));
        int task=revision;
        String scope="@ "+target.offset()+" + "+target.length()+"\n";
        text.ui.async(()->{
            if(kind.equals("decode")){
                Decode d=BinaryTools.decode(data,hint);
                service.record(target,d.format(),d.status());
                String preview="";
                for(var message:d.messages()){
                    if(!message.status().equals("VALID"))continue;
                    byte[] body=message.body();
                    if(body.length==0)continue;
                    preview="\n"+message.kind()+" · "+body.length+" B\n"+
                            InspectorHex.decode(Arrays.copyOf(body,Math.min(body.length,1024)),false)
                            +(body.length>1024?"…":"");
                    break;
                }
                return new Output(d.format()+"   ·   "+d.status()+"   "+d.issue()+preview,d,null);
            }
            if(kind.equals("frame")){
                int width=frame.equals("FIXED")?Integer.parseInt(param):1;
                String delimiter=frame.equals("DELIMITER")?param:"";
                Framing f=BinaryTools.frame(data,frame,width,delimiter);
                if(!token.get()){
                    new InspectionBook(service).profile("default",frame,width,delimiter);
                    service.record(target,"FRAME/"+frame,f.status());
                }
                return new Output(f.kind()+"   ·   "+f.status()+"   ·   "+f.parts().size()+" ×   ·   "+f.consumed(),null,f);
            }
            Inflation z=BinaryTools.inflate(data,zip,0,token::get);
            if(!token.get())service.record(target,"ZIP/"+z.format(),z.status());
            byte[] raw=z.bytes();
            String preview=raw==null||raw.length==0?"":"\n"+raw.length+" B\n"+
                    InspectorHex.decode(Arrays.copyOf(raw,Math.min(raw.length,1024)),false)+(raw.length>1024?"…":"");
            return new Output(z.format()+"   ·   "+z.status()+"   "+z.issue()+preview,null,null);
        },out->{
            if(task!=revision||token!=stop)return;
            visible(cancel,false);
            if(token.get()){result.setText(text.t("cancelled"));return;}
            result.setText(scope+out.message());
            if(out.decoded()!=null)populate(out.decoded(),target.offset());
            if(out.frames()!=null){
                int n=0;
                for(var hit:out.frames().parts()){
                    if(n++>=256)break;
                    part(text.t("hypothesis"),"#"+n,target.offset()+hit.offset(),hit.length());
                }
            }
        },()->{
            if(task!=revision||token!=stop)return;
            visible(cancel,false);
            result.setText(text.t(token.get()?"cancelled":"invalid"));
        });
    }
}
