package openthedoor.desktop;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import openthedoor.inspection.stream.Frames;
import openthedoor.storage.CaptureJob;
import openthedoor.storage.InspectionService;
import openthedoor.storage.InspectionService.*;
import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.NetworkControls.*;
import static openthedoor.desktop.InspectorText.visible;

/** A page belongs to one project and one FX view. Never carry the opt-in across views or recordings. */
final class InspectorPane {
    static final int LIMIT=100;
    private final Workspace ui;
    private Source source;
    private long filter,seq;
    private Slice target;
    private Screen current;

    InspectorPane(Workspace ui){this.ui=ui;}
    void capture(String id,long flow,long seq){start(new Source(true,id),flow,seq,null);}
    void listener(String id,long connection,long seq){start(new Source(false,id),connection,seq,null);}
    void open(Slice selection){start(selection.source(),selection.flow(),selection.seq(),selection);}
    private void start(Source origin,long flow,long number,Slice desired){
        source=origin;
        filter=Math.max(flow,0);
        seq=number;
        target=desired;
        ui.navigate("inspector");
    }
    void reset(){deactivate();source=null;filter=seq=0;target=null;}
    void deactivate(){
        if(current!=null){current.close();current=null;}
    }
    void refresh(){if(current!=null)current.tick();}
    Node view(){deactivate();current=new Screen();return current.view();}
    void demo(){ui.navigate("inspector");if(current!=null)current.demo();}

    static <T> TableView<T> grid(InspectorText text,String id,Function<T,Boolean> reverse){
        var table=new TableView<T>();
        table.setId("pi-"+id);
        table.setTableMenuButtonVisible(true);
        table.setPlaceholder(note(text.t("empty")));
        table.setMinHeight(84);
        table.setMinWidth(0);
        table.setRowFactory(v->new TableRow<>(){
            @Override protected void updateItem(T item,boolean empty){
                super.updateItem(item,empty);
                getStyleClass().removeAll("to-a","to-b");
                if(item!=null&&!empty)getStyleClass().add(reverse.apply(item)?"to-a":"to-b");
            }
        });
        VBox.setVgrow(table,Priority.ALWAYS);
        return table;
    }

    static <T,R> void col(InspectorText text,TableView<T> rows,String key,int width,Function<T,R> value,boolean on){
        column(rows,text.t(key),width,value);
        text.ui.layout.column(rows,rows.getId(),key,on);
    }

    private record Loaded(byte[] data,Frames.Frame frame){}
    private final class Screen {
        final InspectorText text=new InspectorText(ui);
        final InspectionService service=new InspectionService(ui.store(),ui.project());
        final InspectorDetails details=new InspectorDetails(text,service,this::seek,this::jump);
        final TableView<Entry> table=grid(text,"table",Entry::reverse);
        final ComboBox<Listing> sources=new ComboBox<>();
        final Label count=label("","muted");
        final Label state=label("","muted");
        final CheckBox reveal=new CheckBox(text.t("reveal")),pause=new CheckBox(text.t("pause"));
        final Button demo=text.btn("demo",this::demo);
        final Button stop=text.btn("stop",this::stop,"danger");
        final Button follow=text.btn("follow",()->follow(null),"primary");
        final Button prev=text.btn("previous",this::previous),next=text.btn("next",this::next);
        final Button back=text.btn("entries",this::entries);
        final Button only=text.btn("only",this::restrict);
        final Button original=text.btn("original",this::original);
        final VBox pages=new VBox(5);
        final ArrayDeque<Long> history=new ArrayDeque<>();
        long after,firstSeq,lastSeq,loaded=-1;
        int version,read;
        boolean ignore,busy,live;
        Entry selected;
        Slice masked;
        InspectorStream stream;
        Slice pending=target;
        String t(String key){return text.t(key);}

        Node view(){
            target=null;
            sources.setId("pi-source");
            sources.setPromptText(t("source"));
            sources.setMinWidth(130);
            sources.setPrefWidth(260);
            sources.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(sources,Priority.ALWAYS);
            sources.setConverter(display(s->t(s.source().capture()?"capture":"listener")+"   ·   "+s.title()+
                    "   ·   "+s.count()+"   ·   "+t(s.state())));
            sources.setOnAction(e->{
                var picked=sources.getValue();
                if(ignore||picked==null||picked.source().equals(source))return;
                go(picked.source(),0,0,null);
            });
            reveal.setId("pi-reveal");
            reveal.setMinWidth(Region.USE_PREF_SIZE);
            pause.setMinWidth(Region.USE_PREF_SIZE);
            reveal.setTooltip(new Tooltip(t("privacy")));
            reveal.setOnAction(e->{
                if(stream!=null)stream.reveal(reveal.isSelected());
                else displaySelected();
            });
            pause.setId("pi-pause");
            pause.setOnAction(e->{if(!pause.isSelected())tick();});
            stop.setDisable(true);
            count.setId("pi-count");
            state.setId("pi-state");
            state.setMinWidth(0);
            col(text,table,"number",65,Entry::seq,true);
            col(text,table,"at",169,p->DiscoveryDetails.date(p.at()),true);
            col(text,table,"direction",82,p->direction(p.reverse()),true);
            col(text,table,"flow",65,Entry::flow,true);
            col(text,table,"transport",88,Entry::transport,true);
            col(text,table,"protocol",100,p->t(p.protocol()),true);
            col(text,table,"size",75,Entry::size,true);
            col(text,table,"format",84,p->t(p.format()),true);
            col(text,table,"status",121,p->t(p.status()),true);
            col(text,table,"confidence",112,p->t(p.confidence()),false);
            col(text,table,"event",112,p->t(p.kind()),false);
            table.getSelectionModel().selectedItemProperty().addListener((o,b,e)->{
                if(ignore||stream!=null)return;
                masked=null;
                selected=e;
                if(e!=null)seq=e.seq();
                displaySelected();buttons();
            });
            table.setOnMouseClicked(e->{if(e.getClickCount()==2&&!follow.isDisabled())follow(null);});
            var top=row(7,sources,demo,text.btn("refresh",this::reload),pause,stop,reveal,follow,back);
            var menu=row(6,prev,count,next,only,original,state);
            pages.getChildren().setAll(menu,table);
            pages.setMinHeight(124);
            var split=new SplitPane(pages,details);
            split.setOrientation(Orientation.VERTICAL);
            split.setMinHeight(314);
            ui.layout.split(split,"panes",.43);
            VBox.setVgrow(split,Priority.ALWAYS);
            var box=new VBox(6,top,InspectionActions.bar(ui,service,details::selection,this::jump),split);
            box.setId("pi-screen");
            after=Math.max(0,seq-1);
            buttons();
            reload();
            return box;
        }

        String direction(boolean reverse){return t(source!=null&&source.capture()?
                reverse?"backward":"forward":reverse?"reply":"request");}
        String describe(Entry e){
            return "#"+e.seq()+"   ·   "+direction(e.reverse())+"   ·   "+e.size()+" "+t("bytes")+
                    "\n"+t("flow")+" "+e.flow()+"   ·   "+e.transport()+"   ·   "+t(e.protocol())+
                    "   ·   "+t(e.status());
        }
        boolean encrypted(Entry e){
            return e.source().capture()&&List.of("TLS","HTTPS","WSS","QUIC").stream()
                    .anyMatch(p->e.protocol().startsWith(p));
        }
        void close(){version++;read++;release();details.clear("","");}
        void release(){
            if(stream!=null){stream.close();stream=null;}
        }
        void tick(){
            if(stream!=null){stream.tick();return;}
            if(busy||pause.isSelected()||!live)return;
            fetch(false);
        }
        void demo(){
            demo.setDisable(true);
            ui.async(service::demo,id->{
                if(current==this){demo.setDisable(false);go(id,0,0,null);}
            },()->demo.setDisable(false));
        }
        void jump(Slice slice){go(slice.source(),slice.flow(),slice.seq(),slice);}
        void go(Source id,long flow,long number,Slice range){
            if(!id.equals(source))reveal.setSelected(false);
            source=id;
            filter=flow;
            seq=number;
            pending=range;
            after=Math.max(0,number-1);
            history.clear();
            reload();
        }
        void reload(){
            release();
            visible(table,true);
            if(pages.getChildren().size()>2)pages.getChildren().remove(2);
            selected=null;
            masked=null;
            read++;
            table.getItems().clear();
            details.clear("",t("pick"));
            loaded=-1;
            fetch(true);
        }
        void fetch(boolean force){
            busy=true;
            int request=++version;
            buttons();
            ui.async(service::sources,list->{
                if(request!=version)return;
                if(source==null&&!list.isEmpty())source=list.getFirst().source();
                Listing item=list.stream().filter(s->s.source().equals(source)).findFirst().orElse(null);
                live=item==null?source!=null:item.state().equals("ACTIVE");
                if(force||item==null||!item.equals(sources.getValue())){
                    ignore=true;
                    sources.getItems().setAll(list);
                    sources.setValue(item);
                    ignore=false;
                }
                if(source==null){
                    busy=false;details.clear(t("empty"),t("pick"));buttons();
                }else if(!force&&live&&item!=null&&loaded==item.count()){
                    busy=false;buttons();
                }else{
                    loaded=item==null?-1:item.count();
                    var origin=source;
                    long flow=filter,offset=after;
                    ui.async(()->service.page(origin,flow,offset,LIMIT+1),items->{
                        if(request==version)fill(items,force);
                    },()->failed(request));
                }
            },()->failed(request));
        }
        void failed(int request){
            if(request!=version)return;
            busy=live=false;
            details.clear("",t("missing"));
            buttons();
        }
        boolean more;
        void fill(List<Entry> items,boolean force){
            busy=false;
            more=items.size()>LIMIT;
            List<Entry> page=items.subList(0,Math.min(items.size(),LIMIT));
            ignore=true;
            Entry before=selected;
            // The page cursor must not depend on the user’s sort order in the TableView.
            firstSeq=page.isEmpty()?0:page.getFirst().seq();
            lastSeq=page.isEmpty()?0:page.getLast().seq();
            table.getItems().setAll(page);
            if(!table.getSortOrder().isEmpty())table.sort();
            selected=page.stream().filter(e->e.seq()==seq).findFirst().orElse(page.isEmpty()?null:page.getFirst());
            if(selected!=null){
                seq=selected.seq();
                table.getSelectionModel().select(selected);
                if(force)table.scrollTo(selected);
            }
            ignore=false;
            buttons();
            if(selected==null){details.clear(t("empty"),t(live?"waiting":"pick"));return;}
            var requested=pending;
            pending=null;
            if(requested!=null&&requested.stream()){follow(requested);return;}
            if(requested!=null&&requested.seq()==selected.seq())masked=requested;
            if(force||requested!=null||!selected.equals(before))displaySelected();
        }
        void buttons(){
            boolean following=stream!=null;
            visible(stop,live);
            stop.setDisable(!live);
            visible(pause,live);
            visible(back,following);
            visible(follow,!following);
            visible(only,!following);
            visible(original,following);
            only.setText(filter>0?t("all"):t("only"));
            only.setDisable(busy||filter==0&&(selected==null||selected.flow()<=0));
            follow.setDisable(selected==null||selected.flow()<=0||live||!"TCP".equalsIgnoreCase(selected.transport())
                    ||!selected.available());
            if(following){
                prev.setDisable(!stream.hasPrevious());
                next.setDisable(!stream.hasNext());
                original.setDisable(stream.selected()==null);
                count.setText(stream.count());
                state.setText(stream.state());
            }else{
                prev.setDisable(busy||after==0);
                next.setDisable(busy||!more);
                var rows=table.getItems();
                count.setText(rows.isEmpty()?"0":"#"+firstSeq+"…"+lastSeq);
                state.setText((filter>0?t("flow")+" "+filter+"   ·   ":"")+t(live?"recording":source==null?"pick":"ordering"));
            }
            state.setTooltip(new Tooltip(state.getText()));
        }
        void next(){
            if(stream!=null){stream.page(1);return;}
            if(table.getItems().isEmpty())return;
            history.push(after);after=lastSeq;seq=0;reload();
        }
        void previous(){
            if(stream!=null){stream.page(-1);return;}
            after=history.isEmpty()?0:history.pop();seq=0;reload();
        }
        void restrict(){go(source,filter>0?0:selected.flow(),0,null);}
        void displaySelected(){
            if(selected==null){read++;details.clear("",t("pick"));return;}
            if(masked!=null&&reveal.isSelected()){
                seek(masked.offset(),masked.length());masked=null;
            }else seek(0,0);
        }
        void seek(long offset,int count){
            if(stream!=null){stream.seek(offset,count);return;}
            Entry e=selected;
            if(e==null)return;
            int task=++read;
            String title=describe(e);
            String info=(encrypted(e)?t("encrypted")+"\n":"")+t("help");
            if(!e.available()||!reveal.isSelected()||e.size()==0){
                details.clear(title,t(!e.available()?"unavailable":e.size()==0?"noBytes":"privacy")+"\n"+info);
                return;
            }
            int width=Math.max(InspectorHex.WINDOW,count);
            details.clear(title,ui.t("workingLocal"));
            ui.async(()->{
                if(!e.source().capture())return new Loaded(service.read(e,offset,width),null);
                var raw=service.frameBytes(e);
                byte[] data=raw.content();
                return new Loaded(Arrays.copyOfRange(data,(int)Math.min(offset,data.length),
                        (int)Math.min(offset+width,data.length)),Frames.parse(raw.link(),data,raw.original()));
            },p->{
                if(task!=read)return;
                var slice=new Slice(e.source(),e.seq(),Math.max(0,e.flow()),e.reverse(),false,offset,p.data().length);
                details.show(slice,e.size(),p.data(),count,title,info,encrypted(e),p.frame(),List.of(),List.of());
            },()->{if(task==read)details.clear(title,t("missing"));});
        }
        void follow(Slice target){
            if(selected==null||stream!=null||live)return;
            version++;busy=false;
            read++;
            visible(table,false);
            stream=new InspectorStream(text,service,selected,encrypted(selected),details,this::buttons,this::original);
            pages.getChildren().add(stream.body);
            buttons();
            stream.start(reveal.isSelected(),target);
        }
        void original(){
            if(stream==null)return;
            var s=stream.selected();
            if(s==null)return;
            jump(new Slice(source,s.packet(),selected.flow(),s.reverse(),false,Math.max(0,s.frameOffset()),
                    Math.min(s.length(),1048576)));
        }
        void entries(){
            release();read++;
            if(pages.getChildren().size()>2)pages.getChildren().remove(2);
            visible(table,true);
            displaySelected();buttons();
        }
        void stop(){
            if(source==null)return;
            if(!source.capture()){ui.network.stopSession(source.id());return;}
            var captures=ui.discovery.service();
            if(captures==null)return;
            for(var job:new CaptureJob[]{captures.liveJob(),captures.fileJob()})
                if(job!=null&&job.progress().id().equals(source.id())&&job.progress().active())job.stop();
        }
    }
}
