package openthedoor.inspection.binary;

import java.io.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.*;
import org.junit.jupiter.api.*;
import openthedoor.discovery.decode.ExampleFrames;
import static java.nio.charset.StandardCharsets.*;
import static org.junit.jupiter.api.Assertions.*;
import static openthedoor.inspection.binary.BinaryTools.*;

@Timeout(45)
class BinaryToolsTest {
    private static byte[] utf(String s){return s.getBytes(UTF_8);}
    private static byte[] hex(String s){return HexFormat.of().parseHex(s);}
    private static List<Hit> search(String kind,String query,byte[] b){
        return compile(kind,query).find(b,500,()->false);
    }
    private static void spans(Decode decoded,int n){
        for(var f:decoded.fields())assertTrue(f.offset()>=0&&f.length()>=0&&f.offset()<=n-f.length(),f.toString());
        for(var m:decoded.messages()){
            assertTrue(m.offset()>=0&&m.length()>=0&&m.offset()<=n-m.length(),m.toString());
            for(var f:m.fields()){
                assertTrue(f.offset()>=m.offset()&&f.offset()+f.length()<=m.offset()+m.length());
            }
        }
    }

    @Test void integerFloatAndMinimalUnsignedVarints(){
        var v=read(hex("ffffffffffffffff"));
        assertEquals("-1",v.get("Int8"));
        assertEquals("255",v.get("UInt8"));
        assertEquals("-1",v.get("Int64 BE"));
        assertEquals("18446744073709551615",v.get("UInt64 LE"));
        assertEquals("1.0",read(hex("0000803f")).get("Float32 LE"));
        assertEquals("-2.5",read(hex("c004000000000000")).get("Float64 BE"));
        assertEquals("258",read(hex("0102")).get("Int16 BE"));
        assertEquals("513",read(hex("0102")).get("Int16 LE"));
        assertEquals("true",read(hex("0102")).get("Boolean"));
        assertEquals("00000001 00000010",read(hex("0102")).get("Bits"));
        assertEquals("300",read(hex("ac02")).get("VarInt"));
        assertEquals("18446744073709551615",read(hex("ffffffffffffffffff01")).get("VarInt"));
        for(String bad:List.of("80","8000","ffffffffffffffffff02","ffffffffffffffffffffff"))
            assertNull(read(hex(bad)).get("VarInt"));
        assertEquals("é",read(utf("é")).get("UTF-8"));
        assertEquals("é",read(hex("e900")).get("UTF-16LE"));
        assertNull(read(hex("c0af")).get("UTF-8"));
        assertTrue(read(new byte[0]).isEmpty());
        assertThrows(UnsupportedOperationException.class,()->v.put("test","no"));
    }

    @Test void explicitCopyRepresentations(){
        var data=hex("00ff7f");
        assertEquals("00 FF 7F",copy(data,"hex"));
        assertEquals("00FF7F",copy(data,"compact"));
        assertEquals("AP9/",copy(data,"base64"));
        assertEquals("new byte[] {0,-1,127}",copy(data,"array"));
        assertEquals("[0,255,127]",copy(data,"JSON"));
        assertEquals("café",copy(utf("café"),"text"));
        assertThrows(IllegalArgumentException.class,()->copy(data,"text"));
        assertThrows(IllegalArgumentException.class,()->read(new byte[MAX_BYTES+1]));
    }

    @Test void literalWildcardAndBoundedRegexUseOriginalByteOffsets(){
        var data=utf("aééé");
        var expected=List.of(new Hit(1,4),new Hit(3,4));
        assertEquals(expected,search("TEXT","éé",data));
        assertEquals(expected,search("HEX","C3 ?? C3 A9",data));
        assertEquals(expected,search("BASE64",copy(utf("éé"),"base64"),data));
        assertEquals(expected,search("BITS","11000011 10101001 11000011 10101001",data));
        assertEquals(expected,search("REGEX","\\xC3.\\xC3\\xA9",data));
        assertEquals(List.of(new Hit(1,2)),search("REGEX","[A-Z]{2,3}",utf("zHG!")));
        assertEquals(List.of(new Hit(0,3),new Hit(1,2)),search("REGEX","[A-Z]{2,3}",utf("ABC")));
        assertEquals(2,compile("REGEX","[A-Z]{2,3}").overlap());
        assertEquals(2,compile("REGEX","a{0,2}b").overlap());
        var boundary=new byte[32768];
        System.arraycopy(utf("ABC"),0,boundary,16383,3);
        assertEquals(List.of(new Hit(16383,3)),search("REGEX","ABC",boundary));
        assertEquals(List.of(new Hit(1,129)),search("HEX","AA"+"??".repeat(127)+"BB",hex("00aa"+"11".repeat(127)+"bb")));
        for(String pattern:List.of(".*","[z-a]","a?","(a+)+","a{2,}","^ab","\\b","a|","[]","a{999}","a{01}","a{02,03}","a{0,03}"))
            assertThrows(IllegalArgumentException.class,()->compile("REGEX",pattern),pattern);
        assertThrows(IllegalArgumentException.class,()->compile("HEX","?? 0?"));
        assertThrows(IllegalArgumentException.class,()->compile("BITS","101"));
        assertThrows(IllegalArgumentException.class,()->compile("BASE64","bad!"));
    }

    @Test void searchIsCancellableAndBounded(){
        for(String kind:List.of("TEXT","HEX","REGEX")){
            var q=compile(kind,kind.equals("HEX")?"11 ?? 44":"test");
            var calls=new AtomicInteger();
            assertThrows(CancellationException.class,()->q.find(new byte[MAX_BYTES],50,()->calls.incrementAndGet()>=4));
        }
        assertEquals(4,compile("HEX","00").find(new byte[5000],4,()->false).size());
        assertThrows(IllegalArgumentException.class,()->compile("TEXT","X").find(new byte[1024],999999,()->false));
    }

    @Test void numericSearchRespectsWidthsAndOrder(){
        assertEquals(List.of(new Hit(0,4)),search("INT32_LE","-2",hex("feffffff")));
        assertEquals(List.of(new Hit(0,8)),search("UINT64_BE","18446744073709551615",hex("ffffffffffffffff")));
        assertEquals(List.of(new Hit(1,2)),search("UINT16_BE","258",hex("00010203")));
        assertEquals(List.of(new Hit(0,4)),search("FLOAT32_LE","1.0",hex("0000803f")));
        assertThrows(IllegalArgumentException.class,()->compile("UINT16_LE","-1"));
        assertThrows(IllegalArgumentException.class,()->compile("INT8","128"));
        assertThrows(IllegalArgumentException.class,()->compile("INT8","-129"));
    }

    @Test void editDistanceAndBounds(){
        var d=compare(utf("abcdef"),utf("abcdXef"),true);
        assertEquals(6,d.identical());
        assertEquals(1,d.inserted());
        assertEquals(0,d.modified());
        assertEquals(new Change("INSERTED",4,4,0,1),d.changes().get(1));
        assertEquals(1,compare(utf("abcdXef"),utf("abcdef"),true).deleted());
        assertEquals(2,compare(utf("abcdef"),utf("abcdXef"),false).modified());
        assertEquals(1,compare(utf("abc"),utf("axc"),true).modified());
        assertEquals(0,compare(new byte[0],new byte[0],true).identical());
        assertEquals("POSITION_LIMIT",compare(new byte[3000],utf("a".repeat(3000)),true).mode());
        byte[] left=new byte[12000],right=new byte[12000];
        for(int i=1;i<left.length;i+=2)left[i]=1;
        var bounded=compare(left,right,false);
        assertEquals(4096,bounded.changes().size());assertEquals(6000,bounded.modified());
        assertTrue(bounded.report().contains("Only the first"));
    }

    @Test void comparisonsReconstructBothInputsWithoutLosingOffsets(){
        var random=new Random(710);
        for(int i=0;i<512;i++){
            byte[] a=new byte[random.nextInt(64)],b=new byte[random.nextInt(64)];
            random.nextBytes(a);random.nextBytes(b);
            var result=compare(a,b,true);
            int x=0,y=0;
            for(var edit:result.changes()){
                assertEquals(x,edit.left());assertEquals(y,edit.right());
                if(edit.kind().equals("EQUAL"))assertTrue(Arrays.equals(a,x,x+edit.leftLength(),b,y,y+edit.rightLength()));
                x+=edit.leftLength();y+=edit.rightLength();
            }
            assertEquals(a.length,x);assertEquals(b.length,y);
            assertEquals(x,result.identical()+result.modified()+result.deleted());
            assertEquals(y,result.identical()+result.modified()+result.inserted());
        }
    }

    @Test void jsonStructureAndExactOriginalBytePositions(){
        var a=utf("{\"é\":42, \"privateKey\":[\"secret\",true]}");
        var b=utf("{\"privateKey\":[\"secret\",true], \"é\":42.0}");
        var result=decode(a,"auto");
        assertEquals("VALID",result.status());spans(result,a.length);
        assertEquals(6,result.fields().stream().filter(f->f.name().equals("JSON_NUMBER")).findFirst().orElseThrow().offset());
        assertEquals("EQUAL",compare(a,b,true).json());
        var changed=compare(a,utf("{\"é\":43, \"privateKey\":[\"secret\",false]}"),true);
        assertEquals("VALUES_CHANGED",changed.json());
        assertEquals("STRUCTURE_CHANGED",compare(a,utf("{\"é\":42}"),true).json());
        assertFalse(changed.report().contains("privateKey"));assertFalse(changed.report().contains("secret"));
        assertFalse(result.toString().contains("privateKey"));assertFalse(result.toString().contains("secret"));
        for(String invalid:List.of("{\"a\":1,\"a\":2}","[1,]","[NaN]","{'x':1}","{} {}","[".repeat(70)+"]".repeat(70)))
            assertNotEquals("VALID",decode(utf(invalid),"JSON").status(),invalid);
    }

    @Test void secureXmlAndText(){
        assertEquals("VALID",decode(utf("<a><b>42</b></a>"),"AUTO").status());
        for(String bad:List.of("<a>".repeat(42)+"</a>".repeat(42),"<a></b>",
                "<!DOCTYPE a [<!ENTITY x SYSTEM 'urn:test:external'>]><a>&x;</a>",
                "<!DOCTYPE a [<!ENTITY x 'test'>]><a>&x;</a>"))
            assertNotEquals("VALID",decode(utf(bad),"XML").status());
        assertEquals("ASCII",decode(utf("abc"),"AUTO").format());
        assertEquals("UTF-8",decode(utf("é"),"AUTO").format());
        assertEquals("UTF-16",decode(hex("fffe4100"),"AUTO").format());
        assertEquals("VALID",decode(hex("4100"),"UTF-16LE").status());
        assertEquals("INVALID",decode(hex("d800"),"UTF-16BE").status());
        assertEquals("UNKNOWN",decode(hex("ff23ea00"),"AUTO").format());
        assertEquals("OPAQUE",decode(utf("not plain"),"WSS").issue());
        assertEquals("OPAQUE",decode(hex("1703030003ffff00"),"AUTO").issue());
    }

    @Test void dnsBodyReusesDiscoveryGrammar(){
        for(int i=0;i<2;i++){
            var frame=ExampleFrames.ethernet()[i];
            var data=Arrays.copyOfRange(frame,42,frame.length);
            var result=decode(data,"DNS");assertEquals("VALID",result.status());spans(result,data.length);
            assertEquals(i==1,result.fields().stream().anyMatch(f->f.name().equals("DNS_TTL")));
            var tcp=new ByteArrayOutputStream();tcp.write(0);tcp.write(data.length);tcp.writeBytes(data);
            assertEquals("VALID",decode(tcp.toByteArray(),"DNS_TCP").status());
        }
    }

    @Test void httpPipeliningContentLengthChunkedAndPrivateHeaders(){
        String head="POST /secret HTTP/1.1\r\nHost: test.example\r\nCookie: PRIVATE\r\nContent-Length: 3\r\n\r\n";
        var data=utf(head+"abcGET / HTTP/1.1\r\nHost: test.example\r\n\r\n");
        var result=decode(data,"AUTO");
        assertEquals("VALID",result.status());assertEquals(2,result.messages().size());spans(result,data.length);
        assertEquals(head.length()+3,result.messages().get(1).offset());
        assertArrayEquals(utf("abc"),result.messages().getFirst().body());
        assertFalse(result.toString().contains("PRIVATE")||result.toString().contains("secret"));
        var shortBody=decode(utf(head+"ab"),"HTTP");
        assertEquals("PARTIAL",shortBody.status());assertEquals(0,shortBody.messages().getFirst().body().length);
        String chunked="HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n2\r\nab\r\n3\r\ncde\r\n0\r\nTest: end\r\n\r\n";
        var chunks=decode(utf(chunked+"HTTP/1.1 204 No Content\r\n\r\n"),"AUTO");
        assertEquals("VALID",chunks.status());assertEquals(2,chunks.messages().size());
        assertArrayEquals(utf("abcde"),chunks.messages().getFirst().body());
        assertEquals("PARTIAL",decode(utf(chunked.substring(0,chunked.length()-1)),"HTTP").status());
        assertEquals("PARTIAL",decode(utf("HTTP/1.1 200 OK\r\n\r\nunknown"),"HTTP").status());
        for(String bad:List.of("Content-Length: 1\r\nContent-Length: 2","Content-Length: -1",
                "Transfer-Encoding: chunked\r\nContent-Length: 0","Bad Header: x"," leading"))
            assertEquals("INVALID",decode(utf("POST / HTTP/1.1\r\nHost: a\r\n"+bad+"\r\n\r\n"),"HTTP").status());
    }

    @Test void webSocketFragmentsControlAndMaskedPayload(){
        var data=hex("0101688901008001698a0100880203e8");
        var result=decode(data,"WEBSOCKET_SERVER");
        assertEquals("VALID",result.status());spans(result,data.length);
        assertEquals(6,result.messages().size());
        Message joined=result.messages().get(3);
        assertEquals("WS_MESSAGE_TEXT",joined.kind());assertArrayEquals(utf("hi"),joined.body());
        assertEquals(2,joined.fields().size());assertEquals(8,joined.fields().get(1).offset());
        joined.body()[0]='z';assertArrayEquals(utf("hi"),joined.body());
        var masked=decode(hex("8282010203046060"),"WEBSOCKET_CLIENT");
        assertEquals("VALID",masked.status());assertArrayEquals(utf("ab"),masked.messages().getLast().body());
        assertEquals("PARTIAL",decode(hex("010141"),"WS").status());
        assertEquals("PARTIAL",decode(hex("8000"),"WS").status());
        assertEquals("UNSUPPORTED",decode(hex("c10141"),"WS").status());
        for(String bad:List.of("8101ff","81016101810000000000","0900","8801ff","887e007e","817e0001ff","0101418200","88008100"))
            assertEquals("INVALID",decode(hex(bad),"WS").status(),bad);
    }

    private static byte[] zip(byte[] plain,String kind)throws IOException{
        var output=new ByteArrayOutputStream();
        var deflater=new Deflater(6,kind.equals("DEFLATE"));
        try(var stream=kind.equals("GZIP")?new GZIPOutputStream(output):new DeflaterOutputStream(output,deflater)){
            stream.write(plain);
        }finally{deflater.end();}
        return output.toByteArray();
    }
    @Test void gzipZlibAndExplicitDeflateOnly()throws Exception{
        byte[] plain=utf("example compressed text 0123456789");
        for(String kind:List.of("GZIP","ZLIB","DEFLATE")){
            byte[] input=zip(plain,kind);
            var result=inflate(input,kind.equals("DEFLATE")?kind:"AUTO",0,()->false);
            assertEquals("VALID",result.status());assertArrayEquals(plain,result.bytes());
            result.bytes()[0]=0;assertArrayEquals(plain,result.bytes());
            assertEquals("PARTIAL",inflate(Arrays.copyOf(input,input.length-1),kind,0,()->false).status());
            assertEquals("TRAILING_DATA",inflate(Arrays.copyOf(input,input.length+1),kind,0,()->false).issue());
            if(!kind.equals("DEFLATE")){
                input[input.length-1]^=1;
                assertEquals("INVALID",inflate(input,kind,0,()->false).status());
            }
        }
        assertEquals("UNKNOWN",inflate(plain,"AUTO",0,()->false).status());
        for(String codec:List.of("LZ4","ZSTANDARD","BROTLI"))
            assertEquals("UNSUPPORTED",inflate(plain,codec,0,()->false).status());
    }

    @Test void decompressionLimitsReturnNoPartialOutput()throws Exception{
        byte[] bomb=zip(new byte[MAX_BYTES*2],"GZIP");
        var blocked=inflate(bomb,"GZIP",0,()->false);
        assertEquals("RATIO_LIMIT",blocked.issue());assertEquals(0,blocked.bytes().length);
        assertEquals("DEPTH_LIMIT",inflate(bomb,"AUTO",2,()->false).issue());
        assertThrows(CancellationException.class,()->inflate(bomb,"AUTO",0,()->true));
        byte[] large=new byte[MAX_BYTES+20000];new Random(7).nextBytes(large);
        for(int i=0;i<large.length;i+=2)large[i]=0;
        var limited=inflate(zip(large,"ZLIB"),"AUTO",0,()->false);
        assertEquals("OUTPUT_LIMIT",limited.issue());assertEquals(0,limited.bytes().length);
        var calls=new AtomicInteger();
        assertThrows(CancellationException.class,()->inflate(bomb,"GZIP",0,()->calls.incrementAndGet()==2));
    }

    @Test void framingNeverConfirmsAnApplicationProtocol(){
        for(String kind:List.of("U16_BE","U16_LE","U32_BE","U32_LE","VARINT")){
            int n=kind.startsWith("U16")?2:kind.startsWith("U32")?4:1;
            var input=new byte[2*(n+1)];
            for(int i=0;i<2;i++){
                input[i*(n+1)+(kind.endsWith("BE")?n-1:0)]=1;
                input[i*(n+1)+n]=65;
            }
            var frames=frame(input,kind,0,"");
            assertEquals("HYPOTHESIS",frames.status());
            assertEquals(List.of(new Hit(n,1),new Hit(2*n+1,1)),frames.parts());
            assertEquals("INSUFFICIENT",frame(Arrays.copyOf(input,n+1),kind,0,"").status());
            assertEquals("PARTIAL",frame(Arrays.copyOf(input,input.length-1),kind,0,"").status());
        }
        assertEquals("INVALID",frame(hex("8000"),"VARINT",0,"").status());
        assertEquals("LIMIT",frame(hex("ffffffff"),"U32_LE",0,"").status());
        assertEquals("HYPOTHESIS",frame(utf("abcd"),"FIXED",2,"").status());
        assertEquals(List.of(new Hit(0,1),new Hit(3,1)),frame(utf("a\r\nb\r\n"),"DELIMITER",0,"0d 0a").parts());
        assertThrows(IllegalArgumentException.class,()->frame(new byte[5],"FIXED",0,""));
    }

    @Test void multiMessageStatisticsRemainDescriptive(){
        var a=analyze(List.of(utf("ab1cd"),utf("ab2cd"),utf("ab3cd")));
        assertEquals(2,a.prefix());assertEquals(2,a.suffix());
        assertEquals(List.of(new Hit(2,1)),a.variables());
        assertEquals(List.of(new Hit(0,2),new Hit(3,2)),a.constants());
        assertEquals(1,a.printable());assertEquals(Map.of(5,3),a.sizes());
        assertTrue(a.hints().contains("SAME_LENGTH"));
        assertEquals(0,analyze(List.of(new byte[512])).entropy());
        assertEquals(1,analyze(List.of(hex("00010001"))).entropy());
        assertTrue(analyze(List.of(utf("ab\ncd\n"))).hints().contains("POSSIBLE_LINES"));
        assertTrue(analyze(List.of(utf("x"))).constants().isEmpty());
    }

    @Test void untrustedMutationsStayBoundedWithoutChangingBytes(){
        var random=new Random(7);
        String[] formats={"HTTP","WEBSOCKET","DNS","DNS_TCP","JSON","AUTO","XML"};
        for(int i=0;i<4096;i++){
            var data=new byte[random.nextInt(512)];
            random.nextBytes(data);
            var original=data.clone();
            var value=decode(data,formats[i%formats.length]);spans(value,data.length);
            if(i%4==0)inflate(data,"DEFLATE",0,()->false);
            assertArrayEquals(original,data);
        }
    }
}
