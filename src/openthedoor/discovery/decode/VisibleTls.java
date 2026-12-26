package openthedoor.discovery.decode;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.Set;

import static openthedoor.discovery.decode.Decoder.*;

/** Public envelope of the first TLS record. No key material or opaque data is retained. */
final class VisibleTls {
    private static final byte[] RETRY=HexFormat.of().parseHex(
            "cf21ad74e59a6111be1d8c021e65b891c2a211167abb8c5e079e09e2c8a8339c");
    private static final Set<String> ALPN=Set.of("h2","http/1.1","http/1.0","h3","dot","doq",
            "mqtt","imap","smtp","pop3","ftp","acme-tls/1","webrtc");
    private static final Tls OPAQUE=new Tls("RECORD","","","","",false);

    private VisibleTls() {}

    static Tls parse(byte[] a,int start,int end){
        int kind=a[start]&255;
        if(kind<20 || kind>23 || end-start<3 || a[start+1]!=3 || (a[start+2]&255)>3)return null;
        if(end-start<5)throw partial("TLS_HEADER");
        int length=u16(a,start+3);
        if(length>18432 || (kind!=23 && length==0))throw bad("TLS_LENGTH");
        start+=5;
        if(length>end-start)throw partial("TLS_RECORD");
        if(kind==21 && length==2 && (a[start]==1 || a[start]==2))
            return new Tls("ALERT","","","","",false);
        if(kind!=22 || length>16384)return OPAQUE;
        if(length<4)throw partial("TLS_HANDSHAKE");
        int hello=a[start]&255;
        if(hello!=1 && hello!=2)return OPAQUE;
        int n=(a[start+1]&255)<<16 | u16(a,start+2);
        if(n>length-4)throw partial("TLS_HANDSHAKE");
        try {
            return hello(ByteBuffer.wrap(a,start+4,n).slice(),hello==1);
        }catch(BufferUnderflowException e){
            throw bad("TLS_HELLO");
        }
    }

    private static Tls hello(ByteBuffer b,boolean client){
        int legacy=word(b);
        if(legacy<0x0300 || legacy>0x0303)throw bad("TLS_VERSION");
        boolean retry=!client;
        for(byte expected:RETRY)if(b.get()!=expected)retry=false;
        int sid=octet(b);
        if(sid>32)throw bad("TLS_SESSION");
        block(b,sid);
        if(client){
            int suites=word(b);
            if(suites<2 || (suites&1)!=0)throw bad("TLS_CIPHER");
            block(b,suites);
            int algorithms=octet(b);
            if(algorithms==0)throw bad("TLS_COMPRESSION");
            block(b,algorithms);
        }else {
            block(b,3);
        }
        String version=version(legacy),sni="",alpn="";
        boolean ech=false;
        if(b.hasRemaining() && word(b)!=b.remaining())throw bad("TLS_EXT_LENGTH");
        Set<Integer> types=new LinkedHashSet<>();
        while(b.hasRemaining()){
            int type=word(b);
            ByteBuffer data=block(b,word(b));
            if(!types.add(type))throw bad("TLS_DUPLICATE");
            if(types.size()>128)throw unsupported("TLS_LIMIT");
            switch(type){
                case 0 -> {
                    if(client)sni=serverName(data);
                    else if(data.hasRemaining())throw bad("TLS_SNI");
                }
                case 16 -> alpn=protocols(data,client);
                case 43 -> version=versions(data,client);
                // Extension presence only. ECH GREASE can also produce this marker.
                case 0xfe0d -> ech=true;
                default -> { /* Skip opaque extensions including PSK identities. */ }
            }
        }
        if(!client && "TLS1.3".equals(version) && (!alpn.isEmpty() || legacy!=0x0303))
            throw bad("TLS_SERVER");
        String kind=client?"CLIENT_HELLO":retry?"HELLO_RETRY":"SERVER_HELLO";
        return new Tls(kind,client?version:"",client || retry?"":version,sni,alpn,ech);
    }

    private static String serverName(ByteBuffer b){
        if(word(b)!=b.remaining() || octet(b)!=0)throw bad("TLS_SNI");
        int n=word(b);
        if(n>253 || n!=b.remaining())throw bad("TLS_SNI");
        String name=DomainNames.host(ascii(b,n));
        if(name.isEmpty() || name.matches("[0-9.]+"))throw bad("TLS_SNI");
        return name;
    }

    private static String protocols(ByteBuffer b,boolean client){
        if(word(b)!=b.remaining() || !b.hasRemaining())throw bad("TLS_ALPN");
        Set<String> names=new LinkedHashSet<>();
        int count=0;
        while(b.hasRemaining()){
            if(++count>32)throw unsupported("TLS_LIMIT");
            int length=octet(b);
            if(length==0 || (!client && count!=1))throw bad("TLS_ALPN");
            String name=ascii(b,length);
            names.add(ALPN.contains(name)?name:"OTHER");
        }
        return String.join(",",names);
    }

    private static String versions(ByteBuffer b,boolean client){
        if(client){
            int size=octet(b);
            if(size==0 || size!=b.remaining() || (size&1)!=0)throw bad("TLS_VERSION");
        }else if(b.remaining()!=2)throw bad("TLS_VERSION");
        Set<String> versions=new LinkedHashSet<>();
        while(b.hasRemaining()){
            String value=version(word(b));
            if(!value.isEmpty())versions.add(value);
        }
        return String.join(",",versions);
    }

    private static String version(int version){
        return switch(version){
            case 0x0300 -> "SSL3";
            case 0x0301 -> "TLS1.0";
            case 0x0302 -> "TLS1.1";
            case 0x0303 -> "TLS1.2";
            case 0x0304 -> "TLS1.3";
            default -> "";
        };
    }

    private static int octet(ByteBuffer b){return b.get()&255;}
    private static int word(ByteBuffer b){return b.getShort()&65535;}
    private static ByteBuffer block(ByteBuffer b,int size){
        if(size>b.remaining())throw bad("TLS_EXT_LENGTH");
        var slice=b.slice(b.position(),size);
        b.position(b.position()+size);
        return slice;
    }
    private static String ascii(ByteBuffer b,int size){
        return StandardCharsets.US_ASCII.decode(block(b,size)).toString();
    }
}
