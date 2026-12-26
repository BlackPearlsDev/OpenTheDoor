package openthedoor.inspection.binary;

import java.io.ByteArrayOutputStream;
import java.util.*;
import java.util.regex.Pattern;
import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static openthedoor.inspection.binary.BinaryTools.*;

/** HTTP/1.x boundaries from an explicitly delimited body, in one contiguous direction. */
final class HttpMessages {
    private static final Pattern NAME=Pattern.compile("[!#$%&'*+.^_|~0-9A-Za-z\\x60-]+");
    private static final Pattern REQUEST=Pattern.compile("[A-Z]{1,32} [!-~]+ HTTP/1\\.[01]");
    private static final Pattern RESPONSE=Pattern.compile("HTTP/1\\.[01] [1-5][0-9]{2}(?: [\\x20-\\x7e]*)?");
    private static final Set<String> METHODS=Set.of("GET","HEAD","PUT","POST","DELETE","PATCH","OPTIONS","CONNECT","TRACE");
    private final byte[] b;
    private final List<Field> fields=new ArrayList<>();
    private final List<Message> messages=new ArrayList<>();
    private int pos;
    private static final class Stop extends RuntimeException {
        final String state;
        Stop(String state,String issue){super(issue,null,false,false);this.state=state;}
    }
    private static Stop shortRead(String code){return new Stop("PARTIAL",code);}
    private static Stop invalid(String code){return new Stop("INVALID",code);}
    private static Stop unsupported(String code){return new Stop("UNSUPPORTED",code);}
    private HttpMessages(byte[] data){b=data;}
    static Decode decode(byte[] data){return new HttpMessages(data).read();}
    private Decode read(){
        String previous="";
        while(pos<b.length){
            if(messages.size()>=256)return new Decode("HTTP","PARTIAL","MESSAGE_LIMIT",fields,messages);
            int start=pos,first=fields.size();
            boolean response=startsResponse();
            String kind=response?"HTTP_RESPONSE":"HTTP_REQUEST";
            try{
                if(!previous.isEmpty()&&!kind.equals(previous))throw invalid("MIXED_DIRECTIONS");
                previous=kind;
                String line=line(8192);
                if(line.startsWith("HTTP/2")||line.startsWith("PRI * HTTP/2"))throw unsupported("HTTP_VERSION");
                boolean noBody=false,forbidden=false,upgrade=false;
                if(response){
                    if(!RESPONSE.matcher(line).matches())throw invalid("STATUS_LINE");
                    int code=Integer.parseInt(line.substring(9,12));
                    field("HTTP_STATUS",start,pos-start-2,Integer.toString(code));
                    forbidden=code<200||code==204;
                    noBody=forbidden||code==304;
                    upgrade=code==101;
                }else{
                    if(!REQUEST.matcher(line).matches())throw invalid("REQUEST_LINE");
                    String method=line.substring(0,line.indexOf(' '));
                    field("HTTP_REQUEST",start,pos-start-2,METHODS.contains(method)?method:"OTHER");
                }
                boolean old=line.startsWith("HTTP/1.0")||line.endsWith(" HTTP/1.0");
                long length=-1;
                boolean chunked=false,host=false;
                for(int h=0;;h++){
                    if(h>128 || pos-start>65536)throw unsupported("HEADER_LIMIT");
                    int at=pos;
                    String entry=line(8192);
                    if(entry.isEmpty())break;
                    String name=header(entry);
                    String value=entry.substring(name.length()+1).strip();
                    String label="HTTP_HEADER",safe="";
                    switch(name){
                        case "content-length" -> {
                            if(length>=0 || !value.matches("[0-9]{1,18}"))throw invalid("CONTENT_LENGTH");
                            length=Long.parseLong(value);label="HTTP_CONTENT_LENGTH";safe=Long.toString(length);
                        }
                        case "transfer-encoding" -> {
                            if(chunked||old)throw invalid("TRANSFER_ENCODING");
                            if(!value.equalsIgnoreCase("chunked"))throw unsupported("TRANSFER_ENCODING");
                            chunked=true;label="HTTP_CHUNKED";
                        }
                        case "host" -> {
                            if(host||value.isEmpty())throw invalid("HOST");
                            host=true;label="HTTP_HOST";
                        }
                        case "content-type" -> label="HTTP_CONTENT_TYPE";
                        case "upgrade" -> label="HTTP_UPGRADE";
                        default -> { /* no custom names, cookie or authorization values returned */ }
                    }
                    field(label,at,entry.length(),safe);
                }
                if(!response&&!old&&!host)throw invalid("MISSING_HOST");
                if(length>=0 && chunked)throw invalid("AMBIGUOUS_LENGTH");
                if(forbidden && (chunked || length>=0))throw invalid("BODY_FORBIDDEN");
                byte[] body;
                if(noBody)body=new byte[0];
                else if(chunked)body=chunks();
                else {
                    if(response && length<0)throw shortRead("CLOSE_OR_REQUEST_CONTEXT");
                    int n=length<0?0:requireBody(length);
                    field("HTTP_BODY",pos,n,"");
                    body=Arrays.copyOfRange(b,pos,pos+n);pos+=n;
                }
                messages.add(new Message(kind,"VALID",start,pos-start,fields.subList(first,fields.size()),body));
                if(upgrade && pos<b.length)return new Decode("HTTP","PARTIAL","UPGRADED_PROTOCOL",fields,messages);
            }catch(Stop stop){
                messages.add(new Message(kind,stop.state,start,b.length-start,fields.subList(first,fields.size()),new byte[0]));
                return new Decode("HTTP",stop.state,stop.getMessage(),fields,messages);
            }
        }
        return new Decode("HTTP","VALID","",fields,messages);
    }
    private boolean startsResponse(){
        return new String(b,pos,Math.min(5,b.length-pos),ISO_8859_1).equals("HTTP/");
    }
    private void field(String name,int at,int len,String value){
        if(fields.size()>=MAX_PARTS)throw unsupported("FIELD_LIMIT");
        fields.add(new Field(name,at,len,value));
    }
    private String header(String s){
        int colon=s.indexOf(':');
        if(colon<1 || !NAME.matcher(s.substring(0,colon)).matches())throw invalid("HEADER_NAME");
        return s.substring(0,colon).toLowerCase(Locale.ROOT);
    }
    private String line(int max){
        int start=pos;
        while(pos<b.length){
            int c=b[pos++]&255;
            if(c==13){
                if(pos>=b.length)throw shortRead("MISSING_LF");
                if(b[pos++]!=10)throw invalid("CRLF");
                return new String(b,start,pos-start-2,ISO_8859_1);
            }
            if(c<32&&c!=9||c==127)throw invalid("CONTROL_BYTE");
            if(pos-start>max)throw unsupported("LINE_LIMIT");
        }
        throw shortRead("LINE_INCOMPLETE");
    }
    private int requireBody(long length){
        if(length>b.length-pos)throw shortRead("BODY_INCOMPLETE");
        return (int)length;
    }
    private byte[] chunks(){
        var out=new ByteArrayOutputStream();
        while(true){
            int at=pos;
            String value=line(1024);
            if(value.contains(";"))throw unsupported("CHUNK_EXTENSION");
            if(!value.matches("[0-9A-Fa-f]{1,15}"))throw invalid("CHUNK_SIZE");
            long declared=Long.parseLong(value,16);
            field("HTTP_CHUNK_SIZE",at,value.length(),Long.toString(declared));
            if(declared==0)break;
            int n=requireBody(declared);
            field("HTTP_CHUNK",pos,n,"");
            out.write(b,pos,n);pos+=n;
            if(pos>b.length-2)throw shortRead("CHUNK_END");
            if(b[pos++]!=13||b[pos++]!=10)throw invalid("CHUNK_END");
        }
        for(int i=0;;i++){
            int at=pos;
            String entry=line(8192);
            if(entry.isEmpty())break;
            if(i==32)throw unsupported("TRAILERS_LIMIT");
            if(Set.of("content-length","transfer-encoding","host").contains(header(entry)))throw invalid("TRAILER");
            field("HTTP_TRAILER",at,entry.length(),"");
        }
        return out.toByteArray();
    }
}
