package openthedoor.inspection.binary;

import java.io.*;
import java.util.*;
import java.math.BigDecimal;
import java.nio.charset.*;
import javax.xml.XMLConstants;
import javax.xml.parsers.*;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;
import com.google.gson.Strictness;
import com.google.gson.stream.*;
import openthedoor.discovery.decode.Decoder;
import static java.nio.charset.StandardCharsets.*;
import static openthedoor.inspection.binary.BinaryTools.*;

/** Probe results contain stable labels and spans. Private strings are never field values. */
final class Payloads {
    private static final int STRUCTURED_LIMIT=256*1024;
    private static final Set<String> METHODS=Set.of("GET","POST","PUT","OPTIONS","HEAD","DELETE","PATCH","TRACE","CONNECT");
    private Payloads(){}
    static Decode status(String fmt,String status,String issue){return new Decode(fmt,status,issue,List.of(),List.of());}
    static Decode decode(byte[] b,String hint){
        if(b.length==0)return status("UNKNOWN","INSUFFICIENT","EMPTY");
        if(hint.equals("TLS")||hint.equals("WSS")||hint.equals("HTTPS"))return status("TLS","RECOGNIZED","OPAQUE");
        if(hint.equals("AUTO")){
            if(b.length>=3 && b[0]>=20 && b[0]<=23 && b[1]==3 && (b[2]&255)<=3)
                return status("TLS","RECOGNIZED","OPAQUE");
            String prefix=new String(b,0,Math.min(16,b.length),ISO_8859_1);
            if(prefix.startsWith("HTTP/1.") || METHODS.stream().anyMatch(method->prefix.startsWith(method+" ")))
                return HttpMessages.decode(b);
            String signature=Compression.signature(b);
            if(!signature.equals("UNKNOWN"))return status(signature,"RECOGNIZED","SIGNATURE_ONLY");
            if(b.length>=2 && ((b[0]==-1&&b[1]==-2)||(b[0]==-2&&b[1]==-1)))return plain(b,"UTF16");
            int start=skip(b);
            if(start<b.length){
                switch(b[start]){
                    case '[','{' -> {return json(b);}
                    case '<' -> {return xml(b);}
                }
            }
            return plain(b,"AUTO");
        }
        return switch(hint){
            case "HTTP","HTTP1","HTTP/1.1" -> HttpMessages.decode(b);
            case "WS","WEBSOCKET","WEBSOCKET_CLIENT","WEBSOCKET_SERVER" -> WebSockets.decode(b,hint);
            case "DNS","DNS_TCP" -> dns(b,hint.equals("DNS_TCP"));
            case "JSON" -> json(b);
            case "XML" -> xml(b);
            case "TEXT","ASCII","UTF8","UTF_8","UTF16","UTF_16","UTF16LE","UTF_16LE","UTF16BE","UTF_16BE" -> plain(b,hint);
            default -> status("UNKNOWN","UNSUPPORTED","FORMAT");
        };
    }
    private static int bom(byte[] b){return b.length>=3&&b[0]==-17&&b[1]==-69&&b[2]==-65?3:0;}
    private static int skip(byte[] b){
        int i=bom(b);
        while(i<b.length && (b[i]==32 || b[i]==13 || b[i]==10 || b[i]==9))i++;
        return i;
    }
    private static Decode plain(byte[] b,String hint){
        Charset charset=switch(hint.replace("_","")){
            case "ASCII" -> US_ASCII;
            case "UTF16LE" -> UTF_16LE;
            case "UTF16BE" -> UTF_16BE;
            case "UTF16" -> UTF_16;
            default -> UTF_8;
        };
        String text=BinaryReader.text(b,charset);
        boolean auto=hint.equals("AUTO");
        if(text==null)return auto?status("UNKNOWN","UNKNOWN",""):status(charset.name(),"INVALID","ENCODING");
        if(auto && text.codePoints().anyMatch(c->Character.isISOControl(c)&&c!='\n'&&c!='\r'&&c!='\t'))
            return status("UNKNOWN","UNKNOWN","");
        if(charset==UTF_8 && text.chars().allMatch(c->c<128))charset=US_ASCII;
        String format=charset==US_ASCII?"ASCII":charset.name();
        return new Decode(format,"VALID","",List.of(new Field("TEXT",0,b.length,format)),List.of());
    }

    private static Decode dns(byte[] b,boolean tcp){
        var result=Decoder.dnsPayload(b,tcp);
        var fields=new ArrayList<Field>();
        String[] parts={"ID","FLAGS","QUESTIONS","ANSWERS","AUTHORITIES","ADDITIONAL"};
        int offset=tcp?2:0;
        for(int i=0;i<parts.length && offset+2*i+2<=b.length;i++){
            int at=offset+2*i;
            int value=(b[at]&255)*256+(b[at+1]&255);
            fields.add(new Field("DNS_"+parts[i],at,2,i==0?"":Integer.toString(value)));
        }
        if(result.status().equals("VALID")){
            int at=offset+12;
            int questions=(b[offset+4]&255)*256+(b[offset+5]&255);
            int answers=(b[offset+6]&255)*256+(b[offset+7]&255);
            for(int i=0;i<questions+answers;i++){
                int start=at;
                while(b[at]>0)at+=b[at]+1;
                at+=b[at]==0?1:2;
                fields.add(new Field("DNS_NAME",start,at-start,""));
                fields.add(new Field("DNS_TYPE",at,2,Integer.toString((b[at]&255)*256+(b[at+1]&255))));
                at+=4;
                if(i>=questions){
                    fields.add(new Field("DNS_TTL",at,4,""));
                    int size=(b[at+4]&255)*256+(b[at+5]&255);
                    at+=6;
                    fields.add(new Field("DNS_DATA",at,size,""));
                    at+=size;
                }
            }
        }
        return new Decode("DNS",result.status(),result.issue(),fields,List.of());
    }

    private static Decode xml(byte[] b){
        if(b.length>STRUCTURED_LIMIT)return status("XML","UNSUPPORTED","SIZE_LIMIT");
        String text=BinaryReader.text(b,UTF_8);
        if(text==null)return status("XML","INVALID","ENCODING");
        if(text.startsWith("\ufeff"))text=text.substring(1);
        try{
            var factory=SAXParserFactory.newDefaultNSInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING,true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities",false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities",false);
            factory.setXIncludeAware(false);
            var parser=factory.newSAXParser();
            parser.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD,"");
            parser.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA,"");
            parser.setProperty("jdk.xml.maxElementDepth",32);
            parser.setProperty("jdk.xml.elementAttributeLimit",128);
            parser.setProperty("jdk.xml.maxXMLNameLimit",256);
            var handler=new DefaultHandler(){
                int count;
                @Override public InputSource resolveEntity(String pub,String sys)throws SAXException{throw new SAXException();}
                @Override public void startElement(String uri,String local,String name,Attributes at)throws SAXException{
                    if(++count>8192)throw new SAXException();
                }
            };
            parser.parse(new InputSource(new StringReader(text)),handler);
            return new Decode("XML","VALID","",List.of(new Field("XML_DOCUMENT",0,b.length,
                    "ELEMENTS_"+handler.count)),List.of());
        }catch(SAXException | IOException | ParserConfigurationException ex){
            return status("XML","INVALID","XML_OR_LIMIT");
        }
    }

    private static Decode json(byte[] b){
        if(b.length>STRUCTURED_LIMIT)return status("JSON","UNSUPPORTED","SIZE_LIMIT");
        try{
            parse(b);
            // Recover byte ranges only after full grammar validation, never from UTF-16 indices.
            var fields=new ArrayList<Field>();
            for(int i=skip(b);i<b.length;){
                if(fields.size()>=MAX_PARTS)return new Decode("JSON","PARTIAL","FIELD_LIMIT",fields,List.of());
                int start=i;
                int c=b[i++];
                String name;
                switch(c){
                    case ' ',':',',','\n','\r','\t' -> {continue;}
                    case '{' -> name="OBJECT_START";
                    case '}' -> name="OBJECT_END";
                    case '[' -> name="ARRAY_START";
                    case ']' -> name="ARRAY_END";
                    case '"' -> {
                        while(i<b.length){
                            int value=b[i++];
                            if(value=='"')break;
                            if(value=='\\')i++;
                        }
                        int after=i;
                        while(after<b.length && b[after]<=32)after++;
                        name=after<b.length&&b[after]==':'?"KEY":"STRING";
                    }
                    default -> {
                        while(i<b.length && b[i]>32 && b[i]!=',' && b[i]!=']' && b[i]!='}')i++;
                        name=c=='n'?"NULL":c=='t'||c=='f'?"BOOLEAN":"NUMBER";
                    }
                }
                fields.add(new Field("JSON_"+name,start,i-start,""));
            }
            return new Decode("JSON","VALID","",fields,List.of());
        }catch(EOFException end){return status("JSON","PARTIAL","END_MISSING");}
        catch(IOException|IllegalStateException|IllegalArgumentException ex){return status("JSON","INVALID","JSON_OR_LIMIT");}
    }

    private static Object parse(byte[] b)throws IOException{
        var text=BinaryReader.text(b,UTF_8);
        if(text==null)throw new IOException();
        try(var in=new JsonReader(new StringReader(text))){
            in.setStrictness(Strictness.STRICT);
            in.setNestingLimit(32);
            Object result=value(in,new int[1]);
            if(in.peek()!=JsonToken.END_DOCUMENT)throw new IOException();
            return result;
        }
    }
    private static Object value(JsonReader in,int[] count)throws IOException{
        if(++count[0]>16384)throw new IOException();
        return switch(in.peek()){
            case BEGIN_OBJECT -> {
                in.beginObject();
                var map=new HashMap<String,Object>();
                while(in.hasNext()){
                    String key=in.nextName();
                    if(map.containsKey(key))throw new IOException();
                    map.put(key,value(in,count));
                }
                in.endObject();yield map;
            }
            case BEGIN_ARRAY -> {
                in.beginArray();
                var list=new ArrayList<>();
                while(in.hasNext())list.add(value(in,count));
                in.endArray();yield list;
            }
            case STRING -> in.nextString();
            case NUMBER -> {
                String literal=in.nextString();
                if(literal.length()>256)throw new IOException();
                var number=new BigDecimal(literal);
                if(number.scale()>10000||number.scale()<-10000)throw new IOException();
                yield number.stripTrailingZeros();
            }
            case BOOLEAN -> in.nextBoolean();
            case NULL -> {in.nextNull();yield null;}
            default -> throw new IOException();
        };
    }
    static String compareJson(byte[] a,byte[] b){
        if(a.length>STRUCTURED_LIMIT||b.length>STRUCTURED_LIMIT)return "UNAVAILABLE";
        if(!container(a)||!container(b))return "UNAVAILABLE";
        try{
            Object x=parse(a),y=parse(b);
            if(Objects.equals(x,y))return "EQUAL";
            return sameShape(x,y)?"VALUES_CHANGED":"STRUCTURE_CHANGED";
        }catch(IOException|IllegalStateException|IllegalArgumentException ex){return "UNAVAILABLE";}
    }
    private static boolean container(byte[] b){
        int i=skip(b);
        return i<b.length && (b[i]=='['||b[i]=='{');
    }
    private static boolean sameShape(Object a,Object b){
        if(a==null || b==null)return a==b;
        if(a instanceof Map<?,?> x && b instanceof Map<?,?> y){
            if(!x.keySet().equals(y.keySet()))return false;
            for(var k:x.keySet())if(!sameShape(x.get(k),y.get(k)))return false;
            return true;
        }
        if(a instanceof List<?> x && b instanceof List<?> y){
            if(x.size()!=y.size())return false;
            for(int i=0;i<x.size();i++)if(!sameShape(x.get(i),y.get(i)))return false;
            return true;
        }
        return a.getClass()==b.getClass();
    }
}
