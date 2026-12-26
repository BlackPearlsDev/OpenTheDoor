package openthedoor.inspection.binary;

import java.io.ByteArrayOutputStream;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static openthedoor.inspection.binary.BinaryTools.*;

/** RFC 6455 clear frames from one direction. Upgraded extensions need a separate decoder. */
final class WebSockets {
    private final List<Message> messages=new ArrayList<>();
    private final List<Field> fields=new ArrayList<>();
    private final List<Field> pieces=new ArrayList<>();
    private final ByteArrayOutputStream joined=new ByteArrayOutputStream();
    private WebSockets(){}
    private Decode stop(String status,String issue){return new Decode("WEBSOCKET",status,issue,fields,messages);}
    static Decode decode(byte[] b,String hint){return new WebSockets().read(b,hint);}
    private Decode read(byte[] b,String hint){
        Boolean masked=hint.equals("WEBSOCKET_CLIENT")?Boolean.TRUE:hint.equals("WEBSOCKET_SERVER")?Boolean.FALSE:null;
        int pos=0,fragment=-1,first=-1;
        while(pos<b.length){
            if(fields.size()>MAX_PARTS-4)return stop("PARTIAL","FIELD_LIMIT");
            if(b.length-pos<2)return stop("PARTIAL","FRAME_HEADER");
            int frame=pos;
            int bits=b[pos++]&255,opcode=bits&15;
            boolean fin=(bits&128)!=0,mask=(b[pos]&128)!=0;
            if(masked!=null && masked!=mask)return stop("INVALID","MASK_DIRECTION");
            masked=mask;
            if((bits&112)!=0)return stop("UNSUPPORTED","EXTENSION");
            String name=switch(opcode){
                case 0 -> "CONTINUATION";
                case 1 -> "TEXT";
                case 2 -> "BINARY";
                case 8 -> "CLOSE";
                case 9 -> "PING";
                case 10 -> "PONG";
                default -> "";
            };
            if(name.isEmpty())return stop("UNSUPPORTED","OPCODE");
            boolean control=opcode>=8;
            if(opcode==0 && fragment<0)return stop("PARTIAL","MISSING_START");
            if(!control && opcode!=0 && fragment>=0)return stop("INVALID","INTERLEAVED_MESSAGE");
            int indicator=b[pos++]&127;
            if(control && (!fin || indicator>125))return stop("INVALID","CONTROL");
            int extended=indicator==126?2:indicator==127?8:0;
            if(b.length-pos<extended)return stop("PARTIAL","FRAME_LENGTH");
            long len=indicator;
            if(extended!=0){
                len=0;
                for(int i=0;i<extended;i++)len=(len<<8)|(b[pos++]&255);
                if(len<126 || extended==8 && len<=65535)return stop("INVALID","NON_CANONICAL_LENGTH");
            }
            int key=pos;
            if(mask)pos+=4;
            if(len>b.length-pos)return stop("PARTIAL","PAYLOAD_INCOMPLETE");
            if(opcode==8 && len==1)return stop("INVALID","CLOSE_LENGTH");
            byte[] data=new byte[(int)len];
            for(int i=0;i<data.length;i++)data[i]=(byte)(b[pos+i]^(mask?b[key+(i&3)]:0));
            if(opcode==8 && data.length>=2){
                int code=(data[0]&255)*256+(data[1]&255);
                if(code<1000 || code>=5000 || code>=1015 && code<3000 || code==1004||code==1005||code==1006)
                    return stop("INVALID","CLOSE_CODE");
                if(BinaryReader.text(Arrays.copyOfRange(data,2,data.length),UTF_8)==null)return stop("INVALID","CLOSE_UTF8");
            }
            int begin=fields.size();
            fields.add(new Field("WS_OPCODE",frame,1,name));
            fields.add(new Field("WS_FIN",frame,1,Boolean.toString(fin)));
            fields.add(new Field("WS_LENGTH",frame+1,1+extended,Long.toString(len)));
            var piece=new Field(mask?"WS_MASKED_PAYLOAD":"WS_PAYLOAD",pos,data.length,"");
            fields.add(piece);pos+=data.length;
            messages.add(new Message("WS_FRAME_"+name,"VALID",frame,pos-frame,fields.subList(begin,fields.size()),data));
            if(control){
                if(opcode==8){
                    if(fragment>=0)return stop("PARTIAL","CLOSED_DURING_MESSAGE");
                    if(pos<b.length)return stop("INVALID","DATA_AFTER_CLOSE");
                }
                continue;
            }
            if(opcode!=0){fragment=opcode;first=frame;}
            pieces.add(piece);joined.writeBytes(data);
            if(fin){
                byte[] body=joined.toByteArray();
                if(fragment==1&&BinaryReader.text(body,UTF_8)==null)return stop("INVALID","MESSAGE_UTF8");
                messages.add(new Message(fragment==1?"WS_MESSAGE_TEXT":"WS_MESSAGE_BINARY","VALID",
                        first,pos-first,pieces,body));
                pieces.clear();joined.reset();fragment=-1;
            }
        }
        return fragment<0?stop("VALID",""):stop("PARTIAL","MISSING_FIN");
    }
}
