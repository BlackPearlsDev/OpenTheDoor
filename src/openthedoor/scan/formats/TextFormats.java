package openthedoor.scan.formats;

import com.google.gson.Strictness;
import com.google.gson.stream.*;
import openthedoor.scan.Modules.Detection;

import javax.xml.stream.*;
import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.Locale;
import java.util.regex.Pattern;

import static java.nio.charset.StandardCharsets.*;

/** Text syntax inspection. Configuration values never go through a deserializer or variable resolver. */
final class TextFormats {
    private static final int WINDOW=1<<20;
    private static final Pattern HTML=Pattern.compile("(?is)^(?:<!doctype\\s+html\\s*>\\s*)?<html(?:\\s|>)");
    private static final Pattern SECTION=Pattern.compile("^\\[[^\\[\\]]{1,100}\\](?:\\s*[;#].*)?$");
    private static final Pattern PROPERTY=Pattern.compile("^[a-zA-Z0-9._-]{1,128}\\s*=");
    private static final Pattern KEY=Pattern.compile("^(?:-\\s+)?[a-zA-Z0-9._-]{1,128}:(?:\\s|$)");

    private TextFormats() {}

    static Detection inspect(Input in) {
        if(in.b.length==0) return in.result("UNSUPPORTED");
        Charset charset=UTF_8;
        int skip=0;
        if(in.magic(0,"\357\273\277")) skip=3;
        else if(in.magic(0,"\377\376")) { skip=2; charset=UTF_16LE; }
        else if(in.magic(0,"\376\377")) { skip=2; charset=UTF_16BE; }
        else if(in.b.length>=6) {
            if(in.b[1]==0 && in.b[3]==0 && in.b[5]==0) charset=UTF_16LE;
            else if(in.b[0]==0 && in.b[2]==0 && in.b[4]==0) charset=UTF_16BE;
        }
        int bytes=Math.min(WINDOW,in.b.length);
        boolean whole=in.size==bytes;
        CharBuffer buffer=CharBuffer.allocate(bytes-skip);
        CoderResult result=charset.newDecoder().decode(ByteBuffer.wrap(in.b,skip,bytes-skip),buffer,whole);
        if(result.isError()) return in.result("UNSUPPORTED");
        buffer.flip();
        for(int i=0;i<buffer.length();i++) {
            char ch=buffer.get(i);
            if(ch<32 && ch!='\n' && ch!='\r' && ch!='\t') return in.result("UNSUPPORTED");
        }
        String text=buffer.toString().stripLeading();
        if(text.isEmpty()) return in.result("UNSUPPORTED");
        in.mark("TEXT","OTHER");
        if(HTML.matcher(text).find()) {
            in.mark("HTML","RESOURCE");
            in.meta("html.root","html",-1,0);
            return in.result("PARTIAL");
        }
        if(text.startsWith("<") && text.length()>=2 &&
                (Character.isLetter(text.charAt(1)) || text.startsWith("<?") || text.startsWith("<!"))) {
            in.mark("XML","CONFIG");
            if(!whole) return in.issue("TEXT_LIMIT");
            return xml(in,text);
        }
        if(whole && (text.startsWith("{") || text.startsWith("["))) {
            try(JsonReader reader=new JsonReader(new StringReader(text))) {
                reader.setStrictness(Strictness.STRICT);
                reader.setNestingLimit(64);
                JsonToken root=reader.peek();
                reader.skipValue();
                if(reader.peek()==JsonToken.END_DOCUMENT) {
                    in.mark("JSON","CONFIG");
                    in.meta("json.root",root==JsonToken.BEGIN_ARRAY?"ARRAY":"OBJECT",-1,0);
                    return in.done();
                }
            } catch(IOException | IllegalStateException malformed) {
                // Initial [section] is also valid INI.
            }
        }
        int props=0,sections=0,keys=0;
        boolean yaml=false;
        var lines=text.lines().limit(512).iterator();
        while(lines.hasNext()) {
            Input.cancel();
            String line=lines.next().strip();
            if(line.length()>4096 || line.isBlank() || line.startsWith("#")) continue;
            if(SECTION.matcher(line).matches()) sections++;
            else if(PROPERTY.matcher(line).find()) props++;
            else if(KEY.matcher(line).find()) keys++;
            else if(line.equals("---")) yaml=true;
        }
        String path=in.path.toLowerCase(Locale.ROOT);
        if(sections>0 && props>0) in.mark("INI","CONFIG");
        else if(keys>0 && (keys>1 || yaml || path.endsWith(".yml") || path.endsWith(".yaml"))) in.mark("YAML","CONFIG");
        else if(props>0) in.mark("PROPERTIES","CONFIG");
        in.meta("text.charset",charset.name(),-1,0);
        if(!whole) return in.issue("TEXT_LIMIT");
        if(keys>0 || props>0) return in.result("PARTIAL");
        return in.result("RECOGNIZED");
    }

    private static Detection xml(Input in,String text) {
        XMLInputFactory factory=XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD,false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES,false);
        factory.setXMLResolver((p,s,b,n)->{throw new XMLStreamException("External resolution disabled");});
        try {
            XMLStreamReader reader=factory.createXMLStreamReader(new StringReader(text));
            try {
                String root=null;
                int depth=0,events=0;
                while(reader.hasNext()) {
                    Input.cancel();
                    int event=reader.next();
                    if(++events>32768) throw new Input.Bad("ROW_LIMIT");
                    if(event==XMLStreamConstants.DTD || event==XMLStreamConstants.ENTITY_REFERENCE)
                        throw new Input.Bad("UNSUPPORTED_XML");
                    if(event==XMLStreamConstants.END_ELEMENT) depth--;
                    if(event!=XMLStreamConstants.START_ELEMENT) continue;
                    if(++depth>64 || reader.getAttributeCount()>256) throw new Input.Bad("ROW_LIMIT");
                    String element=reader.getLocalName();
                    if(root==null) {
                        root=element;
                        if(root.equals("manifest")) in.mark("XML","MANIFEST");
                        if(root.equals("application") && reader.getNamespaceURI()!=null
                                && reader.getNamespaceURI().startsWith("http://ns.adobe.com/air/application/")) {
                            in.mark("AIR_XML","MANIFEST");
                            in.meta("air.schema",reader.getNamespaceURI(),-1,0);
                        }
                        in.meta("xml.root",root,-1,0);
                    }
                    if(root.equals("manifest") || root.equals("network-security-config")) {
                        for(int i=0;i<reader.getAttributeCount();i++)
                            if(Android.androidNamespace(reader.getAttributeNamespace(i)))
                                Android.attr(in,element,reader.getAttributeLocalName(i),reader.getAttributeValue(i),-1,0);
                        if(root.equals("network-security-config") && element.equals("domain")) {
                            in.meta("android.domain",reader.getElementText().strip(),-1,0);
                            depth--;
                        }
                    }
                }
            } finally { reader.close(); }
            return in.done();
        } catch(XMLStreamException invalid) {
            return in.issue("UNSUPPORTED_XML");
        }
    }
}
