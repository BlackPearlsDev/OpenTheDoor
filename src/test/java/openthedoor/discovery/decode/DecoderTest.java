package openthedoor.discovery.decode;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLContext;
import org.junit.jupiter.api.Test;

import static openthedoor.discovery.decode.Decoder.*;
import static org.junit.jupiter.api.Assertions.*;

final class DecoderTest {
    private static byte[] hex(String s){return HexFormat.of().parseHex(s.replace(" ",""));}
    private static byte[] ascii(String s){return s.getBytes(StandardCharsets.US_ASCII);}
    private static byte[] concat(byte[]... parts){
        int total=0;
        for(var part:parts)total+=part.length;
        var b=ByteBuffer.allocate(total);
        for(var part:parts)b.put(part);
        return b.array();
    }
    private static byte[] ip4Frame(int protocol,byte[] segment){
        return ByteBuffer.allocate(20+segment.length)
                .putShort((short)0x4500).putShort((short)(20+segment.length)).putInt(0)
                .put((byte)64).put((byte)protocol).putShort((short)0)
                .putInt(0xc0000201).putInt(0xc6336402).put(segment).array();
    }
    private static byte[] ip6Frame(int next,byte[] segment){
        return ByteBuffer.allocate(40+segment.length)
                .putInt(0x60000000).putShort((short)segment.length).put((byte)next).put((byte)64)
                .put(hex("20010db8000000000000000000000001")).put(hex("00000000000000000000000000000001"))
                .put(segment).array();
    }
    private static byte[] udp(byte[] message){
        return ByteBuffer.allocate(8+message.length).putInt(0x0035c001)
                .putShort((short)(8+message.length)).putShort((short)0).put(message).array();
    }
    private static byte[] tcp(int port,byte[] message){
        var b=ByteBuffer.allocate(20+message.length).putShort((short)50000).putShort((short)port)
                .putLong(0).putShort((short)0x5018).putShort((short)1024).putInt(0).put(message);
        return ip4Frame(6,b.array());
    }
    private static Decoded raw(byte[] a){return decode(101,a,a.length);}

    @Test void demonstrationContainsRealisticRequestResponsePairs(){
        var stream=ExampleFrames.ethernet();
        assertEquals(10,stream.length);
        for(var frame:stream){
            var d=decode(1,frame,frame.length);
            assertEquals("VALID",d.status(),d.toString());
            assertEquals("IPv4",d.network());
            assertEquals(0xffff,sum(frame,14,34,0));
            int bytes=u16(frame,16)-20;
            assertEquals(0xffff,sum(frame,26,34+bytes,(frame[23]&255)+bytes));
        }
        var q=decode(1,stream[0],stream[0].length).dns().getFirst();
        var r=decode(1,stream[1],stream[1].length).dns().getLast();
        var request=decode(1,stream[5],stream[5].length);
        assertFalse(q.response());assertTrue(r.response());
        assertEquals(q.id(),r.id());assertEquals("api.game.example",q.name());assertEquals(120,r.ttl());
        assertEquals(q.name(),request.host());
        assertEquals(r.value(),request.destination());assertEquals("HTTP",request.application());
        assertEquals(80,request.destinationPort());assertEquals(24,request.flags());
        assertEquals(17,decode(1,stream[7],stream[7].length).flags());
        stream[0][0]=42;
        assertNotEquals(42,ExampleFrames.ethernet()[0][0]);
    }

    private static int sum(byte[] frame,int start,int end,int check){
        // Independent, byte-at-a-time Internet checksum over the demonstration.
        for(int i=start;i<end;i++)check+=(frame[i]&255)<<((i-start)%2==0?8:0);
        return (check&65535)+(check>>>16);
    }

    @Test void ethernetVlanLoopbackRawAndCooked(){
        var frame=ExampleFrames.ethernet()[5];
        var payload=Arrays.copyOfRange(frame,14,frame.length);
        var tagged=concat(Arrays.copyOfRange(frame,0,12),hex("88a8 f123 8100 0007 0800"),payload);
        assertEquals("291,7",vlan(1,tagged));
        var packet=decode(1,frame,frame.length);
        assertEquals(packet,decode(1,tagged,tagged.length));
        assertEquals(packet,raw(payload));
        assertEquals(packet,decode(228,payload,payload.length));
        for(var type:new int[]{0,108,113,276}){
            byte[] header=switch(type){
                case 0 -> hex("02000000");
                case 108 -> hex("00000002");
                case 113 -> concat(new byte[14],hex("0800"));
                default -> concat(hex("0800"),new byte[18]);
            };
            var wrapped=concat(header,payload);
            assertEquals(packet,decode(type,wrapped,wrapped.length));
        }
        var big=concat(hex("00000002"),payload);
        assertEquals(packet,decode(0,big,big.length));
        var deep=concat(new byte[12],hex("81000007810000078100000781000007810000070800"),payload);
        assertEquals("VLAN_LIMIT",decode(1,deep,deep.length).issue());
        assertEquals("UNSUPPORTED",decode(999,frame,frame.length).status());
    }

    @Test void addressResolutionAndControlMessages(){
        var frame=hex("ffffffffffff0200000000010806 0001080006040001 020000000001 c0000201 000000000000 c0000202");
        var d=decode(1,frame,frame.length);
        assertEquals("ARP",d.network());assertEquals("192.0.2.1",d.source());assertEquals("192.0.2.2",d.destination());
        assertEquals(-1,d.sourcePort());assertEquals(-1,d.destinationPort());
        assertEquals("ICMP",raw(ip4Frame(1,hex("0800000000010001"))).transport());
        var icmp6=ip6Frame(58,hex("8000000000010001"));
        d=decode(229,icmp6,icmp6.length);
        assertEquals("IPv6",d.network());assertEquals("2001:db8::1",d.source());assertEquals("::1",d.destination());
        assertEquals("ICMPv6",d.transport());assertEquals("VALID",d.status());
        assertEquals("::",ip6(new byte[16],0));
        assertEquals("2001:db8:0:1::1:2",ip6(hex("20010db8000000010000000000010002"),0));
        assertEquals("2001:db8::",ip6(hex("20010db8000000000000000000000000"),0));
        byte[] loop=concat(hex("18000000"),icmp6);
        assertEquals(d,decode(0,loop,loop.length));
    }

    @Test void fragmentsAndExtensionBoundsNeverInventHigherLayers(){
        var query=Arrays.copyOfRange(ExampleFrames.ethernet()[0],42,ExampleFrames.ethernet()[0].length);
        var frame=ip4Frame(17,udp(query));
        for(int flags:new int[]{0x2000,1,0x1fff}){
            ByteBuffer.wrap(frame).putShort(6,(short)flags);
            var d=raw(frame);
            assertEquals("IP_FRAGMENT",d.issue());assertTrue(d.dns().isEmpty());assertEquals(-1,d.sourcePort());
        }
        byte[] fragment=hex("1100000100000001");
        assertEquals("IP_FRAGMENT",raw(ip6Frame(44,concat(fragment,udp(query)))).issue());
        fragment[3]=0; // Atomic IPv6 fragment, all transport bytes are available.
        var ext=concat(hex("3c00000000000000 2c00000000000000"),fragment,udp(query));
        assertEquals("DNS",raw(ip6Frame(0,ext)).application());
        ext[1]=(byte)255;
        assertEquals("IPV6_EXT_LENGTH",raw(ip6Frame(0,ext)).issue());
        var chain=new byte[9*8];
        for(int i=0;i<chain.length;i+=8)chain[i]=60;
        assertEquals("IPV6_EXT_LIMIT",raw(ip6Frame(60,chain)).issue());
        assertEquals("IPV6_HOP_ORDER",raw(ip6Frame(60,new byte[16])).issue());
        assertEquals("UNSUPPORTED",raw(ip6Frame(50,new byte[16])).status());
        var shortUdp=udp(query);shortUdp[5]=7;
        assertEquals("UDP_LENGTH",raw(ip4Frame(17,shortUdp)).issue());
        var shortTcp=tcp(80,ascii("GET / HTTP/1.1\r\n\r\n"));
        shortTcp[32]=0x20;
        assertEquals("TCP_OFFSET",raw(shortTcp).issue());
        var truncated=Arrays.copyOf(shortTcp,31);
        assertEquals("PARTIAL",decode(101,truncated,shortTcp.length).status());
        assertEquals("INSUFFICIENT",raw(new byte[]{0x45}).status());
        assertEquals("INVALID",decode(101,frame,frame.length-1).status());
    }

    @Test void compressedCnameIpv4Ipv6AndNoGlueAssociation(){
        byte[] qname=ascii("\3api\4game\7example\0");
        byte[] answer=concat(hex("123481800001000300000001"),qname,hex("00010001"),
                hex("c00c000500010000012c0007"),ascii("\4edge"),hex("c010"),
                hex("c02e000100010000003c0004 c633642a"),
                hex("c02e001c00010000001e0010 20010db8000000000000000000000042"),
                hex("c02e00010001000000200004 c633642b"));
        var d=raw(ip4Frame(17,udp(answer)));
        assertEquals("DNS",d.application(),d.toString());
        assertEquals(4,d.dns().size());
        assertEquals(new Dns(0x1234,true,0,"api.game.example","A","",-1),d.dns().getFirst());
        assertEquals("edge.game.example",d.dns().get(1).value());
        assertEquals(300,d.dns().get(1).ttl());
        assertEquals("198.51.100.42",d.dns().get(2).value());
        assertEquals("edge.game.example",d.dns().get(2).name());
        assertEquals("2001:db8::42",d.dns().getLast().value());
        assertEquals("AAAA",d.dns().getLast().type());
        byte[] prefixed=ByteBuffer.allocate(answer.length+2).putShort((short)answer.length).put(answer).array();
        assertEquals(d.dns(),raw(tcp(53,prefixed)).dns());
        prefixed[1]++;
        assertEquals("PARTIAL",raw(tcp(53,prefixed)).status());
        prefixed[1]-=2;
        assertEquals("UNSUPPORTED",raw(tcp(53,prefixed)).status());
        byte[] nx=concat(hex("abcd81830001000000000000"),qname,hex("001c0001"));
        assertEquals(3,raw(ip4Frame(17,udp(nx))).dns().getFirst().rcode());
    }

    @Test void compressionPointersMalformedLengthsAndPartialDns(){
        for(String invalid:new String[]{"c00c","c00d","c000","c0ff","0161c00c","3f01"}){
            var message=concat(hex("000101000001000000000000"),hex(invalid),hex("00010001"));
            var d=raw(ip4Frame(17,udp(message)));
            assertEquals("INVALID",d.status());assertTrue(d.dns().isEmpty());
        }
        var malformed=hex("000181800001000100000000 036170690000010001 c00c000100010000000affff");
        var d=raw(ip4Frame(17,udp(malformed)));
        assertEquals("DNS_SIZE",d.issue());assertTrue(d.dns().isEmpty());
        malformed[2]=(byte)0x83;
        assertEquals("DNS_TC",raw(ip4Frame(17,udp(malformed))).issue());
        var huge=hex("00018180ffffffffffffffff");
        assertEquals("DNS_LIMIT",raw(ip4Frame(17,udp(huge))).issue());
        var txt=concat(hex("000181800001000100000000 036170690000100001 c00c001000010000000a0007"),ascii("\6SECRET"));
        d=raw(ip4Frame(17,udp(txt)));
        assertEquals("TXT",d.dns().getFirst().type());
        assertEquals(1,d.dns().size());
        assertFalse(d.toString().contains("SECRET"));
    }

    @Test void ttlExtendedRcodeAndWorkLimits(){
        var answer=hex("000181800001000100000001 036170690000010001 c00c00010001800000000004 c633642a"
                +" 0000291000010000000000");
        var d=raw(ip4Frame(17,udp(answer)));
        assertEquals(16,d.dns().getFirst().rcode());
        assertEquals(16,d.dns().getLast().rcode());
        assertEquals(0,d.dns().getLast().ttl());
        byte[] longName=ascii(("?"+ "x".repeat(63)).repeat(4)+"\0");
        var message=concat(hex("000101000001000000000000"),longName,hex("00010001"));
        assertEquals("DNS_NAME",raw(ip4Frame(17,udp(message))).issue());
        byte[] header=ascii("GET / HTTP/1.1\r\nHost: unit.example\r\nMore: "+"A".repeat(16384)+"\r\n\r\n");
        assertEquals("HTTP_LIMIT",raw(tcp(80,header)).issue());
        var opaque=tcp(443,new byte[65495]);
        assertEquals("VALID",raw(opaque).status());
        assertTrue(raw(opaque).application().isBlank());
    }

    @Test void headersExposeOnlyValidatedHostAndUpgrade(){
        var secret="private-value-857931";
        var d=raw(tcp(8888,ascii("GET /"+secret+"?name="+secret+" HTTP/1.1\r\nHost: API.Game.Example:8080\r\n"
                +"Cookie: "+secret+"\r\nAuthorization: Bearer "+secret+"\r\n\r\n"+secret)));
        assertEquals("api.game.example",d.host());
        assertFalse(d.toString().contains(secret));
        d=raw(tcp(80,ascii("GET / HTTP/1.1\r\nHost: ok.example\r\nHost: other.example\r\n\r\n")));
        assertEquals("HTTP_HOST",d.issue());assertTrue(d.host().isEmpty());
        d=raw(tcp(80,ascii("GET / HTTP/1.1\r\nHost: user@x.example\r\n\r\n")));
        assertEquals("HTTP_HOST",d.issue());assertTrue(d.host().isEmpty());
        d=raw(tcp(80,ascii("GET / HTTP/1.1\r\nHost: [2001:db8::1]:80\r\n\r\n")));
        assertEquals("2001:db8::1",d.host());
        d=raw(tcp(80,ascii("GET / HTTP/1.1\r\nHost: "+secret+"\r\n")));
        assertEquals("PARTIAL",d.status());assertFalse(d.toString().contains(secret));
        d=raw(tcp(80,ascii("GET / HTTP/1.1\r\nHost: ws.example\r\nConnection: Upgrade\r\nUpgrade: websocket\r\n"
                +"Sec-WebSocket-Key: MTIzNDU2Nzg5MDEyMzQ1Ng==\r\nSec-WebSocket-Version: 13\r\n\r\n")));
        assertEquals("WEBSOCKET",d.application());
        assertFalse(d.toString().contains("MTIz"));
        assertTrue(raw(tcp(443,ascii(secret))).application().isBlank());
    }

    private static byte[] hello(boolean client,byte[] ext){
        var b=ByteBuffer.allocate(1024);
        b.put(hex("1603030000")).put((byte)(client?1:2)).put(new byte[3])
                .putShort((short)0x0303).put(new byte[32]).put((byte)0)
                .put(client?hex("000213010100"):hex("130100"));
        if(ext!=null)b.putShort((short)ext.length).put(ext);
        b.putShort(3,(short)(b.position()-5)).putShort(7,(short)(b.position()-9));
        return Arrays.copyOf(b.array(),b.position());
    }

    @Test void jdkClientHelloIsParsedWithoutOpeningAnySocket()throws Exception{
        var engine=SSLContext.getDefault().createSSLEngine();
        engine.setUseClientMode(true);
        var parameters=engine.getSSLParameters();
        parameters.setServerNames(List.of(new SNIHostName("dns.game.example")));
        parameters.setProtocols(new String[]{"TLSv1.3","TLSv1.2"});
        parameters.setApplicationProtocols(new String[]{"h2","http/1.1","private-protocol-7123"});
        engine.setSSLParameters(parameters);
        engine.beginHandshake();
        var out=ByteBuffer.allocate(32768);
        engine.wrap(ByteBuffer.allocate(0),out);
        var bytes=Arrays.copyOf(out.array(),out.position());
        var d=raw(tcp(443,bytes));
        assertEquals("TLS",d.application(),d.toString());
        assertEquals("CLIENT_HELLO",d.tls().kind());
        assertEquals("dns.game.example",d.tls().sni());
        assertTrue(d.tls().offered().contains("TLS1.3"));assertTrue(d.tls().offered().contains("TLS1.2"));
        assertTrue(d.tls().negotiated().isEmpty());
        assertEquals("h2,http/1.1,OTHER",d.tls().alpn());assertFalse(d.toString().contains("private-protocol"));
        assertEquals("POSSIBLE_DOH",d.encryptedDnsHint());
        assertEquals("POSSIBLE_DOT",raw(tcp(853,bytes)).encryptedDnsHint());
        for(int i=1;i<bytes.length;i++){
            d=raw(tcp(443,Arrays.copyOf(bytes,i)));
            assertNull(d.tls());assertTrue(d.encryptedDnsHint().isBlank());
        }
    }

    @Test void supportedVersionsRetryAlertsAndOpaqueRecords(){
        var d=raw(tcp(443,hello(false,hex("002b00020304"))));
        assertEquals("SERVER_HELLO",d.tls().kind());assertEquals("TLS1.3",d.tls().negotiated());
        assertTrue(d.tls().offered().isEmpty());
        assertEquals("TLS1.2",raw(tcp(443,hello(false,null))).tls().negotiated());
        byte[] retry=hello(false,hex("002b00020304"));
        System.arraycopy(hex("cf21ad74e59a6111be1d8c021e65b891c2a211167abb8c5e079e09e2c8a8339c"),0,retry,11,32);
        var hrr=raw(tcp(443,retry));
        assertEquals("HELLO_RETRY",hrr.tls().kind());assertTrue(hrr.tls().negotiated().isEmpty());
        d=raw(tcp(443,hello(true,hex("002b00050403040303 fe0d000100"))));
        assertEquals("TLS1.3,TLS1.2",d.tls().offered());assertTrue(d.tls().ech());
        assertTrue(d.encryptedDnsHint().isEmpty());
        assertEquals("ALERT",raw(tcp(443,hex("15030300020228"))).tls().kind());
        d=raw(tcp(443,concat(hex("1703030007"),ascii("PRIVATE"))));
        assertEquals("RECORD",d.tls().kind());assertFalse(d.toString().contains("PRIVATE"));
        assertTrue(d.tls().negotiated().isEmpty());assertTrue(d.tls().sni().isEmpty());
        d=raw(tcp(443,hello(true,hex("002b0003020304 002b0003020304"))));
        assertEquals("TLS_DUPLICATE",d.issue());assertNull(d.tls());
        d=raw(tcp(443,hello(true,hex("00000006000400000361"))));
        assertEquals("TLS_SNI",d.issue());assertNull(d.tls());
        assertEquals("PARTIAL",raw(tcp(443,hex("160303000401000100"))).status());
        assertEquals("INVALID",raw(tcp(443,hex("160303ffff"))).status());
    }

    @Test void deterministicTruncationAndMutationsAreBoundedAndReadOnly(){
        assertTimeout(Duration.ofSeconds(10),()->{
            var rng=new Random(6006);
            for(var frame:ExampleFrames.ethernet()){
                for(int cap=0;cap<frame.length;cap++){
                    byte[] partial=Arrays.copyOf(frame,cap);
                    var d=decode(1,partial,frame.length);
                    assertNotEquals("VALID",d.status());
                }
            }
            int[] links={0,1,101,108,113,228,229,276};
            for(int i=0;i<4096;i++){
                var a=new byte[rng.nextInt(512)];
                rng.nextBytes(a);
                switch(i%4){
                    case 0 -> decode(links[rng.nextInt(links.length)],a,a.length);
                    case 1 -> raw(ip4Frame(17,udp(a)));
                    case 2 -> raw(tcp(443,hello(true,a)));
                    case 3 -> raw(ip6Frame(60,a));
                }
                var e=ExampleFrames.ethernet()[rng.nextInt(10)];
                e[rng.nextInt(e.length)]=(byte)rng.nextInt(256);
                var snapshot=e.clone();
                assertNotNull(decode(1,e,e.length).status());
                assertArrayEquals(snapshot,e);
            }
        });
    }
}
