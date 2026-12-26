package openthedoor.desktop;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.function.BiConsumer;
import java.util.stream.IntStream;
import javafx.geometry.Point2D;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.*;
import javafx.scene.shape.Path;
import javafx.scene.text.Text;
import openthedoor.inspection.binary.BinaryTools;
import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.NetworkControls.*;
import static openthedoor.desktop.InspectorText.visible;

/** Fixed-size byte window. Only visible rows lay out glyphs and selection shapes. */
final class InspectorHex extends VBox {
    static final int WINDOW=16*1024;
    private static final HexFormat HEX=HexFormat.of().withUpperCase();
    private final InspectorText text;
    private final BiConsumer<Long,Integer> seek;
    private final Runnable changed;
    private final Button previous,next,copy;
    private final TextField address,length;
    private final Label status=label("","muted");
    private final ListView<Integer> rows=new ListView<>();
    private final TextArea plain=new TextArea();
    private final ComboBox<String> mode,format;
    private final ComboBox<Integer> columns=new ComboBox<>();
    private byte[] bytes=new byte[0];
    private long offset,total,afterWindow;
    private int anchor=-1,cursor=-1;

    InspectorHex(InspectorText text,BiConsumer<Long,Integer> seek,Runnable changed){
        this.text=text;
        this.seek=seek;
        this.changed=changed;
        setId("pi-reader");
        setSpacing(4);
        setMinWidth(330);
        setMinHeight(122);
        previous=text.btn("prevBytes",()->seek.accept(Math.max(0,offset-WINDOW),0));
        next=text.btn("nextBytes",()->seek.accept(afterWindow,0));
        address=field("pi-offset","",text.t("offset"));
        length=field("pi-length","",text.t("size"));
        address.setPrefColumnCount(8);
        address.setMinWidth(62);
        length.setPrefColumnCount(5);
        length.setMinWidth(45);
        length.setMaxWidth(76);
        address.setOnAction(e->go());
        length.setOnAction(e->go());
        columns.setId("pi-columns");
        columns.setAccessibleText(text.t("columns"));
        columns.getItems().addAll(8,16,32);
        int n=(int)text.ui.layout.dimension("bytesPerRow",16,8,32);
        columns.setValue(columns.getItems().contains(n)?n:16);
        columns.setOnAction(e->{
            text.ui.layout.put("bytesPerRow",columns.getValue());
            update();
        });
        mode=text.choices("mode","HEX","ASCII","UTF-8");
        mode.setOnAction(e->update());
        rows.setId("pi-hex");
        rows.setCellFactory(view->new HexLine());
        rows.setFixedCellSize(21);
        rows.setFocusTraversable(true);
        rows.setOnMousePressed(e->hit(e,e.isShiftDown()));
        rows.setOnMouseDragged(e->hit(e,true));
        rows.setOnKeyPressed(e->{
            int step=switch(e.getCode()){
                case LEFT->-1; case RIGHT->1; case UP->-columns.getValue(); case DOWN->columns.getValue();
                default->0;
            };
            if(step!=0&&bytes.length>0){
                choose(Math.clamp(cursor+step,0,bytes.length-1),e.isShiftDown(),true);
                e.consume();
            }
            if(e.getCode()==KeyCode.C&&e.isShortcutDown()&&cursor>=0){copy();e.consume();}
        });
        rows.setPlaceholder(note(text.t("noBytes")));
        plain.setId("pi-text");
        plain.setEditable(false);
        plain.setWrapText(true);
        plain.getStyleClass().add("mono");
        var middle=new StackPane(rows,plain);
        middle.setMinHeight(36);
        VBox.setVgrow(middle,Priority.ALWAYS);
        format=text.choices("copyAs","HEX","COMPACT","BASE64","TEXT","ARRAY","JSON");
        copy=text.btn("copy",this::copy);
        status.setId("pi-selection");
        status.setMinWidth(0);
        HBox.setHgrow(status,Priority.ALWAYS);
        var selectAll=text.btn("window",()->select(0,bytes.length));
        getChildren().addAll(row(4,previous,next,label(text.t("offset"),"muted"),address,label("+","muted"),length,text.btn("go",this::go),columns,mode),
                middle,row(6,status,space(),selectAll,format,copy));
        clear();
    }

    void clear(){show(new byte[0],0,0,0,false,0);}
    void show(byte[] data,long base,long total,long after,boolean reverse,int count){
        this.bytes=data;
        this.offset=base;
        this.total=total;
        this.afterWindow=after;
        previous.setDisable(base==0);
        next.setDisable(after>=total||after<=base);
        rows.getStyleClass().removeAll("to-a","to-b");
        rows.getStyleClass().add(reverse?"to-a":"to-b");
        rows.getItems().clear();
        anchor=cursor=-1;
        if(count>0&&data.length>0){anchor=0;cursor=Math.min(count,data.length)-1;}
        update();
    }
    private void update(){
        boolean hex=mode.getValue().equals("HEX");
        visible(rows,hex);
        visible(plain,!hex);
        columns.setDisable(!hex);
        plain.setText(hex?"":decode(bytes,mode.getValue().equals("ASCII")));
        int n=columns.getValue();
        rows.getItems().setAll(IntStream.range(0,(bytes.length+n-1)/n).boxed().toList());
        if(!rows.getItems().isEmpty())rows.scrollTo(cursor<0?0:start()/n);
        refresh();
    }
    static String decode(byte[] data,boolean ascii){
        if(!ascii)return new String(data,StandardCharsets.UTF_8).replaceAll("[\\p{Cntrl}&&[^\\r\\n\\t]]","·");
        var out=new StringBuilder(data.length);
        for(byte b:data)out.append(b>=32&&b<127||b==10||b==13||b==9?(char)b:'·');
        return out.toString();
    }
    private void go(){
        try{
            String input=address.getText().strip();
            long at=input.startsWith("0x")||input.startsWith("0X")?
                    Long.parseLong(input.substring(2),16):Long.parseLong(input);
            int size=length.getText().isBlank()?0:Integer.parseInt(length.getText().strip());
            if(at<0||at>=total||size<0||size>1048576||size>total-at)throw new IllegalArgumentException();
            seek.accept(at,size);
        }catch(IllegalArgumentException ex){status.setText(text.t("offsetError"));}
    }
    void select(int from,int count){
        if(from<0||from>=bytes.length||count<=0)return;
        anchor=from;
        cursor=Math.min(bytes.length-from,count)+from-1;
        mode.setValue("HEX");
        rows.scrollTo(from/columns.getValue());
        refresh();
    }
    void deselect(){anchor=cursor=-1;refresh();}
    private void choose(int at,boolean extend,boolean scroll){
        if(!extend||anchor<0)anchor=at;
        cursor=at;
        if(scroll)rows.scrollTo(at/columns.getValue());
        refresh();
    }
    private void hit(MouseEvent e,boolean extend){
        if(!e.isPrimaryButtonDown())return;
        for(Node cell:rows.lookupAll(".list-cell")){
            if(!(cell instanceof HexLine line)||line.isEmpty())continue;
            Point2D point=line.glyphs.sceneToLocal(e.getSceneX(),e.getSceneY());
            if(!line.glyphs.getLayoutBounds().contains(point))continue;
            int index=line.glyphs.hitTest(point).getCharIndex()-line.headChars;
            int n=columns.getValue();
            if(index<0||index==3*n)continue;
            int at=line.getItem()*n+(index<3*n?index/3:index-3*n-1);
            if(at<bytes.length)choose(at,extend,false);
            break;
        }
    }
    private void refresh(){
        address.setText(Long.toString(offset+start()));
        length.setText(cursor<0?"":Integer.toString(count()));
        String range=bytes.length==0?"—":(offset+start())+"…"+(offset+start()+count()-1);
        String msg=range+" / "+total+"  ·  "+count()+" "+text.t("bytes");
        status.setText(msg);
        status.setTooltip(new Tooltip(msg));
        copy.setDisable(cursor<0);
        rows.refresh();
        changed.run();
    }
    private void copy(){
        try{
            var value=BinaryTools.copy(selected(),format.getValue());
            var data=new ClipboardContent();
            data.putString(value);
            status.setText(text.t(Clipboard.getSystemClipboard().setContent(data)?"copied":"invalid"));
        }catch(RuntimeException ex){status.setText(text.t("invalid"));}
    }
    int start(){return cursor<0?0:Math.min(anchor,cursor);}
    int count(){return cursor<0?bytes.length:Math.abs(cursor-anchor)+1;}
    boolean hasSelection(){return cursor>=0;}
    byte[] selected(){return Arrays.copyOfRange(bytes,start(),start()+count());}
    long base(){return offset;}
    int size(){return bytes.length;}

    private final class HexLine extends ListCell<Integer>{
        private final Text glyphs=new Text();
        private final Path marks=new Path();
        private final StackPane line=new StackPane(marks,glyphs);
        private int headChars;
        HexLine(){
            line.setAlignment(Pos.CENTER_LEFT);
            marks.setManaged(false);
            marks.getStyleClass().add("pi-mark");
            glyphs.getStyleClass().add("pi-glyph");
            setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        }
        @Override protected void updateItem(Integer item,boolean empty){
            super.updateItem(item,empty);
            if(empty||item==null||item*columns.getValue()>=bytes.length){glyphs.setText("");setGraphic(null);return;}
            int n=columns.getValue(),pos=item*n,end=Math.min(pos+n,bytes.length);
            String base=Long.toHexString(offset+pos);
            var output=new StringBuilder("0".repeat(Math.max(0,8-base.length()))+base+"  ");
            headChars=output.length();
            for(int i=pos;i<pos+n;i++)output.append(i>=end?"  ":HEX.toHexDigits(bytes[i])).append(' ');
            output.append(' ');
            for(int i=pos;i<end;i++)output.append(bytes[i]>=32&&bytes[i]<127?(char)bytes[i]:'·');
            glyphs.setText(output.toString());
            setGraphic(line);
        }
        @Override protected void layoutChildren(){
            super.layoutChildren();
            marks.getElements().clear();
            if(cursor<0||isEmpty()||getItem()==null)return;
            int n=columns.getValue(),pos=getItem()*n;
            int a=Math.max(0,start()-pos),b=Math.min(n,start()+count()-pos);
            if(a>=b)return;
            marks.setLayoutX(glyphs.getLayoutX());
            marks.setLayoutY(glyphs.getLayoutY());
            marks.getElements().addAll(glyphs.rangeShape(headChars+3*a,headChars+3*b-1));
            marks.getElements().addAll(glyphs.rangeShape(headChars+3*n+1+a,headChars+3*n+1+b));
        }
    }
}
