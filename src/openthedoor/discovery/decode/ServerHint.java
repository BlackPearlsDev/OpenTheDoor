package openthedoor.discovery.decode;

import java.util.Locale;

/** Corroboration on an assembled TCP prefix. No name service calls or address-based lookups. */
public record ServerHint(String host,String origin,boolean forward) {
    public static ServerHint parse(byte[] bytes,boolean forward){
        if(bytes.length<5)return null;
        try{
            var tls=Decoder.tlsPayload(bytes);
            if(tls!=null && tls.kind().equals("CLIENT_HELLO") && !tls.ech() && !tls.sni().isBlank())
                return new ServerHint(tls.sni().toLowerCase(Locale.ROOT),"TLS",forward);
            var http=VisibleHttp.parse(bytes,0,bytes.length);
            if(http!=null && !http.host().isBlank()){
                // A persistent connection or proxy may carry several authorities.
                // This check can only discard a candidate, never supply a new host.
                String text=new String(bytes,0,Math.min(bytes.length,32768),java.nio.charset.StandardCharsets.ISO_8859_1);
                int seen=0;
                for(int pos=0;(pos=text.indexOf("\r\n",pos))>=0;){
                    pos+=2;
                    if(text.regionMatches(true,pos,"Host:",0,5) && ++seen>1)
                        return new ServerHint("","HTTP",forward);
                }
                return new ServerHint(http.host().toLowerCase(Locale.ROOT),"HTTP",forward);
            }
        }catch(RuntimeException malformed){/* Missing, truncated or invalid prefix. */}
        return null;
    }
}
