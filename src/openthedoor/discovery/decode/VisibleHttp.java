package openthedoor.discovery.decode;

import io.netty.util.NetUtil;
import openthedoor.detect.ProtocolDetector;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static openthedoor.discovery.decode.Decoder.*;

/** Inspect at most the first complete HTTP header. Never retain a target, field value or body. */
record VisibleHttp(String host,boolean upgrade) {
    private static final String[] PREFIXES={"GET ","HEAD ","POST ","PUT ","PATCH ","DELETE ",
            "OPTIONS ","TRACE ","CONNECT ","HTTP/1."};

    static VisibleHttp parse(byte[] a,int start,int end){
        if(a[start]<'A' || a[start]>'Z')return null;
        int cap=Math.min(end,start+16384);
        String prefix=new String(a,start,Math.min(cap-start,9),StandardCharsets.ISO_8859_1);
        boolean matched=false;
        for(String known:PREFIXES)if(prefix.startsWith(known)){matched=true;break;}
        if(!matched)return null;
        int last=start;
        while(last<=cap-4 && !(a[last]=='\r' && a[last+1]=='\n' && a[last+2]=='\r' && a[last+3]=='\n'))last++;
        if(last>cap-4){
            if(end>cap)throw unsupported("HTTP_LIMIT");
            throw partial("HTTP_HEADER");
        }
        var result=ProtocolDetector.detect(Arrays.copyOfRange(a,start,last+4));
        boolean upgrade=result.format().equals("WEBSOCKET_HANDSHAKE");
        if(!upgrade && !result.format().equals("HTTP"))throw bad("HTTP_HEADER");
        if(prefix.startsWith("HTTP/"))return new VisibleHttp("",upgrade);
        String header=new String(a,start,last-start,StandardCharsets.ISO_8859_1);
        String host="";
        for(String field:header.split("\r\n")){
            if(!field.regionMatches(true,0,"Host:",0,5))continue;
            if(!host.isEmpty())throw bad("HTTP_HOST");
            host=authority(field.substring(5).strip());
            if(host.isEmpty())throw bad("HTTP_HOST");
        }
        if(host.isEmpty() && header.split("\r\n",2)[0].endsWith(" HTTP/1.1"))throw bad("HTTP_HOST");
        return new VisibleHttp(host,upgrade);
    }

    private static String authority(String value){
        if(value.length()>260)return "";
        int colon=value.lastIndexOf(':');
        if(colon>=0 && !value.endsWith("]")){
            String port=value.substring(colon+1);
            if(!port.matches("[0-9]{1,5}") || Integer.parseInt(port)>65535)return "";
            value=value.substring(0,colon);
        }
        if(value.startsWith("[") && value.endsWith("]") && !value.contains("%") && NetUtil.isValidIpV6Address(value)){
            byte[] addr=NetUtil.createByteArrayFromIpAddressString(value);
            return addr!=null && addr.length==16?ip6(addr,0):"";
        }
        if(value.endsWith("."))value=value.substring(0,value.length()-1);
        return DomainNames.host(value);
    }
}
