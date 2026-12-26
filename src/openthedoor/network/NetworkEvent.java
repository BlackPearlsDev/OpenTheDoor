package openthedoor.network;

/** seq is session-local. A zero sequence identifies an ephemeral lifecycle notice. */
public record NetworkEvent(long at,String listener,String session,long connection,Transport transport,boolean sent,
                           String kind,String metadata,int size,long seq,String format,String confidence,String reason,String alternatives,
                           byte[] preview) {
    public NetworkEvent { if(preview!=null)preview=preview.clone(); }
    @Override public byte[] preview(){return preview==null?null:preview.clone();}
}
