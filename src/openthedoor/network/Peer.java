package openthedoor.network;

public record Peer(String listener,String session,long id,Transport transport,String remote,String local,long opened,
                   long last,long closed,long received,long sent,long bytesIn,long bytesOut,String error,String tls,String cipher) {
    public boolean active(){return closed==0;}
}
