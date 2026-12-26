package openthedoor.network;

import java.util.*;

public record MockRoute(String method,String path,int status,String contentType,Map<String,String> headers,byte[] body) {
    public static final List<String> METHODS=List.of("GET","POST","PUT","PATCH","DELETE","HEAD","OPTIONS");
    public MockRoute {
        method=method.toUpperCase(Locale.ROOT);
        if(!METHODS.contains(method) || !validPath(path) || status<200 || status>599 ||
                contentType.isBlank() || !contentType.matches("[ -~]{1,160}") ||
                headers.size()>24 || body.length>1048576)throw new IllegalArgumentException("MOCK");
        var names=new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for(var e:headers.entrySet()){
            String key=e.getKey().toLowerCase(Locale.ROOT);
            if(!key.matches("[a-z0-9-]{1,64}") || !names.add(key) || !e.getValue().matches("[ -~]{0,512}")
                    || Set.of("content-length","transfer-encoding","content-type","upgrade","connection","keep-alive",
                    "trailer","proxy-connection","te","location","set-cookie","authorization","proxy-authorization").contains(key))
                throw new IllegalArgumentException("HEADER");
        }
        headers=Map.copyOf(headers);
        body=body.clone();
    }
    static boolean validPath(String s){
        return s!=null && s.matches("/[-A-Za-z0-9_~./]{0,511}") && !s.contains("//") && openthedoor.net.http.MockFiles.path(s)!=null &&
                !Arrays.asList(s.split("/")).contains("..") && !Arrays.asList(s.split("/")).contains(".");
    }
    @Override public byte[] body(){return body.clone();}
}
