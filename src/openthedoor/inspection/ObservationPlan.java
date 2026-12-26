package openthedoor.inspection;

import java.util.*;
import openthedoor.discovery.nativecap.Npcap;
import openthedoor.scan.Analysis;

/** Static evidence only. No DNS, sockets, process execution or changes to client settings. */
public record ObservationPlan(boolean android,boolean limited,List<Candidate> choices) {
    public record Candidate(String host,int port,String transport,String protocol,String category,
                            boolean explicit,boolean local,boolean secondary,boolean encrypted){
        public String target(){return host+(port==0?"":" · "+port);}
        public boolean automatic(){return !secondary && port>0 && !transport.isBlank();}
        public String method(boolean android){
            if(android)return "ANDROID";
            if(!automatic())return "VERIFY";
            return local?"LOCAL":"PASSIVE";
        }
    }
    private static final Set<String> AUX=Set.of("REFERENCE","THIRD_PARTY","ADS","ANALYTICS","TELEMETRY","CRASH","SYSTEM",
            "ANDROID_SDK","CDN","CONTENT","UPDATE","UNITY");
    public static ObservationPlan from(Analysis data){
        boolean android=Set.of("APK","APKS","AAB","APKM","XAPK","DEX").contains(data.format())
                || data.artifacts().stream().anyMatch(a->"APK".equals(a.format()));
        var candidates=new ArrayList<Candidate>();
        Set<String> known=new HashSet<>();
        for(var e:data.endpoints()){
            if(e.domain()==null || e.domain().isBlank() || e.domain().chars().anyMatch(Character::isISOControl))continue;
            String host=e.domain().toLowerCase(Locale.ROOT);
            if(host.startsWith("[") && host.endsWith("]"))host=host.substring(1,host.length()-1);
            String proto=Objects.toString(e.transport(),"UNKNOWN").toUpperCase(Locale.ROOT);
            String layer=switch(proto){
                case "UDP" -> "UDP";
                case "TCP","HTTP","HTTPS","WS","WSS","AMQP","AMQPS","MQTT","MQTTS","RTMP","RTMPS","GRPC","GRPCS" -> "TCP";
                default -> "";
            };
            boolean secure=Set.of("HTTPS","WSS","AMQPS","MQTTS","GRPCS","RTMPS").contains(proto);
            int port=e.port()!=null?e.port():switch(proto){
                case "HTTP","WS" -> 80;
                case "HTTPS","WSS" -> 443;
                default -> 0;
            };
            if(port<1||port>65535)port=0;
            boolean local=Set.of("localhost","127.0.0.1").contains(host);
            var candidate=new Candidate(host,port,layer,proto,e.category(),e.port()!=null,local,AUX.contains(e.category()),secure);
            if(known.add(host+"|"+port+"|"+proto))candidates.add(candidate);
        }
        candidates.sort(Comparator.comparing(Candidate::secondary)
                .thenComparing(c->!c.automatic())
                .thenComparing(c->!Set.of("BACKEND","LOGIN","API","LOCAL","CONFIG").contains(c.category()))
                .thenComparing(c->!c.explicit()).thenComparing(c->c.port()==0));
        var detailed=new HashSet<String>();
        for(var c:candidates)if(c.port()>0)detailed.add(c.host());
        candidates.removeIf(c->c.port()==0 && c.transport().isEmpty() && detailed.contains(c.host()));
        return new ObservationPlan(android,data.limited(),List.copyOf(candidates));
    }

    /** Never resolve an untrusted name. Users may narrow a host-name hint with a known numeric address. */
    public static String scope(String transport,int port,String address){
        if(!Set.of("TCP","UDP").contains(transport)||port<1||port>65535)throw new IllegalArgumentException("FILTER");
        String host=address.strip();
        if(!host.isEmpty() && !host.matches("[0-9a-fA-F.:]{2,45}"))throw new IllegalArgumentException("FILTER");
        return Npcap.validate(transport.toLowerCase(Locale.ROOT)+" and "+(host.isEmpty()?"":"host "+host+" and ")+"port "+port);
    }
    public static String address(Candidate candidate){
        String value=candidate.local()?"127.0.0.1":candidate.host();
        try{scope("TCP",1,value);return value;}catch(IllegalArgumentException ex){return "";}
    }
}
