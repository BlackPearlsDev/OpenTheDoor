package openthedoor.desktop;

import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import javafx.animation.*;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.util.Duration;
import openthedoor.detect.ProtocolDetector;
import openthedoor.network.*;
import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.NetworkControls.*;

/** Bounded live ring and a separate, seekable view of committed observations. */
final class PacketPane implements AutoCloseable {
    private static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.systemDefault());
    private static final int PAGE=4096;
    private final Workspace ui;
    private final NetworkService service;
    private volatile boolean closed;
    PacketPane(Workspace ui,NetworkService service){this.ui=ui;this.service=service;}
    private String t(String key){return NetworkText.t(ui,key);}
    Node view(String session,long connection){return new Browser(session,connection).view();}
    @Override public void close(){closed=true;}
    private final class Browser {
        final String session;
        final long connection;
        final TableView<NetworkEvent> table=new TableView<>();
        final Label scope=note(""),info=note("");
        final TextArea body=new TextArea();
        final ComboBox<String> mode=new ComboBox<>();
        final Deque<Long> pages=new ArrayDeque<>();
        long after;
        boolean busy,attached;
        int offset,request;
        boolean replacing;
        final Button left=button("◀",()->{offset=Math.max(0,offset-PAGE);read();});
        final Button right=button("▶",()->{offset+=PAGE;read();});
        final Button link=button(t("link"),()->{var e=selected();if(e!=null)ui.network.link(e.session(),e.seq());});
        final Button previous=button(t("prev"),()->{if(!pages.isEmpty()){after=pages.pop();refresh();}});
        final Button next=button(t("next"),()->{
            if(!table.getItems().isEmpty()){pages.push(after);after=table.getItems().getLast().seq();refresh();}
        });
        final CheckBox paused=new CheckBox(t("pause"));
        final Map<String,String> names=new HashMap<>();
        Browser(String session,long connection){this.session=session;this.connection=connection;}
        boolean live(){return session==null || session.isBlank();}
        NetworkEvent selected(){return table.getSelectionModel().getSelectedItem();}
        String name(String id){return names.getOrDefault(id,id.equals("legacy")?t("legacy"):id.substring(0,Math.min(8,id.length())));}
        String format(String code){return t("TLS_HANDSHAKE".equals(code)?"tlsFormat":code);}
        Node view(){
            table.setId("packetTable");
            table.setPlaceholder(note(t("noData")));
            table.setPrefHeight(170);table.setMinHeight(116);
            column(table,t("clock"),113,e->CLOCK.format(Instant.ofEpochMilli(e.at())));
            column(table,"↕",50,e->e.sent()?"↑":"↓");
            column(table,t("listener"),122,e->name(e.listener()));
            column(table,"#",58,NetworkEvent::connection);
            column(table,t("transport"),104,e->e.transport()==null?"—":e.transport().name());
            column(table,t("kind"),148,e->NetworkText.kind(ui,e.kind()));
            column(table,"B",68,NetworkEvent::size);
            column(table,t("format"),141,e->format(e.format()));
            column(table,t("confidence"),115,e->t(e.confidence()));
            table.getColumns().forEach(c->c.setSortable(false));
            ui.layout.columns(table);
            table.getSelectionModel().selectedItemProperty().addListener((o,b,e)->{
                if(!replacing){offset=0;read();}
            });
            mode.getItems().addAll("HEX","ASCII","UTF-8","pretty");
            mode.setConverter(display(k->k==null?"":t(k)));
            mode.setValue("HEX");mode.setId("packetMode");
            mode.setOnAction(e->{offset=0;read();});
            body.setId("packetBody");body.setEditable(false);body.setPrefRowCount(6);
            body.setWrapText(true);body.getStyleClass().add("mono");
            link.setId("packetLink");left.setId("payloadPrev");right.setId("payloadNext");
            left.setTooltip(new Tooltip(t("prev")));right.setTooltip(new Tooltip(t("next")));
            var all=button(t("allLive"),()->ui.network.inspect(null,0));
            var selectedSession=button(t("history"),()->{
                var e=selected();if(e!=null)ui.network.inspect(e.session(),e.connection());
            });
            selectedSession.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());
            var inspect=action(ui,"inspector","netInspect",()->{
                var event=selected();
                if(event!=null)ui.inspector.listener(event.session(),event.connection(),event.seq());
            },"primary");
            inspect.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());
            var head=live()?actions(paused,selectedSession,inspect):actions(all,previous,next,paused,inspect);
            var view=new VBox(7,head,scope,table,actions(mode,left,right,button(t("reload"),this::read),link),info,body);
            view.setMinHeight(420);
            VBox.setVgrow(table,Priority.ALWAYS);VBox.setVgrow(body,Priority.ALWAYS);
            var timer=new Timeline(new KeyFrame(Duration.millis(600),e->{if(!paused.isSelected())refresh();}));
            timer.setCycleCount(Animation.INDEFINITE);
            view.sceneProperty().addListener((o,b,scene)->{
                attached=scene!=null;
                if(attached){refresh();timer.play();}
                else{timer.stop();request++;body.clear();}
            });
            read();
            return view;
        }
        void refresh(){
            if(busy||closed||!attached)return;
            for(var v:service.listeners())names.put(v.config().id(),v.config().name());
            if(live()){
                var list=service.events().stream().filter(e->e.seq()>0).toList().reversed();
                replace(list);
                scope.setText(t("window")+"  "+list.size()+"  ·  "+t("evicted")+" "+service.evicted());
            }else{
                busy=true;
                previous.setDisable(true);next.setDisable(true);
                ui.async(()->service.events(session,connection,after),rows->{
                    busy=false;
                    if(!attached||closed)return;
                    replace(rows);
                    previous.setDisable(pages.isEmpty());
                    next.setDisable(rows.size()<250);
                    scope.setText(t("stored")+" "+session.substring(0,Math.min(8,session.length()))+
                            "  ·  "+(connection>0?"#"+connection+"  ·  ":"")+t("after")+" "+after);
                    if(rows.size()<250 && service.listeners().stream().noneMatch(v->v.session().equals(session)&&v.state()==State.RUNNING))
                        paused.setSelected(true);
                },()->{busy=false;scope.setText(t("STORAGE"));});
            }
        }
        void replace(List<NetworkEvent> rows){
            var old=selected();
            var items=table.getItems();
            if(items.size()==rows.size() && (rows.isEmpty()||items.getFirst().equals(rows.getFirst())
                    &&items.getLast().equals(rows.getLast())))return;
            replacing=true;
            items.setAll(rows);
            if(old!=null){
                for(int i=0;i<rows.size();i++)if(rows.get(i).session().equals(old.session()) && rows.get(i).seq()==old.seq()){
                    table.getSelectionModel().select(i);replacing=false;return;
                }
            }
            replacing=false;
            if(!items.isEmpty())table.getSelectionModel().selectFirst();else read();
        }
        void read(){
            int token=++request;
            var e=selected();
            link.setDisable(e==null);left.setDisable(true);right.setDisable(true);
            info.setText("");body.clear();
            if(e==null)return;
            String selectedMode=mode.getValue();
            int start=offset;
            String details=ExplorerControls.date(e.at())+"  ·  "+e.session().substring(0,Math.min(e.session().length(),8))+" / "+e.seq()+
                    "  ·  "+t(e.reason())+"  ·  "+(e.metadata().equals("legacy")?t("legacy"):e.metadata())+(e.alternatives().isEmpty()?"":"  ·  "+t("alternatives")+" "+
                    Arrays.stream(e.alternatives().split(",")).map(this::format).collect(java.util.stream.Collectors.joining(", ")));
            info.setText(details);
            if(e.size()==0){body.setText(t("empty"));return;}
            if(selectedMode.equals("pretty") && e.size()>65536){body.setText(t("tooLarge"));return;}
            int take=selectedMode.equals("pretty")?65536:PAGE;
            ui.async(()->{
                var bytes=service.payload(e.session(),e.seq(),start,take);
                if(bytes==null && start==0 && e.preview()!=null && e.preview().length==e.size())bytes=e.preview();
                if(bytes==null)return null;
                String value=switch(selectedMode){
                    case "ASCII" -> new String(bytes,StandardCharsets.ISO_8859_1).replaceAll("[^ -~]","·");
                    case "UTF-8" -> new String(bytes,StandardCharsets.UTF_8);
                    case "pretty" -> ProtocolDetector.pretty(bytes);
                    default -> hex(bytes,start);
                };
                return new Chunk(value,bytes.length);
            },chunk->{
                if(!attached||closed||request!=token)return;
                if(chunk==null){body.setText(t("private"));return;}
                body.setText(chunk.value().isEmpty()?t("noPretty"):chunk.value());
                info.setText(details+"  ·  "+start+" – "+(start+chunk.length()-1)+" / "+e.size()+" B");
                left.setDisable(start==0);right.setDisable(start+chunk.length()>=e.size());
            },()->{if(token==request)body.setText(t("STORAGE"));});
        }
    }
    private record Chunk(String value,int length){}
    private static String hex(byte[] data,int base){
        var out=new StringBuilder();var format=HexFormat.ofDelimiter(" ");
        for(int i=0;i<data.length;i+=16){
            int end=Math.min(data.length,i+16);
            out.append(HexFormat.of().toHexDigits(base+i)).append("  ").append(format.formatHex(data,i,end))
               .append("   ".repeat(17-(end-i)));
            for(int j=i;j<end;j++)out.append(data[j]>=32&&data[j]<127?(char)data[j]:'·');
            out.append('\n');
        }
        return out.toString();
    }
}
