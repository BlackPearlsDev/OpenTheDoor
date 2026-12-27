package openthedoor.discovery;

import java.io.IOException;
import java.math.BigInteger;

/** Original times are unsigned ticks in an interface-specific unit. SPB has no time. */
public final class Wire {
    private Wire(){}
    public static final int MAX_PACKET=1<<20, MAX_INTERFACES=4096;
    public record Link(int section,int index,int type,int snaplen,int resolution,long offset,String name,String description){}
    /** The receiver owns the byte snapshot. The offset is -1 when there is no source file. */
    public record Packet(Link link,Long ticks,int original,long dataOffset,byte[] bytes,ApplicationIdentity identity){
        public Packet(Link link,Long ticks,int original,long dataOffset,byte[] bytes){
            this(link,ticks,original,dataOffset,bytes,ApplicationIdentity.UNKNOWN);
        }
    }
    public record Stats(Link link,Long ticks,Long received,Long dropped){}
    public record Name(int section,String address,String domain){}
    public interface Sink {
        default void format(String format)throws IOException{}
        default void link(Link link)throws IOException{}
        void packet(Packet packet)throws IOException;
        default void stats(Stats stats)throws IOException{}
        default void name(Name name)throws IOException{}
        default void warning(String code)throws IOException{}
    }

    /** Millisecond projection for sorting and display only. Never used to regenerate a capture. */
    public static Long millis(Link link,Long ticks){
        if(ticks==null)return null;
        int r=link.resolution();
        try{
            if(ticks>=0 && (r==6 || r==9))
                return Math.addExact(Math.multiplyExact(link.offset(),1000),ticks/(r==6?1000:1000000));
            BigInteger units=(r<128?BigInteger.TEN:BigInteger.TWO).pow(r&127);
            return new BigInteger(Long.toUnsignedString(ticks)).multiply(BigInteger.valueOf(1000)).divide(units)
                    .add(BigInteger.valueOf(link.offset()).multiply(BigInteger.valueOf(1000))).longValueExact();
        }catch(ArithmeticException ignored){return null;}
    }
}
