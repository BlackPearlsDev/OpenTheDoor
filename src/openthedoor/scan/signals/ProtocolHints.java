package openthedoor.scan.signals;

import openthedoor.scan.Analysis.Fact;
import openthedoor.scan.Modules.Sink;

import java.util.HexFormat;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Per-source, bounded static evidence. No input is executed or decompressed here. */
final class ProtocolHints {
    private final String path;
    private final Sink sink;
    private final Set<String> seen = new HashSet<>();
    private boolean full;

    ProtocolHints(String path, Sink sink) {
        this.path = path;
        this.sink = sink;
    }

    /** Match a fixed vocabulary in one pass, even over long padded runs. */
    private static final class Node {
        final Map<Character,Node> children=new HashMap<>();
        String protocol;
        boolean weak;
    }

    private static final Node ROOT=new Node();

    static {
        add("TCP","TcpClient TcpListener SocketChannel SOCK_STREAM IPPROTO_TCP java.net.Socket","tcp System.Net.Sockets");
        add("UDP","UdpClient DatagramChannel DatagramSocket DatagramPacket SOCK_DGRAM IPPROTO_UDP","udp");
        add("HTTP","HttpClient OkHttp OkHttp3 HttpURLConnection System.Net.Http HTTP/1 HTTP/1.0 HTTP/1.1 HTTP/2 HTTP/3","http https");
        add("TLS","SslStream SSLContext SSLSocket SSLSocketFactory OpenSSL BoringSSL TLSv1 TLSv1.1 TLSv1.2 TLSv1.3","tls ssl");
        add("WebSocket","ClientWebSocket WebSocketClient WebSocketServer Sec-WebSocket-Key Sec-WebSocket-Accept","websocket websockets ws wss");
        add("MQTT","MqttClient MqttAsyncClient MQTTnet org.eclipse.paho","mqtt mqtts");
        add("AMF","Amf0 Amf3 Amf0Input Amf3Input Amf0Output Amf3Output Amf3Reader Amf3Writer application/x-amf","amf");
        add("gRPC","io.grpc com.grpc net.grpc grpc.Core grpc.Net grpc.ManagedChannel application/grpc","grpc grpcs");
        add("JSON","Newtonsoft.Json System.Text.Json org.json JsonSerializer Gson application/json","json");
        add("XML","XmlSerializer XmlDocument XmlReader org.xml application/xml","xml");
        add("Protocol Buffers","Google.Protobuf protobuf-net CodedInputStream MessageLite","protobuf");
        put("Protocol Buffers","protocol buffers",true);
        add("MessagePack","MessagePackSerializer org.msgpack MessagePack.Resolvers","msgpack messagepack");
        add("BSON","MongoDB.Bson BsonReader BsonWriter BsonDocument","bson");
        add("CBOR","CborReader CborWriter CborFactory System.Formats.Cbor application/cbor","cbor");
        add("GZIP","GZipInputStream GZipOutputStream GZipStream GzipSource","gzip");
        add("ZLIB","ZLibStream libz.so zlib.h","zlib");
        add("DEFLATE","DeflateStream Deflater DeflaterOutputStream InflaterInputStream","deflate");
        add("LZ4","LZ4Factory LZ4Codec LZ4Stream LZ4Compressor liblz4.so","lz4");
        add("Zstandard","ZstdInputStream ZstdOutputStream ZstdStream ZstdCodec libzstd.so","zstd zstandard");
    }

    private static void add(String protocol,String names,String keywords) {
        for (String token:names.split(" ")) put(protocol,token,false);
        for (String token:keywords.split(" ")) put(protocol,token,true);
    }

    private static void put(String protocol,String token,boolean weak) {
        Node node=ROOT;
        for (char c:token.toCharArray()) node=node.children.computeIfAbsent(fold(c),unused -> new Node());
        node.protocol=protocol;
        node.weak=weak;
    }

    private static char fold(char c) {
        if (c=='/') return '.';
        return c>='A' && c<='Z' ? (char)(c+32) : c;
    }

    private static boolean alphanumeric(char c) {
        return c>='A' && c<='Z' || c>='a' && c<='z' || c>='0' && c<='9';
    }

    private static final Pattern JSON = Pattern.compile("\\{\\s*+\"[^\"\\r\\n]{1,128}\"\\s*+:");
    private static final Pattern XML = Pattern.compile("<\\?xml\\s+version|<[a-zA-Z_][\\w.:_-]{0,80}(?:\\s|/?>)");

    private void emit(String protocol,String value,long offset,int length,String encoding,String origin,boolean weak) {
        if (full || !seen.add(protocol + "/" + origin)) return;
        full = !sink.add(new Fact("PROTOCOL",protocol,value,path,offset,length,encoding,origin,
                weak ? "POSSIBLE" : "LIKELY"));
    }

    void uri(AddressProbe.Address address,long offset,int length,String encoding) {
        String scheme=address.transport();
        String protocol = switch (scheme) {
            case "HTTP", "HTTPS" -> "HTTP";
            case "WS", "WSS" -> "WebSocket";
            case "MQTT", "MQTTS" -> "MQTT";
            case "GRPC", "GRPCS" -> "gRPC";
            case "TCP", "UDP" -> scheme;
            default -> null;
        };
        if (protocol!=null) emit(protocol,scheme,offset,length,encoding,"URI",false);
        if (switch (scheme) { case "HTTPS","WSS","MQTTS","GRPCS","AMQPS","RTMPS" -> true; default -> false; })
            emit("TLS",scheme,offset,length,encoding,"URI",false);
    }

    void header(byte[] b,int length) {
        if (length<4) return;
        int a=b[0]&255, second=b[1]&255;
        int magic=(a<<24)|(second<<16)|((b[2]&255)<<8)|(b[3]&255);
        if (magic==0x28b52ffd) magic("Zstandard",b,4,false);
        else if (magic==0x04224d18) magic("LZ4",b,4,false);
        else if (length>=10 && (magic & 0xffffffe0)==0x1f8b0800) {
            magic("GZIP",b,4,false);
            magic("DEFLATE",b,4,true);
        } else if (length>=6 && (a&15)==8 && a<=0x78 && ((a<<8)+second)%31==0) {
            magic("ZLIB",b,2,true);
            magic("DEFLATE",b,2,true);
        }
    }

    private void magic(String protocol,byte[] bytes,int n,boolean weak) {
        emit(protocol,HexFormat.ofDelimiter(" ").formatHex(bytes,0,n),0,n,"BINARY","HEADER",weak);
    }

    // The span identifies the source run or structured field containing the matched marker.
    void text(String text,long offset,int length,String encoding,String kind) {
        if (full || text.length()<2) return;
        if (text.indexOf('{')>=0 && JSON.matcher(text).find()) emit("JSON","{…}",offset,length,encoding,"STRUCTURE",true);
        if (text.indexOf('<')>=0 && XML.matcher(text).find()) emit("XML","<…>",offset,length,encoding,"STRUCTURE",true);
        for (int i=0;i<text.length() && !full;i++) {
            if (!alphanumeric(text.charAt(i)) || i>0 && alphanumeric(text.charAt(i-1))) continue;
            Node node=ROOT, hit=null;
            int stop=-1;
            for (int j=i;j<text.length();j++) {
                node=node.children.get(fold(text.charAt(j)));
                if (node==null) break;
                if (node.protocol!=null && (j+1==text.length() || !alphanumeric(text.charAt(j+1)))) {
                    hit=node;
                    stop=j+1;
                }
            }
            if (hit!=null) {
                String marker=text.substring(i,stop);
                emit(hit.protocol,marker,offset,length,encoding,hit.weak ? "KEYWORD" : kind,hit.weak);
                if (hit.protocol.equals("TCP") && hit.weak && marker.length()>3)
                    emit("UDP",marker,offset,length,encoding,"KEYWORD",true);
                i=stop-1;
            }
        }
    }
}
