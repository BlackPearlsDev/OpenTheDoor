package openthedoor.discovery.nativecap;

import java.net.*;
import java.util.*;

/** A numeric, conjunctive subset of BPF. Never resolve a user-supplied host name or service. */
final class TargetFilter {
    private TargetFilter(){}

    static String validate(String input){
        if(input==null || input.length()>256 || !input.matches("[\\x20-\\x7e]+"))throw invalid();
        var tokens=input.strip().toLowerCase(Locale.ROOT).split(" +");
        var clauses=new ArrayList<String>();
        int i=0;
        boolean transport=Set.of("tcp","udp").contains(tokens[0]);
        if(transport){
            clauses.add(tokens[i++]);
            if(i<tokens.length && tokens[i].equals("and"))i++;
        }
        var seen=new HashSet<String>();
        while(i<tokens.length){
            String side="";
            if(tokens[i].equals("src")||tokens[i].equals("dst"))side=tokens[i++]+" ";
            if(i+1>=tokens.length)throw invalid();
            String kind=tokens[i++],arg=tokens[i++];
            if(!seen.add(side+kind))throw invalid();
            switch(kind){
                case "host" -> arg=numeric(arg);
                case "port" -> {
                    if(!transport || !arg.matches("[1-9][0-9]{0,4}") || Integer.parseInt(arg)>65535)throw invalid();
                }
                default -> throw invalid();
            }
            clauses.add(side+kind+" "+arg);
            if(i<tokens.length && (!tokens[i++].equals("and") || i>=tokens.length))throw invalid();
        }
        if(seen.isEmpty())throw invalid();
        for(String kind:List.of("host","port")){
            if(seen.contains(kind) && (seen.contains("src "+kind)||seen.contains("dst "+kind)))throw invalid();
        }
        return String.join(" and ",clauses);
    }

    static String numeric(String s){
        if(s==null || s.length()>45)throw invalid();
        if(s.contains(":")){
            if(!s.matches("[a-fA-F0-9:]{2,39}"))throw invalid();
            // The colon disambiguates the numeric IPv6 parser from DNS names.
            try{
                var a=InetAddress.getByName(s);
                if(a instanceof Inet6Address && !a.isAnyLocalAddress() && !a.isMulticastAddress())
                    return a.getHostAddress();
            }catch(UnknownHostException ignored){}
            throw invalid();
        }
        if(!s.matches("(?:[0-9]{1,3}\\.){3}[0-9]{1,3}"))throw invalid();
        String[] parts=s.split("\\.");
        for(String part:parts)if(part.length()>1 && part.charAt(0)=='0' || Integer.parseInt(part)>255)throw invalid();
        int a=Integer.parseInt(parts[0]);
        if(a==0 || a>=224)throw invalid();
        return s;
    }

    private static IllegalArgumentException invalid(){return new IllegalArgumentException("FILTER");}
}
