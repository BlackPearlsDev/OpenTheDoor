package openthedoor.storage;

import java.sql.*;
import java.util.Locale;
import openthedoor.discovery.ApplicationIdentity;

/** A peer can be identified without knowing which program owns the local endpoint. Never resolves DNS. */
record RemoteServer(String source,String target,String display,String origin){
    static String endpoint(String host,int port){
        if(host==null || host.isBlank())return "";
        if(port<0)return host;
        return (host.contains(":")?"["+host+"]":host)+":"+port;
    }
    static RemoteServer local(String local,String peer,boolean sent){
        local=local.replaceFirst("^/","");
        peer=peer.replaceFirst("^/","");
        return new RemoteServer(sent?local:peer,sent?peer:local,peer,peer.isBlank()?"UNKNOWN":"PEER");
    }
    static RemoteServer frame(ResultSet r,ApplicationIdentity app)throws SQLException{
        String src=endpoint(r.getString("src"),r.getInt("sport"));
        String dst=endpoint(r.getString("dst"),r.getInt("dport"));
        String server=endpoint(r.getString("flow_dst"),r.getInt("flow_port"));
        long seq=r.getLong("seq"),visible=r.getLong("host_seq"),dns=r.getLong("dns_seq");
        boolean named=visible>0 && visible<=seq,correlated=dns>0 && dns<seq;
        boolean role=named || correlated || (r.getInt("first_flags")&2)!=0 ||
                "DNS".equals(r.getString("first_app")) && "VALID".equals(r.getString("first_status"));
        String remote=switch(app.side()){
            case "SOURCE" -> dst;
            case "DESTINATION" -> src;
            default -> role?server:"";
        };
        String domain=r.getString("domain");
        // FlowTracker accepts a short-lived, paired DNS answer only for the same client and scope.
        // An HTTP Host or visible SNI comes from this flow. Never apply the name to the opposite host.
        if(!remote.isEmpty() && remote.equals(server) && domain!=null && !domain.isBlank()
                && domain.length()<=253 && domain.matches("[a-zA-Z0-9._-]+") && (named || correlated)){
            String origin=named?("TLS".equals(r.getString("host_app"))?"TLS":"HTTP"):"DNS";
            return new RemoteServer(src,dst,endpoint(domain.toLowerCase(Locale.ROOT),r.getInt("flow_port")),origin);
        }
        return new RemoteServer(src,dst,remote,remote.isEmpty()?"UNKNOWN":"IP");
    }
}
